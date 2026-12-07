# Argonapp for Android

Argonapp is a native Android sign-in and study dashboard. It uses the existing Supabase project and account records shared with the Argonplat web application.

## App scope

The app intentionally contains only two screens:

- Sign in / sign up — username and password, Google, and Discord.
- Dashboard — study stopwatch, subjects, task list, profile and mail controls.

There is no mobile analytics, buckets, flashcards, glass appearance editor, or secondary workspace navigation.

## Authentication

Username and password accounts use the same coolanas-auth signup function and the same SHA-256 username-to-email mapping as the web login, so existing username accounts are retained. Google and Discord use Supabase Auth PKCE.

The Android OAuth callback is argonapp://auth-callback. Add this exact URI to Supabase Dashboard → Authentication → URL Configuration → Redirect URLs before testing provider sign-in on a device. Google and Discord should continue to use the existing Supabase provider credentials. The app registers this URI as an Android deep link and passes it as the OAuth redirect target.

The Android applicationId remains com.coolanas.app to retain the existing package identity. However, CI debug APKs may be signed with a different ephemeral debug certificate from a previously installed build. Android will reject an in-place update when the signing certificates differ, so uninstall an older debug build before installing this APK. Account data stored in Supabase is retained; local preferences and cached state are cleared on uninstall. A distributable update should be signed with the same managed release keystore as the previous release.

## Dashboard and data

The stopwatch is controlled by the shared coolanas_account_stopwatch_action database RPC. The server remains the source of truth. Subjects, tasks and profile data continue to use the existing Supabase project and authenticated account. The task list uses the same tasks_get, tasks_save and tasks_day_save actions as the web dashboard, including daily completion snapshots and lock state.

## Build and test

Build the debug APK:

    ./gradlew :app:assembleDebug

Run JVM tests:

    ./gradlew :app:testDebugUnitTest

Run the Android emulator smoke test:

    ./gradlew :app:connectedDebugAndroidTest

The CI workflow builds and uploads the debug APK, runs unit tests and launches the app in an Android emulator.

## Technology

- Kotlin 2.4.21 and Jetpack Compose
- Android Gradle Plugin 9.4.1 / Gradle 9.6.0
- Supabase Kotlin SDK 3.9.0
- Ktor 3.6.0 (OkHttp engine)
- Minimum Android 8.0 (API 26), compile SDK 37, target SDK 36
