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
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.asdoos.wristgate.Hub
import io.github.asdoos.wristgate.R
import io.github.asdoos.wristgate.data.Outcome

/**
 * A notification of our own with a reply field and a "read" button, forwarded past all rules.
 * Lets the user try replies and buttons on the watch without anyone having to message them.
 */
object SelfTest {
    const val CHANNEL = "selftest"
    private const val NOTIFICATION_ID = 42
    private const val ACTION_REPLY = "io.github.asdoos.wristgate.SELFTEST_REPLY"
    private const val ACTION_READ = "io.github.asdoos.wristgate.SELFTEST_READ"
    private const val KEY_TEXT = "text"

    fun post(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.selftest_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val question = ctx.getString(R.string.selftest_question)
        val title = ctx.getString(R.string.selftest_title)

        val reply = PendingIntent.getBroadcast(
            ctx, 1, Intent(ctx, SelfTestReceiver::class.java).setAction(ACTION_REPLY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE, // mutable: the reply text is filled in
        )
        val read = PendingIntent.getBroadcast(
            ctx, 2, Intent(ctx, SelfTestReceiver::class.java).setAction(ACTION_READ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val replyAction = Notification.Action.Builder(null, ctx.getString(R.string.watch_reply), reply)
            .addRemoteInput(RemoteInput.Builder(KEY_TEXT).setLabel(ctx.getString(R.string.selftest_reply_label)).build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .setAllowGeneratedReplies(true) // lets Android suggest smart replies
            .build()
        val readAction = Notification.Action.Builder(null, ctx.getString(R.string.selftest_read), read)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .build()

        nm.notify(
            NOTIFICATION_ID,
            Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_watch)
                .setContentTitle(title)
                .setContentText(question)
                // a real chat message with a question, so Android may suggest smart replies
                .setStyle(
                    Notification.MessagingStyle(android.app.Person.Builder().setName(ctx.getString(R.string.selftest_me)).build())
                        .addMessage(question, System.currentTimeMillis(), android.app.Person.Builder().setName(title).build())
                )
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setWhen(System.currentTimeMillis())
                .addAction(replyAction)
                .addAction(readAction)
                .build(),
        )
        Hub.log.add(ctx.packageName, ctx.getString(R.string.app_name), title, Outcome.SENT, "self test shown on phone")
    }

    fun onAction(ctx: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TEXT)?.toString()
        val result = when (intent.action) {
            // worded like the listener's own entries, so the history explains them
            ACTION_REPLY -> "reply sent: \"${text.orEmpty()}\""
            ACTION_READ -> "button \"${ctx.getString(R.string.selftest_read)}\" pressed"
            else -> return
        }
        Hub.log.add(ctx.packageName, ctx.getString(R.string.app_name), ctx.getString(R.string.selftest_title), Outcome.ACTION, result)
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }
}

class SelfTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = SelfTest.onAction(context, intent)
}
