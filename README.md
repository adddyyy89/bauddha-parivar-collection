# SMS to Sheets (Flutter UI + native Java for SMS)

Flutter can't reliably catch SMS broadcasts or run a true background/foreground
service by itself, so the split here is:

- **Flutter (Dart)** — the settings screen and the Start/Stop switch.
- **Native Java (Android)** — actually receives SMS, matches it against your
  patterns, and posts matches to Google Sheets via a foreground service +
  WorkManager, so it keeps working even if you swipe the app away.

They talk to each other over a `MethodChannel` named `com.example.smstosheets/scan`.

## 1. Prerequisites (VS Code)
- Install the **Flutter** and **Dart** VS Code extensions.
- Install the Flutter SDK and run `flutter doctor` until it's clean for Android.

## 2. Base project
These files assume your project's package/namespace is `com.example.sms_to_sheets`
and uses the Kotlin DSL Gradle files (`build.gradle.kts`) — i.e. your existing
project. If you're starting fresh instead:
```bash
flutter create --org com.example -a java sms_to_sheets
cd sms_to_sheets
```

## 3. Drop in the provided files
- Copy `lib/main.dart` over the generated one.
- Copy the contents of `android_java_files/com/example/sms_to_sheets/` into
  `android/app/src/main/java/com/example/sms_to_sheets/` (create the folder if
  needed — **overwrite** any existing `MainActivity.java` there with the one
  provided here).
- Replace `android/app/src/main/AndroidManifest.xml` with
  `android_manifest_and_gradle/AndroidManifest.xml` (or merge the
  permissions/`<receiver>`/`<service>` blocks into your existing one if it
  already differs, e.g. you changed the app label).
- Replace `android/app/build.gradle.kts` with
  `android_manifest_and_gradle/build.gradle.kts` — it's your file plus the
  `androidx.work` dependency and a `minSdk` override to 26 (the
  `Telephony.Sms.Intents` APIs used here need API 26+).
- Merge `pubspec.yaml`'s dependencies into the generated `pubspec.yaml`, or
  just run:
  ```bash
  flutter pub add permission_handler http
  ```

## 4. Set up the Google Sheet
1. Open your Bauddh Samaj Vadodara spreadsheet.
2. Extensions > Apps Script, and paste in `AppsScript/Code.gs`.
3. Run `setupLogSheet` once (from the Apps Script editor toolbar) to create
   the "SMS_Log" tab with a header row.
4. Project Settings (gear icon) > Script Properties > add
   `SHARED_SECRET` = some random string you make up.
5. Deploy > New deployment > **Web app**. Execute as **Me**, access **Anyone**.
6. Copy the `.../exec` URL it gives you.

## 5. Run the app
```bash
flutter pub get
flutter run
```
In the app:
- Paste the Apps Script URL and the same shared secret from step 4.4.
- Tap the switch to grant SMS + notification permissions and start scanning.
- Send yourself a test SMS in this exact format and a new entry should land
  in the sheet within a few seconds:
  ```
  Dear Customer, Rs.100 credited to A/c ...1234 on 03-Jul-25 from AJAY BHAMRE 9574965569 via UPI Ref No 189182989 -Bank
  ```
- Check the "SMS_Log" tab in the sheet after each test — every processed SMS
  is recorded there with a Status column (`Credited`, `Credited (check note)`,
  `No Match`, `Multiple Matches`, or `Error`) so you can see exactly what
  happened, even for ones that didn't get auto-credited.

## How matching works
The app only recognizes SMS matching your bank's specific UPI-credit wording
(see `SmsParser.java` for the regex). Anything else is silently ignored.
Once parsed, the script tries in order:
1. Match by phone (last 10 digits) — if exactly one row matches, use it.
2. If the name on that row doesn't reasonably match the SMS name, it's still
   credited but flagged with a note in SMS_Log for you to double check.
3. If no phone match, fall back to an exact name match.
4. If phone matches multiple rows (e.g. a shared family number), narrow down
   using the name.
5. Anything still ambiguous, or with zero matches, is **not** written to the
   main sheet — it's only logged, so you can add it manually.

If your bank ever changes its SMS wording, or you add a second bank/UPI
provider, add another regex pattern to `SmsParser.java` alongside the
existing one rather than replacing it.

## Notes & caveats
- **Google Play policy**: apps using `READ_SMS`/`RECEIVE_SMS` are heavily
  restricted on the Play Store — SMS access has to be a core, declared
  feature of the app, and you'll go through Play Console's permissions
  declaration form. Fine for personal use / sideloading; worth knowing before
  you plan to publish.
- **Battery optimization**: some OEMs (Xiaomi, Oppo, etc.) aggressively kill
  background services regardless of the foreground notification. You may
  need to tell users to disable battery optimization for the app.
- **Security**: the Web App URL + shared secret are the only things
  protecting your sheet from random writes once deployed with "Anyone"
  access — don't share the URL, and rotate the secret if you ever suspect
  it leaked.


Google App script
Deployment ID: AKfycbzyX6PsKv_-aeOsI8XavyFs6TtMFe-qR3dxtELXHh4ZBSJXF7NKCrHJMpIZ2sQqxtqE
Web App: https://script.google.com/macros/s/AKfycbzAXSBg33-cdghJCcZcIfQwNy3GIjB4CFy-YaN9yI6wSajCHeRPVMUPNeTVYJ-D4agW/exec