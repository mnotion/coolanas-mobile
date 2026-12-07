# Coolanas Android

A native Android companion for Coolanas, built with Kotlin and Jetpack Compose. The mobile app uses the same Supabase account and backend as the Coolanas website.

## Features

- Google sign-in using Supabase Auth PKCE.
- A single, minimalist Argonplat-style mobile dashboard. Analytics, Buckets and Flashcards are not exposed as mobile navigation destinations.
- Account-owned stopwatch controlled by the shared `coolanas_account_stopwatch_action` database RPC. The server remains the source of truth.
- Supabase Realtime updates for the signed-in account's stopwatch, with a periodic RPC refresh fallback.
- Account-synced subjects, including add, rename, colour and delete actions. New accounts start with an empty subject list, matching the web dashboard.
- A personal task list backed by the same `coolanas-files-b2` `tasks_get`, `tasks_save` and `tasks_day_save` actions used by Argonplat. Supports creation, completion, editing, deletion, drag-handle reordering, and daily locking.
- Account-scoped local task cache and pending sync retry when connectivity returns.
- Minimal profile and mail controls, including invitation responses.
- A persistent stopwatch chronometer notification and a first-launch notification permission prompt.
- Account-synced profile avatar.

The stopwatch, subjects and tasks continue to use the existing Coolanas Supabase backend. Task definitions and daily completion/lock snapshots are persisted separately, using the same edge-function contract as the web dashboard. No separate mobile task database or timer terminal has been introduced.

## Technology

- Kotlin 2.4.21
- Jetpack Compose with Material 3
- Android Gradle Plugin 9.4.1
- Gradle wrapper 9.6.0
- Supabase Kotlin SDK 3.9.0
- Ktor 3.6.0 with the OkHttp engine (required for Supabase Realtime WebSockets)
- Minimum Android version: Android 8.0 (API 26)
- Compile SDK: API 37
- Target SDK: API 36
- Java/Kotlin bytecode target: 17

## Requirements

- A stable Android Studio release.
- A JDK supported by Android Gradle Plugin 9.4. The installed Android Studio includes JBR 25; Gradle is configured to use JDK 25. In Android Studio, confirm **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK** points to the bundled runtime.
- Android SDK Platform 37, Android SDK Build-Tools, Platform-Tools, Command-line Tools, and Android Emulator. Install them in **Tools → SDK Manager**.
- For emulator use, create a virtual device in **Tools → Device Manager** using a stable Android system image. Hardware acceleration depends on Windows virtualization being enabled.

## Open and run

1. Open Android Studio and choose **Open**.
2. Select this existing `coolanas` project folder.
3. If Android Studio asks for an SDK location, choose the SDK folder shown in **Tools → SDK Manager**. This local path is stored in the ignored `local.properties` file and is not shared with other computers.
4. Wait for Gradle Sync to finish.
5. Select an emulator or an authorised Android phone and press **Run** beside the `app` configuration.

## Build and test

Run these commands from the project folder in PowerShell:

```powershell
./gradlew.bat :app:assembleDebug
./gradlew.bat test
./gradlew.bat :app:connectedDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The last command needs a running emulator or an authorised Android phone.

To build a distributable APK, use **Build → Generate Signed Bundle / APK → APK** in Android Studio and select the `release` build variant. Keep the signing keystore and its passwords secure; future updates must use the same signing key.

## Project structure

```text
app/src/main/java/com/coolanas/app/
  MainActivity.kt             Authentication and app entry point
  StudyDashboardScreen.kt     Retired legacy dashboard implementation
  ArgonMobileDashboard.kt     Minimalist dashboard, stopwatch, subjects and task list
  StudyAnalyticsScreen.kt     Retained legacy analytics implementation
  StudyBucketsScreen.kt       Owner-scoped bucket and file browsing
  StudyFlashcardsScreen.kt    Flashcards placeholder
  StudySyncManager.kt         Stopwatch RPC, analytics queue, cloud sync, local cache
  SupabaseClientProvider.kt   Shared Supabase Auth, Functions, PostgREST, Realtime
  ui/theme/Theme.kt           Material 3 light/dark theme
app/src/main/res/             Android manifest, app label, theme, and launcher assets
app/src/androidTest/          Emulator Compose launch and timer notification smoke tests
gradle/libs.versions.toml     Central dependency and plugin versions
```

Keep device-specific SDK paths, signing files, secrets, and build output out of version control.
