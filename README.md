# Concilio Campus for Android

Use the existing Campus website and school credentials on a phone. The school and provider portals check access on the server. This repository contains the Android client and launcher assets. The website and API are deployed separately.

## Install version 1.0.0

[Download Android APK](https://github.com/Sparsh-bit/Campus-ERP-App/raw/refs/heads/main/downloads/Concilio-Campus.apk) · [Verify SHA-256](downloads/SHA256SUMS) · [Open the web app](https://campus.concilio.solutions/campus/)

Android 8 or later with an up-to-date WebView is required. If an earlier local test build is installed, sign out and remove it first. Its testing certificate differs from the distribution certificate. Removing it clears local app data. On iPhone use Safari and choose Share, then Add to Home Screen.

## Build

Use JDK 17, Android SDK platform 35 and build-tools 35.0.0. Set JAVA_HOME and ANDROID_HOME and run the following commands from the repository root.

```sh
node --test mobile/verify.mjs
bash mobile/android/build.sh
```

The output is `mobile/android/build/Concilio-Campus.apk`. The default build uses a local test key. Keep private signing keys outside this repository. For distribution set CAMPUS_KEYSTORE and CAMPUS_STORE_PASS in a secure environment.

The Android client needs no Cloudflare or database credentials. It opens https://campus.concilio.solutions. Records require an internet connection.
