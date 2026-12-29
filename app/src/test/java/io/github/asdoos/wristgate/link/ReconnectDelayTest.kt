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
package io.github.asdoos.wristgate.link

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectDelayTest {
    @Test
    fun hurriesOnlyWhileACallRingsAndTheWatchDidNotRefuse() {
        assertEquals(5_000L, WatchLink.reconnectDelay(5_000L, callRinging = false))
        assertEquals(500L, WatchLink.reconnectDelay(5_000L, callRinging = true))
        assertEquals(60_000L, WatchLink.reconnectDelay(60_000L, callRinging = true))
    }
}
