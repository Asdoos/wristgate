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

import io.github.asdoos.wristgate.R
import io.github.asdoos.wristgate.notify.NotificationListener
import io.github.asdoos.wristgate.rules.Rules
import io.github.asdoos.wristgate.data.Explain.Fix
import io.github.asdoos.wristgate.data.Explain.Kind
import io.github.asdoos.wristgate.data.Explain.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExplainTest {

    private fun e(outcome: Outcome, reason: String) = LogEntry(0, "com.whatsapp", "WhatsApp", "Ben", outcome, reason)
    private fun res(id: Int, vararg args: Any) = Text.Res(id, args.toList())
    private fun kept(what: Any) = res(R.string.ex_kept, what)
    private fun status(outcome: Outcome, reason: String) = Explain.of(e(outcome, reason)).status

    @Test
    fun sentEntriesSayWhatReachedTheWatch() {
        assertEquals(res(R.string.ex_on_watch), status(Outcome.SENT, "sent to watch"))
        assertEquals(res(R.string.ex_on_watch_with, listOf(res(R.string.ex_photo))), status(Outcome.SENT, "sent to watch, with picture"))
        assertEquals(
            res(R.string.ex_on_watch_with, listOf(res(R.string.ex_profile))),
            status(Outcome.SENT, "sent to watch, with contact picture"),
        )
        assertEquals(res(R.string.ex_on_watch_with, listOf(res(R.string.ex_call))), status(Outcome.SENT, "call sent to watch"))
        assertEquals(
            res(R.string.ex_on_watch_with, listOf(res(R.string.ex_collected, 4))),
            status(Outcome.SENT, "summary after pause (+3)"),
        )
        assertEquals(res(R.string.ex_test), status(Outcome.SENT, "test button"))
        assertEquals(res(R.string.ex_test), status(Outcome.SENT, "self test shown on phone"))
        assertEquals(
            res(R.string.ex_on_watch_with, listOf(res(R.string.ex_replies_late))),
            status(Outcome.SENT, "2 reply suggestions added later"),
        )
        assertEquals(
            res(R.string.ex_on_watch_with, listOf(res(R.string.ex_both_late))),
            status(Outcome.SENT, "summary and 2 reply suggestions added later"),
        )
        assertEquals(Kind.WATCH, Explain.of(e(Outcome.SENT, "sent to watch")).kind)
    }

    @Test
    fun callsSayHowFarTheyGot() {
        assertEquals(res(R.string.ex_call_passed), status(Outcome.SENT, NotificationListener.CALL_PASSED))
        assertEquals(res(R.string.ex_call_late), status(Outcome.SENT, NotificationListener.CALL_PASSED_LATE))
        assertEquals(res(R.string.ex_call_waiting), status(Outcome.HELD, NotificationListener.CALL_WAITING))
        assertEquals(kept(res(R.string.ex_call_screened)), status(Outcome.DROPPED, NotificationListener.CALL_SCREENED))
        assertEquals(kept(res(R.string.ex_call_untyped)), status(Outcome.DROPPED, NotificationListener.CALL_UNTYPED))
    }

    @Test
    fun droppedEntriesExplainAndOfferAFix() {
        val inUse = Explain.of(e(Outcome.DROPPED, "phone in use"))
        assertEquals(kept(res(R.string.ex_in_use)), inUse.status)
        assertEquals(Fix.SendWhenUnlocked("com.whatsapp"), inUse.fix)

        val off = Explain.of(e(Outcome.DROPPED, "app is off"))
        assertEquals(Fix.EnableApp("com.whatsapp"), off.fix)
        assertEquals(kept(res(R.string.ex_app_off, "WhatsApp")), off.status)
        assertEquals(Fix.EnableChannel("com.whatsapp", "status"), Explain.of(e(Outcome.DROPPED, "channel is off (status)")).fix)
        assertEquals(Fix.SelectChat("com.whatsapp", "Ben", true), Explain.of(e(Outcome.DROPPED, "\"Ben\" is not selected")).fix)
        assertEquals(Fix.SelectChat("com.whatsapp", "Ben", false), Explain.of(e(Outcome.DROPPED, "\"Ben\" is excluded")).fix)
        val quiet = Explain.of(e(Outcome.DROPPED, "quiet time \"Night\""))
        assertEquals(kept(Text.Raw("Night")), quiet.status)
        assertEquals(Fix.BypassQuiet("com.whatsapp"), quiet.fix)

        val ad = Explain.of(e(Outcome.DROPPED, "later: Android classifies it as promotions"))
        assertEquals(kept(res(R.string.ex_classified, res(R.string.cat_promotions))), ad.status)
        assertNull(ad.fix)
        assertEquals(kept(res(R.string.ex_duplicate)), status(Outcome.DROPPED, "duplicate"))
        assertEquals(kept(res(R.string.ex_muted)), status(Outcome.DROPPED, "watch muted until 15:35"))

        val workout = Explain.of(e(Outcome.DROPPED, Rules.WORKOUT))
        assertEquals(kept(res(R.string.ex_workout)), workout.status)
        assertEquals(res(R.string.ex_workout_why, "WhatsApp"), workout.why)
        assertEquals(Fix.BypassWorkout("com.whatsapp"), workout.fix)
        val workoutCall = Explain.of(e(Outcome.DROPPED, Rules.WORKOUT_CALLS))
        assertEquals(res(R.string.ex_workout_calls_why), workoutCall.why)
        assertNull(workoutCall.fix)
        // a pause summary that ends during a workout
        assertEquals(kept(res(R.string.ex_workout)), status(Outcome.DROPPED, "summary dropped: ${Rules.WORKOUT}"))
    }

    @Test
    fun droppedPauseSummariesUseTheInnerReason() {
        assertEquals(res(R.string.ex_read_on_phone), status(Outcome.DROPPED, "summary dropped: read on phone"))
        assertEquals(kept(res(R.string.ex_in_use)), status(Outcome.DROPPED, "summary dropped: phone in use"))
        // unknown reasons are shown as they are
        assertEquals(kept(Text.Raw("Something")), status(Outcome.DROPPED, "something"))
    }

    @Test
    fun heldAndWatchActions() {
        val held = Explain.of(e(Outcome.HELD, "pause: held (2), summary at 13:20"))
        assertEquals(res(R.string.ex_held, "13:20"), held.status)
        assertEquals(Kind.HELD, held.kind)
        assertEquals(res(R.string.ex_reply, "Yes, sure!"), status(Outcome.ACTION, "reply sent: \"Yes, sure!\""))
        assertEquals(res(R.string.ex_reply, "Ok"), status(Outcome.ACTION, "suggested reply sent: \"Ok\""))
        assertEquals(res(R.string.ex_button, "Read"), status(Outcome.ACTION, "button \"Read\" pressed"))
        assertEquals(res(R.string.ex_dismissed), status(Outcome.ACTION, "dismissed on watch"))
        assertEquals(res(R.string.ex_answered), status(Outcome.ACTION, "answer call"))
        assertEquals(res(R.string.ex_action_failed), status(Outcome.ACTION, "reply not possible (notification gone)"))
    }

    /** Entries written before version 0.7 are German; they must still read correctly. */
    @Test
    fun germanEntriesFromOlderVersions() {
        assertEquals(res(R.string.ex_on_watch_with, listOf(res(R.string.ex_photo))), status(Outcome.SENT, "an die Uhr gesendet, mit Bild"))
        assertEquals(res(R.string.ex_on_watch_with, listOf(res(R.string.ex_call))), status(Outcome.SENT, "Anruf an die Uhr"))
        assertEquals(res(R.string.ex_test), status(Outcome.SENT, "Test-Knopf"))
        assertEquals(Fix.SendWhenUnlocked("com.whatsapp"), Explain.of(e(Outcome.DROPPED, "Handy wird gerade benutzt")).fix)
        assertEquals(Fix.SelectChat("com.whatsapp", "Ben", true), Explain.of(e(Outcome.DROPPED, "„Ben“ ist nicht ausgewählt")).fix)
        assertEquals(kept(Text.Raw("Nachtruhe")), status(Outcome.DROPPED, "Ruhezeit „Nachtruhe“"))
        assertEquals(
            kept(res(R.string.ex_classified, res(R.string.cat_promotions))),
            status(Outcome.DROPPED, "nachträglich: Android stuft es als Werbung ein"),
        )
        assertEquals(res(R.string.ex_read_on_phone), status(Outcome.DROPPED, "Zusammenfassung entfällt: am Handy gelesen"))
        assertEquals(res(R.string.ex_held, "13:20"), status(Outcome.HELD, "Pause: gesammelt (2), Zusammenfassung um 13:20"))
        assertEquals(res(R.string.ex_reply, "Ja"), status(Outcome.ACTION, "Antwort gesendet: „Ja“"))
        assertEquals(res(R.string.ex_action_failed), status(Outcome.ACTION, "Antworten nicht möglich (Meldung schon weg)"))
        assertEquals(
            res(R.string.ex_on_watch_with, listOf(res(R.string.ex_both_late))),
            status(Outcome.SENT, "Zusammenfassung und 2 Antwortvorschläge nachgereicht"),
        )
    }
}
