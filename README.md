# Royal Housing BD: Android app

A small native Android app (Kotlin) that shows the Royal Housing BD website, <https://royalhousingbd.com>, in a full-screen `WebView`. It has no business logic of its own: every change to the website appears in the app. The website, admin panel and documentation live in the [`royalhousingbd`](https://github.com/lunova-digital/royalhousingbd) repository.

- Package: `lunovadigital.royalhousingbd` · version `1.2` (code 3)
- minSdk 26, targetSdk/compileSdk 36, Kotlin, Java 17
- Splash screen and adaptive/themed icon, pull-to-refresh, an offline screen with retry, links to WhatsApp and phone open the right app, external links open in the browser.

## Build

You need Android Studio (or JDK 17 and the Android SDK 36).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/
./gradlew bundleRelease        # app/build/outputs/bundle/release/ (unsigned: see Signing)
```

The site address is `HOME_URL` in `app/src/main/java/lunovadigital/royalhousingbd/MainActivity.kt`, and the matching host in `app/src/main/AndroidManifest.xml` (deep links). Change both if the domain changes.

## Signing and publishing

No keystore is stored in this repository, and the release build type has no signing configuration. Create your own upload key, keep it and its passwords somewhere safe (losing it means you cannot update the app), and sign the bundle with Android Studio (*Build → Generate Signed Bundle*) or add a `signingConfig` that reads the key from `local.properties` or environment variables. Never commit it.

Publishing needs a Google Play Console account owned by you. The full, step-by-step procedure (create the key, sign, store listing, rollout) is in [RELEASE.md](RELEASE.md).

## iOS

There is no iOS app yet. The website repository has `mobile/`, a Capacitor starting point; running `npm run add:ios` on a Mac with Xcode creates the project. Apple signing and the App Store need your own Apple Developer account.
