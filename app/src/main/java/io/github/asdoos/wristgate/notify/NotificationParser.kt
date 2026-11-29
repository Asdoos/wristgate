/*
 * Wristgate – filtered phone notifications on Garmin watches
 * Copyright (C) 2026 Wristgate contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License as published by the Free Software Foundation, either version 3
 * of the License, or (at your option) any later version. It is distributed WITHOUT ANY WARRANTY.
 * See the LICENSE file for details.
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package io.github.asdoos.wristgate.notify

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/** An incoming call announced by the phone app (Notification.CallStyle). */
data class CallInfo(
    val type: Int,
    val caller: String,
    val answer: PendingIntent?,
    val decline: PendingIntent?,
) {
    val isIncoming: Boolean get() = type == Notification.CallStyle.CALL_TYPE_INCOMING
}

/** A button of the Android notification that the watch can trigger. */
data class ActionInfo(
    val title: String,
    val intent: PendingIntent?,
    /** Non-empty for reply actions (free-form text input). */
    val remoteInputs: List<RemoteInput> = emptyList(),
)

/** One chat message from a MessagingStyle notification. */
data class ChatLine(val sender: String?, val text: String)

/** Everything we need from an Android notification, independent of the Android types. */
data class ParsedNotification(
    val key: String,
    val pkg: String,
    val appLabel: String,
    val channelId: String?,
    val category: String?,
    val title: String,
    val text: String,
    val subText: String,
    val conversationTitle: String?,
    val isGroupConversation: Boolean,
    val lines: List<ChatLine>,
    val isOngoing: Boolean,
    val isGroupSummary: Boolean,
    val postTime: Long,
    val call: CallInfo?,
    /** The reply action (text input), if the app offers one. */
    val reply: ActionInfo? = null,
    /** Other buttons, e.g. "Mark as read"; at most [NotificationParser.MAX_CUSTOM_ACTIONS]. */
    val customActions: List<ActionInfo> = emptyList(),
    /** Conversation shortcut id of MessagingStyle notifications. */
    val shortcutId: String? = null,
    /** A picture: the last chat message's image or a BigPictureStyle picture. */
    val image: ImageRef? = null,
    /** The sender's picture: the last message's person icon, else the large icon. */
    val contactImage: ImageRef? = null,
    /** Android's own AI results (Pixel: Gemini Nano), empty where the phone doesn't provide them. */
    val ai: AiResults = AiResults(),
)

/**
 * What the system's notification assistant added: its classification ("promotions", "news",
 * "social", "recs"), a summary (API 36.1+) and smart replies.
 */
data class AiResults(
    val category: String? = null,
    val summary: String? = null,
    val smartReplies: List<String> = emptyList(),
)

object NotificationParser {

    const val MAX_CUSTOM_ACTIONS = 3

    fun parse(ctx: Context, sbn: StatusBarNotification, ranking: Ranking? = null): ParsedNotification {
        val n = sbn.notification
        val x = n.extras
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val (reply, custom) = parseActions(n)
        val lines = style?.messages?.mapNotNull { m ->
            val t = m.text?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ChatLine(m.person?.name?.toString(), t)
        }.orEmpty()

        return ParsedNotification(
            key = sbn.key,
            pkg = sbn.packageName,
            appLabel = appLabel(ctx, sbn.packageName),
            channelId = n.channelId,
            category = n.category,
            title = title,
            text = text,
            subText = x.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty(),
            conversationTitle = style?.conversationTitle?.toString(),
            isGroupConversation = style?.isGroupConversation == true,
            lines = lines,
            isOngoing = n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            postTime = sbn.postTime,
            call = parseCall(ctx, n, title),
            reply = reply,
            customActions = custom,
            shortcutId = if (style != null) n.shortcutId else null,
            image = image(n, style),
            contactImage = contactImage(ctx, n, style),
            ai = ranking?.let { ai(n.channelId, it) } ?: AiResults(),
        )
    }

    private val SYSTEM_CATEGORIES = setOf("promotions", "news", "social", "recs")

