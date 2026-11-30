# Store submissions

Texts to paste when submitting Wristgate. Both need a GitLab account.

## IzzyOnDroid

Open an issue at https://gitlab.com/IzzyOnDroid/repo/-/issues with the template “Inclusion request”.

**Title:** Wristgate – filtered notifications on Garmin watches

**Body:**

- **App:** Wristgate (`io.github.asdoos.wristgate`)
- **Source code:** https://github.com/Asdoos/wristgate
- **License:** AGPL-3.0-or-later
- **APK:** attached to every GitHub release (https://github.com/Asdoos/wristgate/releases), signed; certificate SHA-256 `603bfbf5ab7685866306808e3e05b813fdc127ceebfdf69eea384b4fb7fa274c`
- **Metadata:** fastlane structure in `fastlane/metadata/android/` (en-US, de-DE)
- **Description:** Decides which phone notifications reach a Garmin watch (per app, chat and notification type, quiet times, only while locked) and sends them directly over Bluetooth next to Garmin Connect. The protocol code is based on Gadgetbridge.
- **Network:** none – the app has no internet permission.
- **Trackers / proprietary libraries:** none (Kotlin, Jetpack Compose and AndroidX only).
- **Note:** experimental; tested with a Venu 3S. It needs notification access and uses `QUERY_ALL_PACKAGES` to show the names and icons of apps that post notifications.

## F-Droid

1. Fork https://gitlab.com/fdroid/fdroiddata.
2. Add [io.github.asdoos.wristgate.yml](io.github.asdoos.wristgate.yml) as `metadata/io.github.asdoos.wristgate.yml` on a new branch.
3. Open a merge request with the template “App inclusion” and this text:

> Wristgate decides which phone notifications reach a Garmin watch and sends them directly over Bluetooth next to Garmin Connect. It is a Kotlin/Compose app under AGPL-3.0-or-later; the Garmin protocol code is based on Gadgetbridge. No internet permission, no trackers, no proprietary dependencies. The recipe builds the v0.7.0 tag with Gradle 9.9.3 / AGP 9.5.3 and was tested locally with `fdroid build`.
>
> The app uses `QUERY_ALL_PACKAGES` to list the apps that post notifications with their names and icons, and needs notification access to filter and forward them.
