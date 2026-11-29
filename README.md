# Wristgate

**Only what matters on your wrist.** Wristgate is an Android app that decides which phone notifications reach your Garmin watch, and sends them there directly over Bluetooth. Garmin Connect stays installed and keeps doing everything else: activities, sleep, weather, music and updates.

Garmin Connect only lets you switch notifications on or off per app. Wristgate adds the fine control many people miss: single chats, quiet times, no buzzing while you use your phone, and a history that tells you why something did or didn’t reach your watch.

> **Status: experimental.** Wristgate speaks the watch’s own, undocumented protocol. It is tested with a **Venu 3S** and a Pixel phone on Android 17 only. Other Garmin watches will probably work, but nobody has tried yet. A firmware update of the watch or of Garmin Connect may break it at any time.

## Features

- **Per app and per chat:** switch apps on or off, send only selected chats (or all except some), switch off single notification types such as status updates or promotions.
- **When:** only while the phone is locked (with exceptions per app), quiet times with weekdays, “mute watch for 1 hour”, at most one buzz every few minutes per chat with a summary afterwards.
- **On the watch:** calls (answer and decline), replies with the watch’s canned texts, the app’s own buttons, photos and profile pictures, the same icons as with Garmin Connect, dismissing in sync.
- **Smart help from Android:** keeps promotions away, shows Android’s chat summaries and reply suggestions when the phone provides them (e.g. Pixel with Gemini Nano). Nothing leaves the phone for this.
- **History:** every decision of the last 30 days in plain words, with a one-tap fix such as “Always send WhatsApp”.
- **For everyone:** guided setup in four steps, English and German, light and dark mode, backup and restore of all settings.

## Privacy

Wristgate has **no internet permission**. Your notifications go from the phone to your watch and nowhere else. There are no ads, no tracking and no accounts.

## How it works

The watch accepts a second Bluetooth client next to Garmin Connect (Garmin’s “Multi-Link”). Wristgate registers as such a client and speaks GFDI and GNCS, the watch’s notification protocol. The watch takes notifications from one app only, so Garmin Connect has to give up its notification access in Android’s settings. The setup guides you through this, and the watch then subscribes to Wristgate while Garmin Connect keeps its connection for everything else.

Technical notes are in [docs/development-notes.md](docs/development-notes.md).

## Requirements

- Android 14 or newer
- A Garmin watch that is already paired with the phone through Garmin Connect
- Garmin Connect stays installed

## Install

Download `wristgate-<version>.apk` from the [latest release](https://github.com/Asdoos/wristgate/releases/latest) and open it on your phone. Android asks you to allow installing apps from your browser or file manager once.

On first start the app walks you through the setup: allow notification access, choose your watch, let Garmin Connect hand over notifications, pick apps, send a test.

The release APKs are signed with this certificate (SHA-256), so you can check that an APK is genuine, e.g. with `apksigner verify --print-certs`:

```
60:3B:FB:F5:AB:76:85:86:63:06:80:8E:3E:05:B8:13:FD:C1:27:CE:EB:FD:F6:9E:EA:38:4B:4F:B7:FA:27:4C
```

Wristgate needs to see the installed apps (`QUERY_ALL_PACKAGES`) to show their names and icons. That is fine for F-Droid, but the Play Store only allows it in exceptions, so a Play Store release is not planned.

### Build it yourself

You need JDK 17 or newer and the Android SDK with platform 37.2 and build tools 37.

```bash
./gradlew testDebugUnitTest assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

A signed release build reads its key from the environment variables `WRISTGATE_KEYSTORE`, `WRISTGATE_KEY_ALIAS`, `WRISTGATE_STORE_PASSWORD` and `WRISTGATE_KEY_PASSWORD`; without them `./gradlew assembleRelease` builds an unsigned APK. Builds signed with different keys cannot update each other, so switching between your own build and the release means uninstalling first.

GitHub Actions runs the tests and lint and builds the APK for every push and pull request ([workflow](.github/workflows/build.yml)). Pushing a tag `vX.Y.Z` that matches `versionName` publishes the signed APK as a release.

## Development

- Kotlin, Jetpack Compose, no other runtime libraries.
- Unit tests cover the protocol encoding, the rules, the formatting for the watch and the history texts: `./gradlew testDebugUnitTest`.
- Texts live in `app/src/main/res/values/strings.xml` (English) and `values-de/` (German). New languages are welcome.
- Debug builds can show the setup without saving anything: `adb shell am start -n io.github.asdoos.wristgate/.ui.MainActivity --ez preview_setup true`.

Bug reports are welcome. Please mention your watch model, its firmware version and your Android version.

## Credits

The Garmin protocol implementation is based on [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge), the free companion app for many smartwatches. Thanks to its contributors, especially for the Garmin support.

## License

Wristgate is free software under the [GNU Affero General Public License v3.0 or later](LICENSE), like Gadgetbridge, which parts of it are based on.

## Disclaimer

Wristgate is an independent project. It is not affiliated with, endorsed by or supported by Garmin. Garmin, Garmin Connect and Venu are trademarks of Garmin Ltd. or its subsidiaries. Use at your own risk.

---

## Deutsch

Wristgate entscheidet, welche Benachrichtigungen vom Handy auf deine Garmin-Uhr kommen, und schickt sie direkt per Bluetooth. Garmin Connect bleibt installiert und kümmert sich weiter um alles andere. Du stellst pro App und sogar pro Chat ein, was durchkommt, legst Ruhezeiten fest und siehst im Verlauf, warum etwas nicht auf der Uhr ankam. Die App ist auf Deutsch und Englisch, hat keinen Internetzugang und ist bisher nur mit einer Venu 3S getestet.
