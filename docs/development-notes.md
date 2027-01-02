# Wristgate – development notes

Notes from development: how the app talks to the watch, what was found out on the way, and what has been verified on a real device. The app was called “GarminNotify” up to version 0.6.

## Goal

An Android app filters the phone’s notifications and sends them directly over Bluetooth to a Garmin watch (developed with a Venu 3S). Garmin Connect stays installed and connected and keeps handling sync, weather, music and updates. It only loses the notifications.

## What the proof of concept showed

- The watch accepts the app as a second Multi-Link client next to Garmin Connect.
- Notifications show up with title, text and buttons. Button presses come back to the app.
- The watch gives the notification subscription (GNCS) to **one** client only.
- If Garmin Connect has no notification access in Android, the subscription goes to Wristgate, even when Garmin Connect connected first. Garmin Connect does not need to restart for this.
- The Forerunner 245 Music behaves differently ([#5](https://github.com/Asdoos/wristgate/issues/5)): while Garmin Connect stays connected, it does not subscribe to Wristgate after setup, a reconnect or an app update. Turning Bluetooth off and on or restarting Garmin Connect helps. Wristgate cannot do either itself, so it reads Android’s list of enabled listeners, shows the fitting steps and posts a phone notification if the watch is connected for 30 seconds without subscribing.
- Without Wristgate, Garmin Connect gets the subscription back.
- Android freezes background apps, so the app needs a foreground service.

## Architecture

```
Android notification
  → NotificationListener   reads app, channel, category, title, text, chat lines, buttons
  → NotificationParser     turns it into one uniform record
  → Rules                  send, drop or hold (always with a reason)
  → Forwarder              app name in the title, readable group chats, buttons
  → GncsServer             keeps the records for the watch and answers its requests
  → WatchLink (GFDI)       Bluetooth connection over Multi-Link
  → watch
Button on the watch → GncsServer → matching Android action (dismiss, reply, …)
```

| Package | Responsibility |
|---|---|
| `link/` | Multi-Link channel, GFDI framing, COBS, CRC, handshake, minimal protobuf, reconnecting |
| `gncs/` | Subscription state, announcing, delivering contents, removing, actions from the watch, picture transfers |
| `notify/` | NotificationListenerService, parser for plain notifications, chats (MessagingStyle) and calls, pictures |
| `rules/` | Rules, quiet times, duplicate filter, pauses with summary |
| `data/` | Settings, backup format (JSON), decision history (SQLite), plain-language explanations of the history |
| `service/` | Foreground service and companion device presence, so Android neither freezes the app nor misses the watch coming into range |
| `ui/` | Jetpack Compose interface |

## How a notification is handled

1. **Ignore:** own notifications, ongoing ones (music, navigation, downloads), group summaries, empty updates.
2. **App on?** New apps start switched off. The app remembers every app that posts something and asks about new ones.
3. **Notification types:** per app, single channels can be switched off. Android only reveals other apps’ channels to a registered companion app.
4. **Android’s classification:** promotions and recommendations are kept away by default.
5. **Chats and senders:** allow or block list per app, e.g. only selected WhatsApp chats.
6. **Muted:** “mute watch for 1 hour” keeps everything away, calls included.
7. **Only while locked:** if the phone is in use, the notification is dropped, not sent later.
8. **Quiet times:** weekdays and times, also across midnight. Single apps can be let through.
9. **Workout:** if switched on, only selected apps get through while the watch records an activity (also paused or stopped but not saved). Calls still ring unless that is switched off. The watch is only asked when the answer would change the outcome.
10. **Duplicates:** same app, title and text within a few minutes, as long as the earlier notification is still on the phone. If the phone removes the earlier one while a skipped repeat is still there, the repeat silently takes its place on the watch (same id, MODIFY), if its app, channel, classification and chat are still allowed. The watch should not buzz again for it; this was not confirmed on a watch yet. If the watch no longer has that id, e.g. after a reconnect, nothing is sent.
11. **Pause:** per chat for messengers, otherwise per app. What arrives during the pause is collected and sent as one notification when it ends (“+3 more messages”).
12. **Format:** the app name as the title and the chat or title below it as the subtitle, the newest chat lines as “Anna: …”.
13. **Send** with buttons: reply (if the app offers it), up to three of the app’s own buttons, Android’s reply suggestions in the free slots, dismiss.
14. **History:** time, app, title, outcome and reason. `data/Explain.kt` turns the stored reasons into plain words and, where possible, offers a one-tap fix.

When the notification disappears on the phone, it is removed from the watch too.

## Calls

Whoever holds the subscription also gets the calls, so they must work from day one. The phone app posts an incoming call as a notification of category `call` with answer and decline actions (CallStyle). Wristgate sends it to the watch with Garmin’s identifier `com.garmin.gncs.phone.incoming` and wires up the buttons. No phone permissions are needed.

The watch forgets everything when a session ends. Calls are therefore never queued: whenever the watch subscribes, and whenever Android connects the notification listener, Wristgate looks at the call notifications that exist at that moment, sends the ones still ringing with their old id and removes the ones that ended. `RingingCalls` remembers which call went to which session, so one call is not announced twice. A call that arrives while a reconnect is waiting triggers it at once, except when the watch refused the registration. If the watch asks for a notification that no longer exists, it gets a REMOVE, as from Garmin Connect.

To find out why a call did not ring, look at the history first (“passed to the watch” only means handed to the Bluetooth connection) and then at the connection log: “Announcing call”, “Watch asks for call” and “Watch received call” show how far it got. “Reconnecting … late” means the phone was asleep.

Garmin Connect 5.31 additionally has an InCallService and combines the notification with the phone’s call state. Wristgate does not do this yet; it needs MANAGE_ONGOING_CALLS and an association with the watch profile.

Missed calls go out as `com.garmin.gncs.phone.missed`.

## Protocol details

- **Icons:** the watch picks a notification’s icon by its GNCS category. Wristgate follows Garmin Connect 5.31: first its table of known apps (WhatsApp → social, Gmail → email, Google Messages → SMS …), then the notification’s Android category (social, msg, email, event), then the default SMS app, otherwise “other”.
- **Conversation:** attribute 129 is the CONVERSATION_ID; Garmin Connect puts the chat’s shortcut id there.
- **Pictures:** Wristgate reads the picture of the newest chat message or a notification’s big picture and flags the notification with HAS_ATTACHMENTS (MEDIA_OBJECT_COUNT 1). The watch then asks via protobuf (Smart 49 → GNCS MediaRequest) for a given width, Wristgate answers with a MediaResponse and a transfer id, and the watch fetches the data through the DataTransferService (Smart 7) in chunks of up to 461 bytes. With high connection priority during the transfer and writes without response, a 7 KB picture takes about 2.5 seconds instead of 12. Chats without a photo get the last sender’s profile picture.
- **Replies:** the watch offers its own canned replies. The chosen text arrives as PERFORM_NOTIFICATION_ACTION 95 and is sent through the notification’s RemoteInput action.
- **Battery:** right after registering and then every 15 minutes, Wristgate sends a protobuf request (Smart 8 → DeviceStatus RemoteDeviceBatteryStatusRequest). The watch answers with status, level and battery state (normal, low, critical, charging); the Venu 3S sends no estimate of the hours left. When the watch reports a changed battery state, Wristgate asks again. The older GFDI message BATTERY_STATUS (5023) has not been seen from the Venu 3S.
- **Workout:** with the workout rule on, Wristgate decides each notification twice, as if a workout were running and as if not. Only if the outcomes differ, it asks the watch (Smart 8 → DeviceStatus GetCurrentActivityStatusRequest) and waits for the answer, about 0.2 seconds on the Venu 3S. The answer is OFF, STOPPED, PAUSED or ON; everything but OFF counts as a workout. Answers are reused for 15 seconds; without an answer within 2 seconds the notification is treated as outside a workout. The watch does not report on its own when an activity starts.
- **Own quick replies (not possible):** the watch's reply texts (SmsNotificationService, Smart 16, SmsCannedList for messages and declined calls) stay with Garmin Connect. Tried on the Venu 3S: an SmsCannedListChangedNotification from Wristgate, additionally announcing CUSTOM_CANNED_TEXT_LIST_SUPPORT (capability 68) and SMS_NOTIFICATIONS (51), and an sms_notification_request in the feature capabilities exchange. The watch acknowledges everything and even reports that it accepts both lists, but it never asks Wristgate for them, neither on connecting nor when Reply is opened. The texts can be changed in Garmin Connect.
- **Android’s assistant:** Wristgate uses the results of Android’s notification assistant (Android System Intelligence, Gemini Nano on Pixels) from the ranking: the system channel `android.app.promotions/recs/news/social` as classification, `Ranking.getSummarization()` (API 36.1) as summary and `Ranking.getSmartReplies()` as extra buttons. Gemini Nano itself is only available to foreground apps through ML Kit, so it cannot be used directly. Without these results everything works as before.

## Verified on a device

Pixel with Android 17 and a Venu 3S:

- Taking over the subscription, reconnecting after an app update, long texts, group chats with senders, dismissing in sync.
- Calls ring on the watch; declining on the watch declines on the phone.
- Only while locked, per-app exception, channels, app name in the title, duplicates.
- Pause per chat with a summary at the end, chat filter, counters like “(3 messages)” removed from titles.
- Replies with the watch’s canned texts and the app’s own buttons (self test).
- Icons as with Garmin Connect, pictures and profile pictures.
- History survives restarts, backup and restore (also of backups from the old app name).
- Android’s classification arrives and keeps promotions away.
- The guided setup on a fresh install, the test on the watch, mute and unmute.
- The watch’s battery level in the overview, on the watch page and in the status notification.
- Workout rule: with an activity running, a notification from an app that is not let through stays away; without one it goes through.

Not verified yet: answering a call on the watch, replies to real messenger chats (WhatsApp, Signal, Messages), quiet times over a real night, Android’s summaries and reply suggestions on the watch, behaviour after losing the connection for a long time or after a phone restart, light mode on a device.

## Risks

- **Watch firmware updates** may change how Multi-Link or GNCS behave.
- **Garmin Connect updates** may change the handover of the subscription, e.g. if Garmin Connect keeps it despite missing access.
- **Licence:** the protocol implementation is based on Gadgetbridge (AGPL-3.0-or-later), so Wristgate is AGPL-3.0-or-later as well.

## Building and testing

```bash
./gradlew testDebugUnitTest assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/app-debug.apk`. Diagnostic lines are logged with the tag `Wristgate` (`adb logcat -s Wristgate:D`).

## Releasing

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` and add `fastlane/metadata/android/<lang>/changelogs/<versionCode>.txt`.
2. Commit, then push a tag `v<versionName>`. GitHub Actions builds the APK, signs it with the release key from the repository secrets, checks the certificate and publishes it as a release.
3. F-Droid picks up new tags by itself (`UpdateCheckMode: Tags`). The recipe submitted to fdroiddata is kept in [docs/fdroid/](fdroid/io.github.asdoos.wristgate.yml); F-Droid builds from source and signs with its own key, so F-Droid and GitHub builds cannot update each other.
