<img src="assets/logo.svg" alt="" width="96" height="96">

# CatConvert

An offline photo converter for your phone. Nothing leaves your device.

This branch is the CatConvert app for Android and iOS, built with Kotlin and
[Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/). It is a
demo that converts one image at a time. The desktop app, which also converts
video and audio, lives on
[`main`](https://github.com/Jotrorox/catconvert/tree/main).

The formats come from the system's own encoders:

| Writes | Android | iOS |
| ------ | ------- | --- |
| JPG    | yes     | yes |
| PNG    | yes     | yes |
| WEBP   | yes     | no  |
| AVIF   | no      | yes |
| HEIC   | no      | yes |

## Setup

- [mise](https://mise.jdx.dev): `mise install` gets the pinned JDK.
- The Android SDK. Android Studio points Gradle at it; without it, set
  `ANDROID_HOME` or write `sdk.dir=/path/to/sdk` to `local.properties`.
- Xcode, for iOS. To run on a real device, set `DEVELOPMENT_TEAM` in
  `iosApp/Configuration/Config.xcconfig`.

## Run

| Task                     | What it does                                     |
| ------------------------ | ------------------------------------------------ |
| `mise run android`       | Install the debug app on the connected device    |
| `mise run build-android` | Build the debug APK                              |
| `mise run build-ios`     | Build the iOS app for the simulator              |
| `mise run test-ios`      | Run the shared and iOS tests in the simulator    |

To run on iOS, open `iosApp/iosApp.xcodeproj` in Xcode and press Run. Xcode
builds the Kotlin framework itself.

## Layout

```
shared/      # Compose UI and logic for both apps; androidMain and iosMain
             # hold the image codecs, photo pickers and saving
androidApp/  # Android entry point, manifest and icon
iosApp/      # Xcode project and SwiftUI entry point
gradle/      # versions (libs.versions.toml) and the Gradle wrapper
```
