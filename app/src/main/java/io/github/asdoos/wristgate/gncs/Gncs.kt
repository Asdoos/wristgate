/*
 * Wristgate – filtered phone notifications on Garmin watches
 * Copyright (C) 2026 Wristgate contributors
 *
 * Based on the Garmin protocol implementation of Gadgetbridge
 * (https://codeberg.org/Freeyourgadget/Gadgetbridge), Copyright (C) 2023-2026 Petr Kadlec,
 * Daniele Gobbetti, José Rebelo, Thomas Kuehne and other Gadgetbridge contributors.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License as published by the Free Software Foundation, either version 3
 * of the License, or (at your option) any later version. It is distributed WITHOUT ANY WARRANTY.
 * See the LICENSE file for details.
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package io.github.asdoos.wristgate.gncs

/** GNCS constants (Garmin's ANCS variant). */
object Gncs {
    // NOTIFICATION_UPDATE types
    const val UPDATE_ADD = 0
    const val UPDATE_MODIFY = 1
    const val UPDATE_REMOVE = 2

    /** Event flags: FOREGROUND (bit 1) | ACTION_DECLINE (bit 4), as Gadgetbridge always sends. */
    const val EVENT_FLAGS = 0x12

    /** Phone flags: NEW_ACTIONS (bit 1), HAS_ATTACHMENTS (bit 2). */
    const val PHONE_FLAG_NEW_ACTIONS = 0x02
    const val PHONE_FLAG_HAS_ATTACHMENTS = 0x04

    // Categories
    const val CAT_OTHER = 0
    const val CAT_INCOMING_CALL = 1
    const val CAT_MISSED_CALL = 2
    const val CAT_VOICEMAIL = 3
    const val CAT_SOCIAL = 4
    const val CAT_SCHEDULE = 5
    const val CAT_EMAIL = 6
    const val CAT_NEWS = 7
    const val CAT_HEALTH = 8
    const val CAT_BUSINESS = 9
    const val CAT_LOCATION = 10
    const val CAT_ENTERTAINMENT = 11
    const val CAT_SMS = 12

    // NOTIFICATION_CONTROL commands
    const val CMD_GET_NOTIFICATION_ATTRIBUTES = 0
    const val CMD_GET_APP_ATTRIBUTES = 1
    const val CMD_PERFORM_LEGACY_ACTION = 2
    const val CMD_PERFORM_ACTION = 128

    // Attributes
    const val ATTR_APP_IDENTIFIER = 0
    const val ATTR_TITLE = 1
    const val ATTR_SUBTITLE = 2
    const val ATTR_MESSAGE = 3
    const val ATTR_MESSAGE_SIZE = 4
    const val ATTR_DATE = 5
    const val ATTR_NEGATIVE_ACTION_LABEL = 7
    const val ATTR_PHONE_NUMBER = 126
    const val ATTR_ACTIONS = 127
    const val ATTR_MEDIA_OBJECT_COUNT = 128
    const val ATTR_CONVERSATION_ID = 129

    /** App identifiers Garmin Connect uses for calls instead of the dialer's package. */
    const val APP_INCOMING_CALL = "com.garmin.gncs.phone.incoming"
    const val APP_MISSED_CALL = "com.garmin.gncs.phone.missed"

    // Actions
    const val ACTION_CUSTOM_1 = 1
    const val ACTION_CUSTOM_5 = 5
    const val ACTION_REPLY_INCOMING_CALL = 94
    const val ACTION_REPLY_MESSAGES = 95
    const val ACTION_ACCEPT_INCOMING_CALL = 96
    const val ACTION_REJECT_INCOMING_CALL = 97
    const val ACTION_DISMISS = 98
    const val ACTION_BLOCK_APPLICATION = 99

    // Icon position bit vector
    const val ICON_NONE = 0x00
    const val ICON_BOTTOM = 0x01
    const val ICON_RIGHT = 0x02
    const val ICON_LEFT = 0x04

    fun actionName(code: Int): String = when (code) {
        in ACTION_CUSTOM_1..ACTION_CUSTOM_5 -> "button $code"
        ACTION_REPLY_INCOMING_CALL -> "call: decline with message"
        ACTION_REPLY_MESSAGES -> "reply"
        ACTION_ACCEPT_INCOMING_CALL -> "answer call"
        ACTION_REJECT_INCOMING_CALL -> "decline call"
        ACTION_DISMISS -> "dismiss"
        ACTION_BLOCK_APPLICATION -> "block app"
        else -> "action $code"
    }
}

data class WatchAction(val code: Int, val label: String, val icon: Int = Gncs.ICON_NONE)

/** One notification as the watch sees it. [key] links it back to the Android notification. */
data class WatchNotification(
    val id: Int,
    val key: String,
    val app: String,
    val title: String,
    val subtitle: String,
    val message: String,
    val whenMs: Long,
    val category: Int,
    val actions: List<WatchAction>,
    /** The chat's shortcut id (like Garmin Connect sends it); empty for non-chats. */
    val conversationId: String = "",
    /** A picture is available; the watch asks for it with a protobuf MediaRequest. */
    val hasImage: Boolean = false,
) {
    /** Title and subtitle in one line, for the history and for spotting duplicates. */
    val fullTitle: String get() = if (subtitle.isEmpty()) title else "$title · $subtitle"
}
