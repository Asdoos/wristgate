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

import androidx.annotation.StringRes
import io.github.asdoos.wristgate.R
import io.github.asdoos.wristgate.notify.NotificationListener
import io.github.asdoos.wristgate.rules.Rules

/**
 * Turns the decision log's technical reasons into words for people: a short status for the list,
 * an explanation for "why?", and where possible a one-tap fix. Pure Kotlin, unit-tested. Works on
 * the stored reason strings; entries written by versions before 0.7 (in German) are translated
 * first, so they read the same way. The words come from string resources ([Text]), so the UI
 * shows them in the phone's language.
 */
object Explain {

    enum class Kind { WATCH, KEPT, HELD, FROM_WATCH }

    /** A text to show: a string resource with arguments (other texts or lists of them), or raw text. */
    sealed interface Text {
        data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : Text
        data class Raw(val value: String) : Text
    }

    /** A setting change that would have let this notification through. */
    sealed interface Fix {
        val pkg: String

        data class EnableApp(override val pkg: String) : Fix
        data class SendWhenUnlocked(override val pkg: String) : Fix
        data class BypassQuiet(override val pkg: String) : Fix
        data class BypassWorkout(override val pkg: String) : Fix
        data class EnableChannel(override val pkg: String, val channelId: String) : Fix
        data class SelectChat(override val pkg: String, val chat: String, val selected: Boolean) : Fix
    }

    data class Explanation(val kind: Kind, val status: Text, val why: Text? = null, val fix: Fix? = null)

