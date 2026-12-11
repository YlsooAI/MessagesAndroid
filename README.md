# Hello World

A single-screen Android app. One message, centred on a calm canvas, in Plus Jakarta
Sans — light in light mode, dark in dark mode.

## Run it

Open the project in Android Studio and press Run, or from a terminal:

```sh
./gradlew installDebug          # build + install on a connected device or emulator
./gradlew assembleDebug         # build only, APK at app/build/outputs/apk/debug/
```

## What is here

```
app/src/main/java/com/yavqo/helloworld/MainActivity.kt   the one screen
app/src/main/res/font/                                  Plus Jakarta Sans 300/400/500 (latin subset)
app/src/main/res/values/                                colours and light theme
app/src/main/res/values-night/                          dark theme
app/src/main/res/mipmap-anydpi-v26/                     adaptive launcher icon
```

- Kotlin + Jetpack Compose, Material 3.
- minSdk 26, targetSdk 37, compileSdk 37.2.
- AGP 9.5.3 with built-in Kotlin, Gradle 9.6.1.
- No permissions, no network, no dependencies beyond AndroidX Compose and Activity.

The screen follows the Yavqo design language: white canvas (`#FFFFFF`), ink text
(`#1C2B33`), soft grey bubble (`#F1F4F7`) with a 24dp radius and an 8dp corner where a
message tail would sit. Dark mode swaps to a midnight canvas (`#050815`) and keeps the
same geometry.

## Releases

Signed APKs are published on the [releases page](https://github.com/YlsooAI/MessagesAndroid/releases).
Release builds are minified and resource-shrunk, so they are around 800 KB.

Signing is configured at build time from `local.properties` (or the same keys as
environment variables), and the keystore itself is never committed:

```
YAVQO_STORE_FILE=~/.yavqo/keystores/messages-release.jks
YAVQO_STORE_PASSWORD=…
YAVQO_KEY_ALIAS=messages
YAVQO_KEY_PASSWORD=…
```

Keep `messages-release.jks` safe and backed up. Every future update must be signed
with the same key, or devices will refuse to install it over the current version.

## In-app updates

The app checks the latest release on GitHub once an hour while it is open. When a newer
`v*` release carries an APK, an **Update to X** pill appears under the message.

Tapping it downloads the APK from that release and hands it to the Android package
installer. After the install, `PackageReplacedReceiver` brings the app back to the
foreground, now running the new version.

Android requires the person to confirm the install in the system installer: a sideloaded
app cannot replace itself silently without device-owner or root privileges. If installing
unknown apps is blocked, the button opens that system setting first and resumes the
download when the app returns.

Two rules keep updates installable: releases must keep the same application ID
(`com.yavqo.helloworld`) and be signed with the same key.


