# CalendarSync

Native Android app (Kotlin + Jetpack Compose) that syncs your local OS calendar (`CalendarContract`) with Google Calendar on **ColorOS 17**.

- Uses browser-based **OAuth 2.0 + PKCE** (`AppAuth-Android`) with **zero Google Play Services dependencies** (friendly for ColorOS China ROM + VPN).
- Supports configurable **1-to-1 mappings** with per-mapping sync direction (`TWO_WAY`, `OS_TO_GOOGLE`, `GOOGLE_TO_OS`).
- Tracks synced events in Room with fingerprint deduplication on initial sync, SHA-256 content hashes for loop prevention, and last-write-wins conflict resolution.
- Includes **WorkManager** periodic sync, `ContentUri` local-change triggers, and an in-app **ColorOS 17 Setup Guide**.

See [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md) for the full architecture, data model, sync engine design, and phased milestones.

## Architecture
Single `:app` module using Clean Architecture + MVVM:
- `domain/` — models, repository interfaces, use cases
- `data/` — `CalendarContract` source, Room database, DataStore prefs, AppAuth, Google Calendar API v3 (Retrofit + Kotlinx Serialization)
- `sync/` — sync engine, diff/hash calculator, mapper, WorkManager worker/scheduler, ColorOS helper
- `ui/` — Jetpack Compose (Material 3) screens: Home, Mappings, Logs, Settings, ColorOS 17 Guide

## Prerequisites & OAuth Setup
1. Create an OAuth 2.0 Client ID in Google Cloud Console with the **Google Calendar API** enabled.
2. Copy `local.properties.example` to `local.properties` (gitignored) and configure:
   ```properties
   sdk.dir=/opt/android-sdk
   GOOGLE_OAUTH_CLIENT_ID=your-client-id.apps.googleusercontent.com
   GOOGLE_OAUTH_REDIRECT_URI=com.calendarsync.app:/oauth2redirect
   ```
   You can also override the OAuth Client ID at runtime in the app's **Settings** screen.

## Build & Test
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```
The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
