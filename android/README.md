# Super Converter Android shell

This is the first native Android foundation, kept on the `nextgen-platform` development branch. It wraps the existing hosted PWA in a WebView and exposes one restricted bridge method for the native ML Kit document scanner.

## Current native capability
- Multi-page document scanning through Google ML Kit Document Scanner.
- Automatic capture, edge detection, crop, rotation and scanner filters supplied by Google Play services.
- PDF/JPEG result generation on-device.
- Scanned PDF copied to `Download/Super Converter`.
- Existing browser camera input remains the fallback outside Android.

## Build prerequisites
- Android Studio with JDK 17 and an Android 6.0 (API 23) or newer device. API 23 is required by the selected ML Kit Document Scanner dependency.
- Android 10+ saves to public Downloads; Android 6–9 uses app-specific storage.
- Android SDK Platform 35.
- Gradle 8.9+ (generate a wrapper from Android Studio using `gradle wrapper --gradle-version 8.9`).

Open the `android` directory in Android Studio and sync Gradle.

## Not implemented yet
This starter does not yet include a custom CameraX viewfinder, offline fallback scanner, native PDF content editor, final app icons, signed release configuration, or device QA. The native shell has not yet been device-tested.
