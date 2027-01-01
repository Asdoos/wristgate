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
package io.github.asdoos.wristgate.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EventLogTest {
    private fun line(reason: String, outcome: Outcome = Outcome.DROPPED) =
        LogEntry(0, "com.whatsapp", "WhatsApp", "Anna", outcome, reason).forSystemLog()

    @Test
    fun systemLogHasNoPrivateText() {
        assertEquals("DROPPED WhatsApp: app is off", line("app is off"))
        assertEquals("DROPPED WhatsApp: … is not selected", line("\"Family\" is not selected"))
        assertEquals("DROPPED WhatsApp: quiet time …", line("quiet time \"Therapy\""))
        assertEquals("DROPPED WhatsApp: channel is off …", line("channel is off (chat_anna@example.com)"))
        // the same reason for a summary that was held during a pause
        assertEquals(
            "DROPPED WhatsApp: summary dropped: channel is off …",
            line("summary dropped: channel is off (chat_anna@example.com)"),
        )
        assertEquals("ACTION WhatsApp: button … pressed", line("button \"Call Anna\" pressed", Outcome.ACTION))
        // quotes and line breaks inside the reply
        assertEquals("ACTION WhatsApp: reply sent: …", line("reply sent: \"she said \"yes\"\nsee you\"", Outcome.ACTION))
        // other details stay
        assertEquals("HELD WhatsApp: pause: held (3), summary at 10:00", line("pause: held (3), summary at 10:00", Outcome.HELD))
    }
}