    /** Reads the assistant's results; every part degrades to "nothing" if unsupported. */
    @android.annotation.SuppressLint("NewApi") // getSummarization() only runs when summariesSupported
    fun ai(originalChannel: String?, r: Ranking): AiResults {
        val channel = runCatching { r.channel?.id }.getOrNull()
        val category = channel
            ?.takeIf { it != originalChannel && it.startsWith("android.app.") }
            ?.removePrefix("android.app.")
            ?.takeIf { it in SYSTEM_CATEGORIES }
        val summary = if (summariesSupported) {
            try {
                r.summarization?.toString()?.takeIf { it.isNotBlank() }
            } catch (e: LinkageError) {
                null
            }
        } else {
            null
        }
        val replies = runCatching { r.smartReplies.orEmpty().map { it.toString() }.filter { it.isNotBlank() } }
            .getOrDefault(emptyList())
        return AiResults(category, summary, replies)
    }

    /** Ranking.getSummarization() exists from Android 16 QPR1 (API 36.1). */
    val summariesSupported: Boolean by lazy {
        when {
            Build.VERSION.SDK_INT > 36 -> true
            Build.VERSION.SDK_INT < 36 -> false
            else -> try {
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
            } catch (e: LinkageError) {
                false
            }
        }
    }

    /** Like Garmin Connect's large-icon fallback, preferring the last sender's own picture. */
    private fun contactImage(ctx: Context, n: Notification, style: NotificationCompat.MessagingStyle?): ImageRef? {
        // the newest message from someone else (not my own reply)
        val me = style?.user?.name?.toString()
        style?.messages?.lastOrNull { it.person != null && it.person?.name?.toString() != me }?.person?.icon?.let { icon ->
            runCatching { icon.toIcon(ctx) }.getOrNull()?.let { return ImageRef.FromIcon(it) }
        }
        n.getLargeIcon()?.let { return ImageRef.FromIcon(it) }
        val big = n.extras.get(Notification.EXTRA_LARGE_ICON_BIG)
        return when (big) {
            is android.graphics.drawable.Icon -> ImageRef.FromIcon(big)
            is android.graphics.Bitmap -> ImageRef.FromBitmap(big)
            else -> null
        }
    }

    /** Like Gadgetbridge: the last chat message's picture, else the big picture. */
    private fun image(n: Notification, style: NotificationCompat.MessagingStyle?): ImageRef? {
        val last = style?.messages?.lastOrNull()
        val uri = last?.dataUri
        if (uri != null && last.dataMimeType?.startsWith("image/") == true) return ImageRef.FromUri(uri)
        val x = n.extras
        x.getParcelable(Notification.EXTRA_PICTURE, android.graphics.Bitmap::class.java)?.let { return ImageRef.FromBitmap(it) }
        x.getParcelable(Notification.EXTRA_PICTURE_ICON, android.graphics.drawable.Icon::class.java)?.let { return ImageRef.FromIcon(it) }
        return null
    }

    /** Splits the notification's buttons into the reply action and plain buttons (no smart replies). */
    private fun parseActions(n: Notification): Pair<ActionInfo?, List<ActionInfo>> {
        val actions = n.actions.orEmpty().filter { !it.isContextual && it.actionIntent != null }
        val replies = actions.filter { a -> a.remoteInputs.orEmpty().any { it.allowFreeFormInput } }
        val reply = replies.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }
            ?: replies.firstOrNull()
        val custom = actions
            .filter { it.remoteInputs.isNullOrEmpty() && !it.title.isNullOrBlank() }
            .take(MAX_CUSTOM_ACTIONS)
            .map { ActionInfo(it.title.toString(), it.actionIntent) }
        return reply?.let {
            ActionInfo(it.title?.toString().orEmpty(), it.actionIntent, it.remoteInputs.toList())
        } to custom
    }

    private fun parseCall(ctx: Context, n: Notification, title: String): CallInfo? {
        if (n.category != Notification.CATEGORY_CALL) return null
        val x = n.extras
        val type = x.getInt(Notification.EXTRA_CALL_TYPE, 0)
        if (type == 0) return null
        val person = x.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
        return CallInfo(
            type = type,
            caller = person?.name?.toString()?.takeIf { it.isNotBlank() } ?: title.ifBlank { ctx.getString(io.github.asdoos.wristgate.R.string.call_unknown) },
            answer = x.getParcelable(Notification.EXTRA_ANSWER_INTENT, PendingIntent::class.java),
            decline = x.getParcelable(Notification.EXTRA_DECLINE_INTENT, PendingIntent::class.java)
                ?: x.getParcelable(Notification.EXTRA_HANG_UP_INTENT, PendingIntent::class.java),
        )
    }

    fun appLabel(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }
}