    private val PAUSE_HELD = Regex("""pause: held \((\d+)\), summary at (.+)""")
    private val PAUSE_SENT = Regex("""summary after pause \(\+(\d+)\)""")
    private val CHANNEL = Regex("""channel is off \((.*)\)""")
    private val CLASSIFIED = Regex("""Android classifies it as (.+)""")
    private val NOT_SELECTED = Regex(""""(.+)" is not selected""")
    private val EXCLUDED = Regex(""""(.+)" is excluded""")
    private val QUIET = Regex("""quiet time "(.+)"""")
    private val MUTED = Regex("""watch muted until (.+)""")
    private val REPLY = Regex("""(?:suggested )?reply sent: "(.*)"""")
    private val BUTTON = Regex("""button "(.+)" pressed""")

    private val CATEGORIES = mapOf(
        "promotions" to R.string.cat_promotions,
        "recs" to R.string.cat_recs,
        "news" to R.string.cat_news,
        "social" to R.string.cat_social,
    )

    private fun res(@StringRes id: Int, vararg args: Any) = Text.Res(id, args.toList())

    private fun kept(what: Any) = res(R.string.ex_kept, what)

    fun of(e: LogEntry): Explanation {
        val reason = Legacy.toEnglish(e.reason)
        return when (e.outcome) {
            Outcome.SENT -> sent(reason)
            Outcome.DROPPED -> dropped(e.pkg, e.appLabel, reason)
            Outcome.HELD -> held(reason)
            Outcome.ACTION -> action(reason)
        }
    }

    private fun sent(reason: String): Explanation {
        if (reason.startsWith("self test") || reason.startsWith("test")) return Explanation(Kind.WATCH, res(R.string.ex_test))
        if (reason == NotificationListener.CALL_PASSED) return Explanation(Kind.WATCH, res(R.string.ex_call_passed))
        if (reason == NotificationListener.CALL_PASSED_LATE) {
            return Explanation(Kind.WATCH, res(R.string.ex_call_late), res(R.string.ex_call_late_why))
        }
        val parts = buildList {
            when {
                reason.startsWith("call") -> add(res(R.string.ex_call))
                reason.contains("added later") -> add(
                    res(
                        when {
                            reason.contains("summary") && reason.contains("reply suggestions") -> R.string.ex_both_late
                            reason.contains("summary") -> R.string.ex_summary_late
                            else -> R.string.ex_replies_late
                        },
                    ),
                )
                else -> PAUSE_SENT.find(reason)?.let { add(res(R.string.ex_collected, it.groupValues[1].toInt() + 1)) }
            }
            when {
                reason.endsWith("with contact picture") -> add(res(R.string.ex_profile))
                reason.endsWith("with picture") -> add(res(R.string.ex_photo))
            }
        }
        return Explanation(Kind.WATCH, if (parts.isEmpty()) res(R.string.ex_on_watch) else res(R.string.ex_on_watch_with, parts))
    }

    private fun dropped(pkg: String, app: String, reason: String): Explanation {
        if (reason.startsWith("summary dropped: ")) {
            val inner = reason.removePrefix("summary dropped: ")
            if (inner == "read on phone") {
                return Explanation(Kind.KEPT, res(R.string.ex_read_on_phone), res(R.string.ex_read_on_phone_why))
            }
            return dropped(pkg, app, inner)
        }
        val classified = CLASSIFIED.find(reason)
        return when {
            reason == "app is off" -> Explanation(
                Kind.KEPT, kept(res(R.string.ex_app_off, app)), res(R.string.ex_app_off_why, app), Fix.EnableApp(pkg),
            )
            reason == "phone in use" -> Explanation(
                Kind.KEPT, kept(res(R.string.ex_in_use)), res(R.string.ex_in_use_why), Fix.SendWhenUnlocked(pkg),
            )
            reason == "duplicate" -> Explanation(Kind.KEPT, kept(res(R.string.ex_duplicate)), res(R.string.ex_duplicate_why))
            reason == "calls are off" -> Explanation(Kind.KEPT, kept(res(R.string.ex_calls_off)), res(R.string.ex_calls_off_why))
            reason == NotificationListener.CALL_SCREENED -> Explanation(
                Kind.KEPT, kept(res(R.string.ex_call_screened)), res(R.string.ex_call_screened_why),
            )
            reason == NotificationListener.CALL_UNTYPED -> Explanation(
                Kind.KEPT, kept(res(R.string.ex_call_untyped)), res(R.string.ex_call_untyped_why, app),
            )
            reason == Rules.WORKOUT -> Explanation(
                Kind.KEPT, kept(res(R.string.ex_workout)), res(R.string.ex_workout_why, app), Fix.BypassWorkout(pkg),
            )
            reason == Rules.WORKOUT_CALLS -> Explanation(Kind.KEPT, kept(res(R.string.ex_workout)), res(R.string.ex_workout_calls_why))
            classified != null -> {
                val category = classified.groupValues[1]
                val what: Text = CATEGORIES[category]?.let { res(it) } ?: Text.Raw(category)
                Explanation(Kind.KEPT, kept(res(R.string.ex_classified, what)), res(R.string.ex_classified_why, what))
            }
            else -> CHANNEL.find(reason)?.let {
                Explanation(
                    Kind.KEPT, kept(res(R.string.ex_channel_off)), res(R.string.ex_channel_off_why, app),
                    Fix.EnableChannel(pkg, it.groupValues[1]),
                )
            } ?: NOT_SELECTED.find(reason)?.let {
                val chat = it.groupValues[1]
                Explanation(
                    Kind.KEPT, kept(res(R.string.ex_not_selected, chat)), res(R.string.ex_not_selected_why, app),
                    Fix.SelectChat(pkg, chat, true),
                )
            } ?: EXCLUDED.find(reason)?.let {
                val chat = it.groupValues[1]
                Explanation(
                    Kind.KEPT, kept(res(R.string.ex_excluded, chat)), res(R.string.ex_excluded_why, app),
                    Fix.SelectChat(pkg, chat, false),
                )
            } ?: QUIET.find(reason)?.let {
                val name = it.groupValues[1]
                Explanation(Kind.KEPT, kept(Text.Raw(name)), res(R.string.ex_quiet_why, name), Fix.BypassQuiet(pkg))
            } ?: MUTED.find(reason)?.let {
                Explanation(Kind.KEPT, kept(res(R.string.ex_muted)), res(R.string.ex_muted_why, it.groupValues[1]))
            } ?: Explanation(Kind.KEPT, kept(Text.Raw(reason.capitalized())))
        }
    }

    private fun held(reason: String): Explanation {
        if (reason == NotificationListener.CALL_WAITING) {
            return Explanation(Kind.HELD, res(R.string.ex_call_waiting), res(R.string.ex_call_waiting_why))
        }
        val m = PAUSE_HELD.find(reason)
        return Explanation(
            Kind.HELD,
            if (m != null) res(R.string.ex_held, m.groupValues[2]) else res(R.string.ex_held_plain),
            res(R.string.ex_held_why),
        )
    }

    private fun action(reason: String): Explanation {
        val status: Text = REPLY.find(reason)?.let { res(R.string.ex_reply, it.groupValues[1]) }
            ?: BUTTON.find(reason)?.let { res(R.string.ex_button, it.groupValues[1]) }
            ?: when {
                reason == "dismissed on watch" -> res(R.string.ex_dismissed)
                reason == "call declined" -> res(R.string.ex_declined)
                reason == "answer call" -> res(R.string.ex_answered)
                listOf("not possible", "failed", "without text", "not supported").any { reason.contains(it) } ->
                    res(R.string.ex_action_failed)
                else -> Text.Raw(reason.capitalized())
            }
        return Explanation(Kind.FROM_WATCH, status)
    }

    private fun String.capitalized() = replaceFirstChar { it.uppercaseChar() }

    /** Reasons as versions before 0.7 wrote them (German), translated to today's wording. */
    internal object Legacy {
        private val LABELS = mapOf("Werbung" to "promotions", "Empfehlung" to "recs", "Neuigkeit" to "news", "Soziales" to "social")

        private val RULES: List<Pair<Regex, (MatchResult) -> String>> = listOf(
            Regex("""^Zusammenfassung entfällt: (.*)$""") to { m -> "summary dropped: " + toEnglish(m.groupValues[1]) },
            Regex("""^nachträglich: (.*)$""") to { m -> "later: " + toEnglish(m.groupValues[1]) },
            Regex("""^am Handy gelesen$""") to { _ -> "read on phone" },
            Regex("""^nicht mehr aktuell$""") to { _ -> "no longer current" },
            Regex("""^App ist ausgeschaltet$""") to { _ -> "app is off" },
            Regex("""^Kanal ist ausgeschaltet \((.*)\)$""") to { m -> "channel is off (${m.groupValues[1]})" },
            Regex("""^Android stuft es als (.+) ein$""") to { m ->
                "Android classifies it as ${LABELS[m.groupValues[1]] ?: m.groupValues[1]}"
            },
            Regex("""^„(.+)“ ist nicht ausgewählt$""") to { m -> "\"${m.groupValues[1]}\" is not selected" },
            Regex("""^„(.+)“ ist ausgeschlossen$""") to { m -> "\"${m.groupValues[1]}\" is excluded" },
            Regex("""^Uhr ist stumm bis (.+)$""") to { m -> "watch muted until ${m.groupValues[1]}" },
            Regex("""^Handy wird gerade benutzt$""") to { _ -> "phone in use" },
            Regex("""^Ruhezeit „(.+)“$""") to { m -> "quiet time \"${m.groupValues[1]}\"" },
            Regex("""^Anrufe sind ausgeschaltet$""") to { _ -> "calls are off" },
            Regex("""^doppelt$""") to { _ -> "duplicate" },
            Regex("""^Pause: gesammelt \((\d+)\), Zusammenfassung um (.+)$""") to { m ->
                "pause: held (${m.groupValues[1]}), summary at ${m.groupValues[2]}"
            },
            Regex("""^Zusammenfassung nach der Pause \(\+(\d+)\)(.*)$""") to { m -> "summary after pause (+${m.groupValues[1]})" + pictures(m.groupValues[2]) },
            Regex("""^Anruf an die Uhr(.*)$""") to { m -> "call sent to watch" + pictures(m.groupValues[1]) },
            Regex("""^an die Uhr gesendet(.*)$""") to { m -> "sent to watch" + pictures(m.groupValues[1]) },
            Regex("""^Selbsttest.*$""") to { _ -> "self test" },
            Regex("""^Test-Knopf$""") to { _ -> "test button" },
            Regex("""^(.*) nachgereicht$""") to { m ->
                m.groupValues[1].replace("Zusammenfassung", "summary").replace("Antwortvorschläge", "reply suggestions")
                    .replace(" und ", " and ") + " added later"
            },
            Regex("""^auf der Uhr weggewischt$""") to { _ -> "dismissed on watch" },
            Regex("""^Anruf abgelehnt$""") to { _ -> "call declined" },
            Regex("""^Anruf annehmen$""") to { _ -> "answer call" },
            Regex("""^Antwort(?:vorschlag)? gesendet: „(.*)“$""") to { m -> "reply sent: \"${m.groupValues[1]}\"" },
            Regex("""^Knopf „(.+)“ ausgelöst$""") to { m -> "button \"${m.groupValues[1]}\" pressed" },
            Regex("""^(.*)(nicht möglich|fehlgeschlagen|ohne Text|nicht unterstützt)(.*)$""") to { _ -> "action failed" },
        )

        private fun pictures(rest: String) = when (rest) {
            ", mit Kontaktbild" -> ", with contact picture"
            ", mit Bild" -> ", with picture"
            else -> rest
        }

        fun toEnglish(reason: String): String {
            for ((regex, convert) in RULES) {
                regex.find(reason)?.let { return convert(it) }
            }
            return reason
        }
    }
}
