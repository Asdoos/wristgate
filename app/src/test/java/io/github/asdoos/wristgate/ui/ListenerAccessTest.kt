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
package io.github.asdoos.wristgate.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerAccessTest {

    private val own = "io.github.asdoos.wristgate/io.github.asdoos.wristgate.notify.NotificationListener"

    @Test
    fun findsGarminConnectAmongTheListeners() {
        assertTrue(Setup.hasListener("$own:${Setup.GARMIN_CONNECT}/com.garmin.android.Listener", Setup.GARMIN_CONNECT))
    }

    @Test
    fun garminConnectIsOff() {
        assertFalse(Setup.hasListener(own, Setup.GARMIN_CONNECT))
        assertFalse(Setup.hasListener("", Setup.GARMIN_CONNECT))
    }

    @Test
    fun similarPackageNamesDoNotCount() {
        assertFalse(Setup.hasListener("${Setup.GARMIN_CONNECT}.beta/a.B", Setup.GARMIN_CONNECT))
    }
}
