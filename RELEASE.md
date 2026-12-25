# Releasing the Android app

How to build a **signed** release and publish it on Google Play, using **your own** signing key and **your own** Play Console account. Nothing here needs the original developer.

## 1. What you need
- Android Studio (recent), or JDK 17+ and the Android SDK 36.
- A Google Play Console account (one-time fee) owned by your company.
- Your website live on its own domain over HTTPS.

## 2. Point the app at your domain (only if it is not `royalhousingbd.com`)
Change the domain in **both** places, then rebuild:
1. `app/src/main/java/lunovadigital/royalhousingbd/MainActivity.kt`: `HOME_URL` and `HOST`.
2. `app/src/main/AndroidManifest.xml`: `android:host` of the `https` link filter.

If you also want a different package name or app name, change `applicationId` in `app/build.gradle.kts` and the label in `app/src/main/res/values/strings.xml`. **A package name cannot be changed after the first Play upload.**

## 3. Create your upload key (once, and keep it safe)
```sh
keytool -genkeypair -v -keystore royal-housing-upload.jks -alias upload \
  -keyalg RSA -keysize 4096 -validity 9125
```
Answer the questions with your organisation's details and choose strong passwords.

- Store the `.jks` file and both passwords **offline in two separate places** (a password manager and an encrypted backup). If the key is lost you can still publish, but only through Google's key-reset process, which takes days.
- **Never commit it** and never send it by email or chat. `.gitignore` already blocks `*.jks`, `*.keystore` and `keystore.properties`.
- Google Play App Signing (recommended, on by default for new apps) keeps the *real* signing key at Google; this file is only your *upload* key.

## 4. Tell the build about the key
Create `keystore.properties` in the project root (the folder with `settings.gradle.kts`):
```
storeFile=/absolute/path/to/royal-housing-upload.jks
storePassword=<store password>
keyAlias=upload
keyPassword=<key password>
```
The file is ignored by git. Without it the release build is simply unsigned.

## 5. Raise the version, then build
Edit `versionCode` (must grow by at least 1 for every upload) and `versionName` in `app/build.gradle.kts`, then:
```sh
./gradlew bundleRelease     # app/build/outputs/bundle/release/app-release.aab  -> upload this to Google Play
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk     -> install directly on a phone
```
Check the signature of the APK: `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`.

## 6. Publish on Google Play
1. Play Console → **Create app** (name, default language, App, Free).
2. **Set up your app**: privacy policy URL (use `https://<your-domain>/privacy`), app access (no login needed to browse), ads (none), content rating questionnaire, target audience (adults), data safety (the app itself collects nothing; the website's forms collect names and phone numbers that visitors type in; describe that honestly).
3. **Store listing**: short description (80 characters), full description, a 512x512 icon, a 1024x500 feature graphic, at least 2 phone screenshots. Draft text:
   - *Short:* "Browse Royal Housing BD plots, flats and projects, and book a free consultation."
   - *Full:* what the company sells, the project list, the interactive plot map, the free consultation and the WhatsApp contact. Do not promise prices or returns the website does not state.
4. **Production → Create release** → upload the `.aab` → release notes → review → **Start rollout**. The first review can take several days.

## 7. Make links open in the app (optional, "App Links")
`android:autoVerify` is set for your domain. For verification to succeed, your website must serve `https://<your-domain>/.well-known/assetlinks.json` containing the app's package name and the SHA-256 fingerprint of the **Play App Signing** certificate (Play Console → Setup → App signing). Without that file the app still works; links just open in the browser.

## 8. For every later release
Raise `versionCode`, build `bundleRelease`, upload, roll out. Keep this repository and the key backed up.

## Not included
There is no iOS app. See the web repository's `mobile/` folder for a Capacitor starting point; an iOS build needs a Mac with Xcode and an Apple Developer account.
