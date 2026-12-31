# Java Auto

Start, stop and cycle the Android Auto Head Unit Server automatically, without digging through developer settings every time, as well as auto launching music and other apps.

Java Auto uses an Accessibility Service to automate the Android Auto Head Unit Server controls, so the server can be started, toggled or cycled with one tap — or fully hands-free.

## Features

- **Start on app launch** — bring the head unit server up as soon as Java Auto opens
- **Quick Settings tile** — one-tap control from your notification shade
- **Notification controls** — start, toggle and cycle without opening the app
- **Broadcast intents** — trigger from Tasker, MacroDroid or ADB:
  - `ACTION_CYCLE` — restart the server
  - `ACTION_ENSURE_ON` — make sure the server is running
  - `ACTION_TOGGLE` — flip it on or off
- **Keep screen awake** while the server runs
- **Auto-close settings** after automation finishes
- **Adjustable cycle delay**
- **Auto launch apps** — automatically launch music and other apps

## Download

Grab the latest APK from the [Releases](../../releases) page and install it on your phone. You may need to allow installs from your browser or file manager the first time.

## Setup

Follow these steps once on your Android device:

1. **Unlock Android Auto developer mode** — open Android Auto settings, tap Version repeatedly until developer mode is enabled, then enable the head unit server option in developer settings.
2. **Install the APK** from Releases (or build it yourself, see below).
3. **Allow restricted settings** (Android 13–15) — in App info for Java Auto, allow restricted settings so the Accessibility Service can be enabled.
4. **Set battery to Unrestricted** — in App info → Battery, choose Unrestricted (on Samsung, also add Java Auto to **Never sleeping apps**) so Android does not kill and disable the Accessibility Service. Java Auto also has **Unrestricted Battery** and **App Info** shortcuts on its Accessibility status card.
5. **Enable the Accessibility Service** — Settings → Accessibility → Installed apps → Java Auto → On. After installing an updated APK, toggle the service **Off** and back **On** once so it binds cleanly, and avoid force-stopping the app.
6. **Verify** — open Java Auto and check it shows **Enabled & Connected**, then check Start, Toggle and Cycle all work.

### Granting Accessibility via ADB (optional)

If you prefer, you can grant the Accessibility Service directly over ADB instead of tapping through settings.

## Building from source

Java Auto is a Kotlin + Jetpack Compose Android Studio project.

- Open the project in Android Studio and build as normal, or
- Use the included GitHub Actions workflow (`.github/workflows/build-apk.yml`) to build an APK in CI.

## Notes

- Java Auto is not affiliated with Google or Android Auto.
- The Accessibility Service is used only to automate the Head Unit Server controls in Android Auto's developer settings.
