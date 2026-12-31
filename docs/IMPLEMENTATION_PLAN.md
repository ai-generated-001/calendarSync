# CalendarSync — Implementation Plan

## 1. Goals & Scope
Build a native Android application (`com.calendarsync.app`) that synchronizes local OS calendars (`CalendarContract`) with Google Calendar on **ColorOS 17** (China ROM with GMS or VPN).

### Key Requirements
- **Zero hard Play Services dependency**: Browser-based OAuth 2.0 + PKCE via `AppAuth-Android`, calling Google Calendar API v3 directly over Retrofit/OkHttp.
- **Per-mapping sync direction**: User chooses `TWO_WAY`, `OS_TO_GOOGLE`, or `GOOGLE_TO_OS` for each 1-to-1 calendar pair.
- **Single Google account for v1**: Data model (`accountEmail` on `calendar_mappings`) stays extensible for multi-account support later.
- **Conflict resolution**: Last-write-wins using modification timestamps, with configurable tie-breaker (`LAST_WRITE_WINS_GOOGLE` or `LAST_WRITE_WINS_OS`).
- **Event fidelity**: Title, description, location, start/end, all-day, timezone, reminders, `RRULE` + exception instances, and deletions.
- **Time window & deletion safety**: Configurable window (default: 3 months past to 1 year future). Deletions only propagate for events previously tracked in Room.
- **Initial deduplication**: Fingerprint matching (`normalized title + start + end + allDay`) on first sync, then Room mapping (`localEventId ↔ googleEventId`, `iCalUid`, SHA-256 `contentHash`) + Google `syncToken`.
- **OAuth configuration**: `local.properties` (gitignored) → `BuildConfig.GOOGLE_OAUTH_CLIENT_ID`, plus optional runtime override in Settings.
- **Triggers & ColorOS 17 reliability**: Manual Sync Now, periodic WorkManager sync, WorkManager `TriggerContentUri` (`CalendarContract.Events.CONTENT_URI`), and an in-app ColorOS 17 setup guide.

---

## 2. Architecture

Single `:app` module following **Clean Architecture + MVVM**:

```text
app/src/main/java/com/calendarsync/app/
├── CalendarSyncApp.kt              # @HiltAndroidApp + HiltWorkerFactory
├── MainActivity.kt                 # Compose host
├── di/                             # Hilt modules (Database, Network, Repository)
├── domain/
│   ├── model/                      # CalendarMapping, CalendarEvent, SyncDirection, ConflictPolicy, SyncResult
│   ├── repository/                 # MappingRepository, SyncLogRepository, AuthRepository
│   └── usecase/                    # TriggerManualSyncUseCase, future sync/mapping use cases
├── data/
│   ├── local/
│   │   ├── calendar/               # OsCalendarDataSource (CalendarContract)
│   │   ├── db/                     # CalendarSyncDatabase, entities, DAOs
│   │   └── prefs/                  # SyncPreferencesDataSource (DataStore)
│   ├── remote/
│   │   ├── auth/                   # GoogleAuthManager (AppAuth OAuth2 + PKCE)
│   │   └── google/                 # GoogleCalendarApi + Kotlinx Serialization DTOs
│   └── repository/                 # Repository implementations
├── sync/
│   ├── engine/                     # CalendarSyncEngine
│   ├── diff/                       # EventDiffCalculator (fingerprint, SHA-256 hash, LWW)
│   ├── mapper/                     # EventMapper (CalendarEvent <-> GoogleEventDto)
│   ├── worker/                     # CalendarSyncWorker, SyncScheduler
│   └── coloros/                    # ColorOsHelper (battery optimization & app info intents)
└── ui/
    ├── dashboard/                  # Status, Sync Now, quick ColorOS guide link
    ├── mappings/                   # 1-to-1 OS <-> Google pair editor + direction selector
    ├── onboarding/                 # ColorOS 17 background reliability checklist
    ├── logs/                       # Recent sync history & error details
    ├── settings/                   # OAuth Client ID override, window, interval, tie-breaker
    ├── navigation/                 # CalendarSyncNavHost
    └── theme/                      # Material 3 theme
```

---

## 3. Data Model & Storage

### Room Database (`calendar_sync.db`, v1)
- **`calendar_mappings`**
  - `id` (PK), `accountEmail`, `localCalendarId`, `localCalendarName`, `googleCalendarId`, `googleCalendarName`, `direction`, `enabled`, `googleSyncToken`, `lastSyncedAtEpochMs`
- **`synced_events`**
  - `id` (PK), `mappingId` (indexed), `localEventId`, `googleEventId`, `iCalUid`, `contentHash`, `lastLocalUpdatedAtEpochMs`, `lastRemoteUpdatedAtEpochMs`, `lastSyncedAtEpochMs`
  - Unique indices on `(mappingId, localEventId)` and `(mappingId, googleEventId)`
- **`sync_logs`**
  - `id` (PK), `mappingId`, `timestampEpochMs`, `success`, `summary`, `errorDetail`

### DataStore Preferences (`sync_preferences`)
- `past_window_months` (default `3`)
- `future_window_months` (default `12`)
- `periodic_interval_minutes` (default `30`, min `15`)
- `conflict_policy` (default `LAST_WRITE_WINS_GOOGLE`)
- `oauth_client_id_override` (optional override for `BuildConfig.GOOGLE_OAUTH_CLIENT_ID`)

### Auth State Storage
- AppAuth `AuthState` (JSON) stored privately and excluded from cloud backup (`backup_rules.xml` & `data_extraction_rules.xml`). In M1, encrypt with Android Keystore-backed `EncryptedSharedPreferences` or Tink.

