<img src="assets/logo.svg" alt="" width="96" height="96">

# CatConvert

An offline photo and video converter for your phone. Nothing leaves your device.

This branch is the CatConvert app for Android and iOS, built with Kotlin and
[Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/). It
converts, resizes, crops (freely or to 1:1, 9:16 or 16:9), rotates and mirrors
photos, one or many at a time. Photos can be picked in the app or shared to it
from another one, and the results saved or shared. Keeping the original metadata
leaves out the location unless you ask for it. Videos can be converted too, see
below. The desktop app, which also converts audio and more kinds of video, lives on
[`main`](https://github.com/Jotrorox/catconvert/tree/main).

On first launch, choose **Beginner** or **Professional**. Change the level in
Settings at any time between exports. Open photos and edits stay in place.

- **Beginner**. Slide to a limit between 50 kB and 25 MB per photo. The slider
  catches at 250 kB, 1 MB, 2 MB and [WhatsApp’s 16 MB image limit for iOS sharing](https://faq.whatsapp.com/425247423114725/?cms_platform=iphone&locale=en_US).
  You can also tap any of those labels. Then tap **Make smaller** to save a copy or **Share** to open the share sheet. CatConvert tries
  lower quality first, then reduces the dimensions if needed. **File type** beside
  **Crop and rotate** changes the format for the current selection. **Automatic**
  writes JPG for JPEG photos and WebP for other images, including animations.
  Beginner mode leaves out original metadata. Videos use three size presets and can be muted.
- **Professional**. Adjust the conversion settings yourself. **Fit to file size**
  searches for settings for one image, starting at your chosen quality and
  dimensions. You can set a minimum quality and decide whether to allow resizing.
  Check the file size change, bits per pixel and the preview histogram before
  exporting. Video size estimates are marked with ≈.

Tap the preview to compare original and result in full screen, at up to 400 %.
Batches are named by a pattern such as `{name}-{number}`, put together by tapping
its parts. The history keeps copies of results and originals inside the app, up to
500 MB, so they can be opened, shared and converted again; removing an entry
deletes its copies. Files of more than 100 MB are not kept, so that one video
doesn't push out everything else.

It writes the same formats on every device, except for HEIC on some Android
devices. Where the system has no encoder for one of the others, or only on some
devices, the app brings its own:

| Writes  | Android | iOS       | Lossless too        |
| ------- | ------- | --------- | ------------------- |
| JPG     | system  | system    | no                  |
| PNG     | system  | system    | always              |
| GIF     | own     | own       | no                  |
| WEBP    | system  | libwebp   | Android 11+, iOS    |
| AVIF    | libaom  | libaom    | yes                 |
| HEIC    | system* | system    | no                  |
| JPEG XL | libjxl  | libjxl    | yes                 |

\* Needs Android 9 and a device with an HEVC encoder. HEIC written on Android has no
transparency; it turns white, as in JPG.

All of them can be opened as well, also on versions of Android and iOS that can't
read them on their own. Only HEIC needs a system that can, which Android 8 can't.
The libraries come with the app under their own licenses, listed in its settings.

Animated GIF, WEBP and JPEG XL files stay animated when converted to one of these
three, on Android with libwebp for WEBP. The other formats keep the first picture,
which the app points out. GIF has at most 256 colors per picture, picked by the
app's own encoder; more compression uses fewer. It holds no metadata, and shows
pictures for at least 20 ms, so faster animations lose some of theirs.

WEBP, AVIF and JPEG XL have an effort setting under Advanced, in four steps. The
levels each encoder uses for them are in `codecs/src/main/cpp`. Android's own WEBP
encoder only has one for lossless images.

HEIC uses H.265 (HEVC), which is covered by patents. CatConvert therefore ships no
HEVC encoder or decoder and leaves both to the system. Keep it that way when
updating libheif: `codecs/CMakeLists.txt` turns its HEVC libraries off.

## Videos

A video becomes one of these, trimmed, resized, cropped, rotated or mirrored:

- an MP4 file with H.264 or H.265, with or without its sound
- a GIF, WEBP or JPEG XL animation
- a photo of a single picture, in any of the formats above

The system does the work, with Media3 Transformer on Android and AVFoundation on
iOS, so it also decides what can be opened: iOS reads neither MKV nor WebM. H.265 is
only offered on Android devices with an encoder for it. HDR videos get normal colors.
Videos are converted one at a time, and read from their file, never as a whole into
memory. The preview converts only about a second and estimates the size from that.

The play button on the preview plays the chosen part of the original as it is
trimmed, cropped, rotated and muted. A converted video in the history plays when it
is opened, and can still be compared with the original.

Conversions of videos and batches go on after leaving the app. Android shows their
progress in a notification. iOS 26 and newer can show it as well; older versions
give the app about half a minute. When iOS interrupts a video, the app starts that
one over once it is open again.

## Setup

- [mise](https://mise.jdx.dev): `mise install` gets the pinned JDK, CMake and Ninja.
- The Android SDK. Android Studio points Gradle at it; without it, set
  `ANDROID_HOME` or write `sdk.dir=/path/to/sdk` to `local.properties`. Gradle
  installs the NDK and CMake for the codecs itself once the SDK's licenses are
  accepted. Install `nasm` too, or AVIF is slow on Intel emulators.
- Xcode, for iOS. To run on a real device, set `DEVELOPMENT_TEAM` in
  `iosApp/Configuration/Config.xcconfig`. The app and its share extension
  exchange photos through an App Group named `group.` followed by the app's
  bundle identifier. If you use another team, change `APP_BUNDLE_IDENTIFIER`
  in the same file. In Xcode's Signing & Capabilities tab, register the group
  for `iosApp` and add it to `ShareExtension` if the profiles don't include it.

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

## Website

Open [website/index.html](website/index.html) in a browser to preview the
mobile site. The HTML, CSS, JavaScript, images and fonts are ready to serve
directly from `website/`.

The [deployment workflow](.github/workflows/website.yml) publishes that folder
to [GitHub Pages](https://jotrorox.github.io/catconvert/) when a push to
`mobile-app` changes the site or the workflow. The Pages source is GitHub
Actions and the `github-pages` environment allows the `mobile-app` branch.

## Layout

```
shared/      # Compose UI and logic for both apps; androidMain and iosMain
             # hold the image codecs, video conversion, pickers and saving
codecs/      # The built-in image codecs: pinned libraries (CMakeLists.txt) behind
             # one C interface, for Android and iOS
androidApp/  # Android entry point, manifest and icon
iosApp/      # Xcode project, SwiftUI entry point and share extension
gradle/      # versions (libs.versions.toml) and the Gradle wrapper
```
