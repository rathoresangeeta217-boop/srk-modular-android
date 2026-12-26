# SRK Modular — Android App

Native Kotlin Android wrapper for **https://srkwork.vercel.app** (SRK Modular Furniture Co.) designed for ultra-smooth mobile UX with zero changes required on the website.

## Highlights
- **Hardware-accelerated WebView** tuned for React, Framer Motion, and Three.js views
- **Native Android 12+ Splash Screen** & adaptive home screen icon using the official SRK Modular logo
- **Smart Pull-to-Refresh** (automatically disabled inside scrolled modals/tables so scrolling never misfires)
- **QR / Barcode Camera Support** (`getUserMedia` + runtime `CAMERA` permission handling)
- **PDF / Excel / CSV Export Bridge** (`blob:` and direct URL downloads saved directly to Android Downloads)
- **Native File & Camera Upload Picker** (`<input type="file">`)
- **WhatsApp, Phone, Email & Chrome Custom Tabs** for external links
- **Persistent Sessions** (cookies & DOM storage preserved across app restarts)
- **Offline Screen** with one-tap retry & double-back exit guard

## Install Link & Automated Cloud Builds
Pushing to `main` automatically triggers `.github/workflows/build-apk.yml`, which:
1. Compiles and signs `SRK-Modular-App.apk` using JDK 17 + Gradle 8.11.1 in GitHub Actions.
2. Publishes it to the `latest` GitHub Release for permanent one-tap downloading.
3. Deploys the mobile install landing page (`docs/index.html`) to GitHub Pages.

## Local Build (Optional)
If you have Android Studio / JDK 17 installed locally:
```bash
gradle assembleRelease
```
The compiled APK is output to `app/build/outputs/apk/release/app-release.apk`.