---

## 4. Sync Engine Design

1. **Acquire Token**: Refresh access token via AppAuth; if missing/revoked, record log and abort gracefully.
2. **Pull Local Changes**: Query `CalendarContract.Events` (+ `Reminders`) for `localCalendarId` within `[now - pastWindowMonths, now + futureWindowMonths]`, including `DELETED = 1` rows for tracked events.
3. **Pull Remote Changes**:
   - If `googleSyncToken != null`: call `events.list(syncToken = ...)`. On HTTP `410 Gone`, clear `syncToken` and fall back to a full windowed pull.
   - Otherwise: full windowed pull with `timeMin`, `timeMax`, `showDeleted = true`, `singleEvents = false` (preserves `RRULE` + exceptions).
4. **Initial Deduplication (First Sync)**:
   - For untracked local/remote events with matching `EventDiffCalculator.fingerprint(...)`, link them in `synced_events` instead of creating duplicates.
5. **Directional Reconciliation**:
   - `OS_TO_GOOGLE`: Push local creates/updates/tracked-deletes only; ignore remote edits.
   - `GOOGLE_TO_OS`: Apply remote creates/updates/tracked-deletes only; ignore local edits.
   - `TWO_WAY`: Compare current local hash and remote hash against `synced_events.contentHash`:
     - Only local changed → push to Google.
     - Only remote changed → apply to OS calendar.
     - Both changed → `EventDiffCalculator.resolveConflict(localUpdated, remoteUpdated, policy)`.
     - Neither changed → skip (loop prevention).
6. **Persist State**: Update `synced_events` (`contentHash`, timestamps), store `nextSyncToken` on `calendar_mappings`, and append a `sync_logs` row.

### Recurrence & Exception Handling
- Sync master recurring events using `RRULE` (and `singleEvents = false`).
- Map Google exception instances (`recurringEventId` + `originalStartTime`) to Android `CalendarContract.Events.ORIGINAL_ID` + `ORIGINAL_INSTANCE_TIME`.
- Store `allDay` dates in UTC (`YYYY-MM-DD` for Google API) to avoid timezone day-shift bugs.

---

## 5. ColorOS 17 Background Reliability
- **Periodic sync**: `PeriodicWorkRequest` (default 30 min, min 15 min) with `NetworkType.CONNECTED`.
- **Local change trigger**: `OneTimeWorkRequest` with `addContentUriTrigger(CalendarContract.Events.CONTENT_URI, true)` and 5s–60s debounce; re-armed after each run.
- **In-app ColorOS Guide**:
  - Request `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
  - Deep link to App Info settings for Auto-Launch / Allow Background Activity.
  - Checklist reminding user to disable ColorOS Background App Freeze for CalendarSync.
- **Network / VPN resilience**: Exponential backoff on transient HTTP/IO errors (`Result.retry()`), honoring HTTP `429`/`5xx` without losing `syncToken`.

---

## 6. Phased Milestones

| Milestone | Scope | Done Criteria |
| --- | --- | --- |
| **M1: Foundation & Auth** | Runtime calendar permissions, encrypted AppAuth `AuthState` persistence, OAuth login/logout UI, Settings Client ID override | Sign in with Google via browser PKCE on ColorOS 17 without Play Services; refresh token survives app restart |
| **M2: OS Calendar & Mapping UI** | Full `OsCalendarDataSource` CRUD (events, reminders, all-day, UTC handling), list Google calendars, Mappings screen CRUD + direction picker | User creates/edits/deletes 1-to-1 mappings with per-mapping direction |
| **M3: Google Client & One-Way Sync** | Pagination, `syncToken` incremental pull (`410 Gone` fallback), `OS_TO_GOOGLE` and `GOOGLE_TO_OS` sync paths, safe deletion propagation | One-way sync creates, updates, and deletes tracked events accurately with no duplicates |
| **M4: Two-Way Sync, Conflicts & Recurrence** | Fingerprint initial matching, SHA-256 loop prevention, LWW conflict resolver with tie-breaker, `RRULE` + exception instances | Two-way edits converge cleanly; recurring events and single-instance overrides stay in sync |
| **M5: Background Triggers & ColorOS 17** | Re-arming `TriggerContentUri`, configurable periodic WorkManager interval, ColorOS setup status checks, retry/backoff | Background sync fires after local calendar edits and survives screen-off on ColorOS 17 |
| **M6: Logs, Diagnostics & Polish** | Sync Logs screen with filtering/error detail, manual Sync Now progress indicator, notification on persistent auth/sync failure, DataStore window controls | User can inspect every sync outcome and recover cleanly from expired tokens or VPN drops |
| **M7: Device QA & Release Prep** | Test on ColorOS 17 device across China ROM + VPN scenarios, Room migration tests, R8/ProGuard verification | Release-ready APK passes full manual & automated test checklist |

---

## 7. Testing & Verification Strategy
- **Unit tests (JVM)**:
  - `EventDiffCalculatorTest` (fingerprints, deterministic hashing, LWW tie-breakers)
  - `EventMapperTest` (all-day UTC dates, timezone preservation, `RRULE`, reminders)
  - `CalendarSyncEngineTest` (fake OS/Google sources verifying one-way, two-way, `410 Gone` reset, initial deduplication, safe delete rules)
- **Instrumented / Device checks (ColorOS 17)**:
  - Calendar read/write permissions grant & revocation handling
  - AppAuth browser PKCE redirect back to `com.calendarsync.app:/oauth2redirect`
  - VPN drop mid-sync and recovery on next retry
  - Battery optimization exemption + screen-off periodic sync verification
