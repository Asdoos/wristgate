<div align="center">

<img src="fastlane/metadata/android/en-US/images/icon.png" alt="Wristgate icon" width="112">

# Wristgate

**Only what matters on your wrist.**

Choose which phone notifications reach your Garmin watch, per app and even per chat,<br>
and send them there directly over Bluetooth, right next to Garmin Connect.

[![Build](https://github.com/Asdoos/wristgate/actions/workflows/build.yml/badge.svg)](https://github.com/Asdoos/wristgate/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/Asdoos/wristgate?sort=semver)](https://github.com/Asdoos/wristgate/releases/latest)
[![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)](#requirements)
[![License: AGPL-3.0-or-later](https://img.shields.io/badge/license-AGPL--3.0--or--later-blue)](LICENSE)
[![No internet permission](https://img.shields.io/badge/internet-none-brightgreen)](#privacy)

[**Download APK**](https://github.com/Asdoos/wristgate/releases/latest) · [Features](#features) · [How it works](#how-it-works) · [Build from source](#build-from-source) · [Deutsch](#deutsch)

</div>

> [!WARNING]
> **Experimental.** Wristgate speaks the watch’s own, undocumented protocol. It is tested with a **Venu 3S** and a Pixel phone on Android 17 only. Other Garmin watches will probably work, but nobody has tried yet. A firmware update of the watch or of Garmin Connect may break it at any time.

## Contents

- [Why Wristgate?](#why-wristgate)
- [Features](#features)
- [Privacy](#privacy)
- [Requirements](#requirements)
- [Installation](#installation)
- [Getting started](#getting-started)
- [How it works](#how-it-works)
- [Compatibility](#compatibility)
- [FAQ](#faq)
- [Build from source](#build-from-source)
- [Contributing](#contributing)
- [Credits](#credits) · [License](#license) · [Disclaimer](#disclaimer)

## Why Wristgate?

Garmin Connect only lets you switch notifications on or off per app. Wristgate adds the fine control many people miss: single chats, quiet times, no buzzing while you use your phone, and a history that tells you why something did or didn’t reach your watch.

Garmin Connect stays installed and keeps doing everything else: activities, sleep, weather, music and updates.

## Features

**What gets through**
- Switch apps on or off. New apps start switched off, and Wristgate asks about them.
- Send only selected chats, or all except some.
- Switch off single notification types, such as status updates or promotions.

**When**
- Only while the phone is locked, with exceptions per app.
- Quiet times with weekdays, also across midnight. Single apps can be let through.
- During a workout on the watch only selected apps, calls optional.
- “Mute watch for 1 hour”.
- At most one buzz every few minutes per chat, with a summary afterwards (“+3 more messages”).

**On the watch**
- Calls: answer and decline.
- Replies with the watch’s canned texts, and the app’s own buttons.
- Photos from chats and profile pictures.
- The same icons as with Garmin Connect.
- Dismissing in sync: what disappears on the phone disappears on the watch.

**Smart help from Android**
- Keeps promotions and recommendations away.
- Shows Android’s chat summaries and reply suggestions when the phone provides them (e.g. a Pixel with Gemini Nano). Nothing leaves the phone for this.

**History and comfort**
- Every decision of the last 30 days in plain words, with a one-tap fix such as “Always send WhatsApp”.
- Guided setup that takes about two minutes.
- English and German, light and dark mode.
- Backup and restore of all settings.
- The watch’s battery level in the overview and in the status notification.

## Privacy

Wristgate has **no internet permission**. Your notifications go from the phone to your watch and nowhere else. There are no ads, no tracking and no accounts.

## Requirements

- Android 14 or newer
- A Garmin watch that is already paired with the phone through Garmin Connect
- Garmin Connect stays installed

## Installation

### From GitHub

Download `wristgate-<version>.apk` from the [latest release](https://github.com/Asdoos/wristgate/releases/latest) and open it on your phone. Android asks you once to allow installing apps from your browser or file manager.

The release APKs are signed with this certificate (SHA-256). You can check that an APK is genuine, e.g. with `apksigner verify --print-certs`:

```
60:3B:FB:F5:AB:76:85:86:63:06:80:8E:3E:05:B8:13:FD:C1:27:CE:EB:FD:F6:9E:EA:38:4B:4F:B7:FA:27:4C
```

#### If Play Protect blocks the installation

Google Play Protect may refuse to install Wristgate when you open the APK on the phone. In some countries it blocks apps from a browser or file manager that [can access sensitive data](https://developers.google.com/android/play-protect/warning-dev-guidance). Wristgate has to read your notifications, but it has no internet permission and sends them only to your watch.

Installing from a computer with [adb](https://developer.android.com/tools/adb) worked when this happened on a Pixel 11 Pro:

1. Make sure the APK comes from the release page above, and check its certificate.
2. Turn on USB debugging in the phone’s developer options and connect the phone.
3. Run `adb install -r wristgate-<version>.apk`. An update keeps your settings.
4. Turn USB debugging off again.

You don’t need to turn off Play Protect. If Android then doesn’t let you turn on notification access (“Restricted setting”), open Wristgate’s app info, tap the three dots and choose “Allow restricted settings”.

### F-Droid and IzzyOnDroid

Planned. F-Droid builds from source and signs with its own key, so an F-Droid build and a GitHub build cannot update each other. Switching between them means uninstalling first.

### Google Play

Not planned. Wristgate needs to see the installed apps (`QUERY_ALL_PACKAGES`) to show their names and icons. F-Droid allows this, the Play Store only in exceptions.

## Getting started

On first start the app guides you through four steps and finishes with a test:

1. **Allow reading notifications**, so Wristgate knows what could go to your watch.
2. **Choose your watch** from the Garmin watches paired with your phone, and let Android register it as a companion device. This keeps the connection stable in the background.
3. **Let Garmin Connect hand over notifications** by turning off its notification access in Android’s settings.
4. **Pick the apps** that should reach your watch. The most important ones are already selected.

Wristgate then sends a test notification. Look at your watch.

## How it works

```mermaid
flowchart LR
    N["Android notification"] --> W["Wristgate rules"]
    W -->|send| G["Garmin watch"]
    W -->|"every decision"| H["History"]
    G -->|"buttons, replies"| W
    C["Garmin Connect"] <-->|"activities, sleep, weather, music, updates"| G
```

The watch accepts a second Bluetooth client next to Garmin Connect (Garmin’s “Multi-Link”). Wristgate registers as such a client and speaks GFDI and GNCS, the watch’s notification protocol.

The watch takes notifications from one app only, so Garmin Connect has to give up its notification access in Android’s settings. The watch then subscribes to Wristgate, while Garmin Connect keeps its connection for everything else.

Architecture, protocol details and what has been verified on a device are in the [development notes](docs/development-notes.md).

## Compatibility

| Watch | Phone | Status |
|---|---|---|
| Venu 3S | Pixel, Android 17 | ✅ Tested |
| Forerunner 245 Music | Pixel 8a, Android 17 (GrapheneOS) | ⚠️ Notifications work. After setup, Reconnect or an app update, turn Bluetooth off and on ([#5](https://github.com/Asdoos/wristgate/issues/5)) |
| Other Garmin watches | Android 14 or newer | ❓ Untested, [please report](https://github.com/Asdoos/wristgate/issues) |

## FAQ

<details>
<summary><b>What does Garmin Connect still do?</b></summary>

Everything except notifications: steps, sleep, training, weather, music and updates. Keep it installed.
</details>

<details>
<summary><b>Nothing reaches the watch.</b></summary>

The help screen in the app checks that Wristgate may read notifications, that the watch is connected and that it accepts notifications from Wristgate, with a fix for each. If all is green, check that the app is switched on under Apps and whether the phone was locked. The history tells you for every notification why it didn’t reach the watch.

Some watches, such as the Forerunner 245 Music, only switch to Wristgate on a new connection. If Garmin Connect’s notification access is already off, turn Bluetooth off and on. If Wristgate may post notifications, it warns you on the phone when the watch is connected but takes none.
</details>

<details>
<summary><b>I get notifications twice.</b></summary>

Then Garmin Connect can still read notifications. Turn that off for Garmin Connect in Android’s settings.
</details>

<details>
<summary><b>Why doesn’t the watch buzz while I’m using my phone?</b></summary>

On purpose: what you already see on your phone doesn’t need to go to your watch as well. You can change this in the settings, also per app.
</details>

<details>
<summary><b>Why does Wristgate want to see all installed apps?</b></summary>

To show the names and icons of the apps that post notifications. Wristgate has no internet permission, so this list never leaves your phone.
</details>

## Build from source

You need JDK 17 or newer and the Android SDK with platform 37.2 and build tools 37.

```bash
./gradlew testDebugUnitTest assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

A signed release build reads its key from the environment variables `WRISTGATE_KEYSTORE`, `WRISTGATE_KEY_ALIAS`, `WRISTGATE_STORE_PASSWORD` and `WRISTGATE_KEY_PASSWORD`. Without them, `./gradlew assembleRelease` builds an unsigned APK. Builds signed with different keys cannot update each other, so switching between your own build and the release means uninstalling first.

GitHub Actions runs the tests and lint and builds the APK for every push and pull request ([workflow](.github/workflows/build.yml)). Pushing a tag `vX.Y.Z` that matches `versionName` publishes the signed APK as a release.

## Contributing

Bug reports, test reports and pull requests are welcome.

- **Bug reports:** please share the connection log with **Settings → Advanced → Share log** and add your watch’s firmware version. The log starts with your phone, watch and app versions, and you see the whole text before you share it. It can contain names, such as your watch’s. For more detail, use `adb logcat -s Wristgate:D`. That log also names your apps, but contains no titles, chats or replies.
- **Testing on other watches** is the most useful help right now. Not verified yet are, among others, answering a call on the watch and replies to real messenger chats.
- **Translations:** texts live in `app/src/main/res/values/strings.xml` (English) and `values-de/` (German). For a new language, also add its code to `localeFilters` in `app/build.gradle.kts`, and store texts go to `fastlane/metadata/android/`.
- **Pull requests:** run `./gradlew testDebugUnitTest lintDebug` before you open one. The unit tests cover the protocol encoding, the rules, the formatting for the watch and the history texts.

Built with Kotlin and Jetpack Compose on AndroidX, no other runtime libraries. Debug builds can show the setup without saving anything:

```bash
adb shell am start -n io.github.asdoos.wristgate/.ui.MainActivity --ez preview_setup true
```

## Credits

The Garmin protocol implementation is based on [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge), the free companion app for many smartwatches. Thanks to its contributors, especially for the Garmin support.

## License

Wristgate is free software under the [GNU Affero General Public License v3.0 or later](LICENSE), like Gadgetbridge, which parts of it are based on.

## Disclaimer

Wristgate is an independent project. It is not affiliated with, endorsed by or supported by Garmin. Garmin, Garmin Connect and Venu are trademarks of Garmin Ltd. or its subsidiaries. Use at your own risk.

---

## Deutsch

**Nur das Wichtige am Handgelenk.** Wristgate entscheidet, welche Benachrichtigungen vom Handy auf deine Garmin-Uhr kommen, und schickt sie direkt per Bluetooth. Garmin Connect bleibt installiert und kümmert sich weiter um alles andere.

Du stellst pro App und sogar pro Chat ein, was durchkommt, legst Ruhezeiten fest und siehst im Verlauf, warum etwas nicht auf der Uhr ankam. Die App ist auf Deutsch und Englisch, hat keinen Internetzugang und ist bisher nur mit einer Venu 3S getestet.

Die APK gibt es unter [Releases](https://github.com/Asdoos/wristgate/releases/latest). Du brauchst Android 14 oder neuer und eine Garmin-Uhr, die schon über Garmin Connect gekoppelt ist. Blockiert Google Play Protect die Installation, hilft [die Installation per adb](#if-play-protect-blocks-the-installation).
