# Relay SMS — Native Android SMS & Regex Forwarding App

A complete, privacy-first Android messaging app written in **Kotlin** and **Jetpack Compose (Material 3)** that supports becoming the device's default SMS application via Android's official `RoleManager.ROLE_SMS` API.

All SMS storage, regex matching, and forwarding runs **100% locally on the device**. No data is uploaded to any external server.

## Requirements

- Android Studio Ladybug (2024.2.1) or newer
- JDK 17
- Android SDK 35 (`compileSdk = 35`, `minSdk = 26`)
- A physical Android device with a SIM card (recommended for real SMS testing)

## Build & Generate APK

1. Extract this ZIP archive into a local folder.
2. Open **Android Studio** -> **Open** -> select the extracted `RelaySMS` folder.
3. Let Gradle sync download dependencies automatically (Android Studio will configure the Gradle wrapper if not already present, or run `gradle wrapper` with Gradle 8.9+).
4. Build a debug APK:
   - Via Android Studio UI: **Build > Build Bundle(s) / APK(s) > Build APK(s)**
   - Output path: `app/build/outputs/apk/debug/app-debug.apk`
   - Via CLI (after generating wrapper): `./gradlew assembleDebug`
5. Run unit tests:
   - `./gradlew testDebugUnitTest`
6. Install on a connected device via ADB:
   - `adb install -r app/build/outputs/apk/debug/app-debug.apk`

## Becoming the Default SMS Application

Open **Admin Settings** inside Relay SMS and tap **Set as Default SMS App**. This invokes Android's official `RoleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)` (or `Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT` on Android 8–9).

All required Android default SMS components are included:
- `SmsDeliverReceiver` (`SMS_DELIVER`, protected by `BROADCAST_SMS`)
- `MmsDeliverReceiver` (`WAP_PUSH_DELIVER`, protected by `BROADCAST_WAP_PUSH`)
- `HeadlessSmsSendService` (`RESPOND_VIA_MESSAGE`, protected by `SEND_RESPOND_VIA_MESSAGE`)
- `MainActivity` (`SEND`, `SENDTO`, and `VIEW` for `sms`, `smsto`, `mms`, `mmsto`)

## Built-In Template Variables

Use any of these placeholders in your rule message template alongside your custom `{{field_name}}` captures:

| Variable | Description |
| --- | --- |
| `{{rule_name}}` | Name of the matching rule |
| `{{sender_phone}}` | Original sender phone number |
| `{{sender_name}}` | Resolved contact name (or phone number if unknown) |
| `{{received_at}}` | Full timestamp (`yyyy-MM-dd HH:mm:ss`) |
| `{{received_date}}` | Date (`yyyy-MM-dd`) |
| `{{received_time}}` | Time (`HH:mm`) |
| `{{message_id}}` | Message identifier / sequence ID |
| `{{sim_slot}}` | SIM label (`SIM 1`, `SIM 2`, or `Default`) |
| `{{raw_body}}` | Original SMS body |

## Privacy Notes

- `android:allowBackup="false"` plus explicit `data_extraction_rules.xml` keep SMS databases and DataStore settings off cloud backups.
- No internet permission is requested at all — the app cannot transmit SMS content over the network.
