<img src="assets/logo.svg" alt="" width="96" height="96">

# CatConvert

An offline photo converter for your phone. Nothing leaves your device.

This branch is the CatConvert app for Android and iOS, built with Kotlin and
[Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/). It
converts, resizes, crops and rotates photos, one or many at a time. Photos can
be picked in the app or shared to it from another one, and the results saved or
shared. Keeping the original metadata leaves out the location unless you ask for
it. The desktop app, which also converts video and audio, lives on
[`main`](https://github.com/Jotrorox/catconvert/tree/main).

It writes the same formats on every device. Where the system has no encoder for
one, or only on some devices, the app brings its own:

| Writes  | Android | iOS       | Lossless too        |
| ------- | ------- | --------- | ------------------- |
| JPG     | system  | system    | no                  |
| PNG     | system  | system    | always              |
| WEBP    | system  | libwebp   | Android 11+, iOS    |
| AVIF    | libaom  | libaom    | yes                 |
| HEIC    | Kvazaar | system    | no                  |
| JPEG XL | libjxl  | libjxl    | yes                 |

All of them can be opened as well, also on versions of Android and iOS that can't
read them on their own. The libraries come with the app under their own licenses,
listed in its settings.

HEIC uses H.265 (HEVC), which is covered by patents. CatConvert ships the
open-source Kvazaar encoder but no patent license; whether you need one depends
on where and how you distribute the app.

## Setup

- [mise](https://mise.jdx.dev): `mise install` gets the pinned JDK, CMake and Ninja.
- The Android SDK. Android Studio points Gradle at it; without it, set
  `ANDROID_HOME` or write `sdk.dir=/path/to/sdk` to `local.properties`. Gradle
  installs the NDK and CMake for the codecs itself once the SDK's licenses are
  accepted. Install `nasm` too, or AVIF is slow on Intel emulators.
- Xcode, for iOS. To run on a real device, set `DEVELOPMENT_TEAM` in
  `iosApp/Configuration/Config.xcconfig`. The app and its share extension
  exchange photos through an App Group, which Xcode registers for the team.
  Identifiers belong to one team, so change `APP_BUNDLE_IDENTIFIER` in the same
  file when you use another one.

## Run

| Task                     | What it does                                     |
| ------------------------ | ------------------------------------------------ |
| `mise run android`       | Install the debug app on the connected device    |
| `mise run build-android` | Build the debug APK                              |
| `mise run build-ios`     | Build the iOS app for the simulator              |
| `mise run test-android`  | Run the shared and Android tests on the device   |
| `mise run test-ios`      | Run the shared and iOS tests in the simulator    |

The first build also downloads and compiles the codecs, which takes a few minutes
per processor type. The tasks for a connected device only build the 64-bit ARM
version; `-Pcatconvert.abis=` in `mise.toml` picks another one.

To run on iOS, open `iosApp/iosApp.xcodeproj` in Xcode and press Run. Xcode
builds the Kotlin framework itself.

## Layout

```
shared/      # Compose UI and logic for both apps; androidMain and iosMain
             # hold the image codecs, photo pickers and saving
codecs/      # The built-in image codecs: pinned libraries (CMakeLists.txt) behind
             # one C interface, for Android and iOS
androidApp/  # Android entry point, manifest and icon
iosApp/      # Xcode project, SwiftUI entry point and share extension
gradle/      # versions (libs.versions.toml) and the Gradle wrapper
```
