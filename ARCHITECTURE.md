# ServeEasy Ops — Architecture Write-Up

## 1. Module Structure

ServeEasy Ops follows a Clean Architecture multi-module layout:

- **`:core`** — Pure Kotlin Domain layer (`model`, `rules`, `repository`, `usecase`) + Data layer (`Room`, `DataStore`, `EncryptedSharedPreferences`, `Retrofit`/`OkHttp` + `TokenAuthenticator`, `OkHttp WebSocket`, `WorkManager`, `Analytics`/`Crashlytics`, and the in-process `MockApiServer`).
- **`:feature-bookings`** — Jetpack Compose Material 3 UI (`Login`, `Dashboard`, `BookingList`, `BookingDetail`, `BookingsMap`) with Unidirectional Data Flow (`StateFlow<UiState>` + `Channel` one-off events) and `SavedStateHandle` persistence across configuration changes and process death.
- **`:app`** — Android application shell (`ServeEasyApplication`, `MainActivity` Navigation + Deep links, `LocationSharingService`, `ServeEasyFirebaseMessagingService`, `FlutterBridgeManager`, `PendingBookingsGlanceWidget`).
- **`flutter_catalogue` (`:flutter`)** — Embedded Flutter 3.x add-to-app module using `flutter_bloc` for Service Catalogue management.

```mermaid
flowchart LR
    UI["Compose UI (:feature-bookings)"] --> VM["ViewModels (StateFlow + SavedStateHandle)"]
    VM --> UC["Domain UseCases & BookingStatusRules"]
    UC --> REPO["BookingRepositoryImpl (SSOT)"]
    REPO <--> ROOM["Room DB + PagingSource + PendingSyncOps"]
    REPO --> REST["Retrofit + OkHttp (AuthInterceptor & TokenAuthenticator)"]
    REPO <-- "Live Events" --> WS["OkHttp WebSocket (Exponential Backoff)"]
    REPO --> WM["WorkManager (BookingSyncWorker)"]
    FCM["FCM Service"] --> ROOM
    APP["Kotlin FlutterBridgeManager"] <-- "MethodChannel & EventChannel" --> FL["Flutter Catalogue Module (BLoC)"]
```

## 2. Data Flow, Offline Queue & WebSocket Sync

- **Single Source of Truth (SSOT)**: All booking screens (`Dashboard`, `BookingList` via Paging 3 `PagingSource`, `BookingDetail`, `BookingsMap`) observe reactive Room `Flow`s.
- **Status Transition Enforcement**: `BookingStatusRules` enforces the exact transition state machine in `:core:domain` (`PENDING -> CONFIRMED|CANCELLED`, `CONFIRMED -> IN_PROGRESS|CANCELLED`, `IN_PROGRESS -> COMPLETED`, final states immutable) before any repository mutation runs.
- **Offline Mutations & 409 Conflict Rollback**: When offline or encountering transient network/5xx errors, `BookingRepositoryImpl` optimistically updates Room (`SyncStatus.PENDING_SYNC`), enqueues a `PendingSyncOpEntity` row with `expectedVersion`, and schedules `BookingSyncWorker` (`NetworkType.CONNECTED`, exponential backoff). If the server returns `HTTP 409 Conflict`, the worker fetches the server's authoritative state, rolls back Room to `SyncStatus.SYNCED`, and emits a `ConflictAlert` to notify the user.
- **Live Sync**: `BookingsWebSocketClient` listens on `/ws/admin/bookings` (reconnecting with exponential backoff + jitter) and upserts incoming events into Room while protecting any locally pending `PENDING_SYNC` rows from being overwritten.

## 3. Background Work & Security

- **Security**: JWT access/refresh tokens and operator metadata are stored in `EncryptedSharedPreferences` backed by an Android Keystore `AES256_GCM` `MasterKey`. `AuthInterceptor` injects the Bearer header, while `TokenAuthenticator` handles transparent `/auth/refresh` retries and forces global sign-out on unrecoverable `401` responses.
- **Foreground Location**: Moving a booking to `IN_PROGRESS` starts `LocationSharingService` (`foregroundServiceType="location"`), which posts coordinates every 60s to `POST /staff/location` and stops automatically when the booking reaches `COMPLETED`/`CANCELLED` or when stopped manually.

## 4. Kotlin ↔ Flutter Communication

- **Cached Engine**: `MainActivity` defers warm-up of a single `FlutterEngine` via `Looper.myQueue().addIdleHandler` into `FlutterEngineCache` (with a safe lazy fallback in `FlutterCatalogueActivity.provideFlutterEngine`), avoiding Dart VM init overhead before Frame #1.
- **`MethodChannel` (`com.fourteenzones.serveeasy/catalogue_bridge`)**: Flutter requests `{ token, baseUrl, userName, userRole }` on demand (`getAuthConfig`) and keeps the token strictly in memory—never persisted on disk. Saving or toggling a service invokes `onServiceSaved`, prompting the native dashboard to refresh and logging `service_saved` to Firebase Analytics.
- **`EventChannel` (`com.fourteenzones.serveeasy/live_header`)**: Kotlin combines `ConnectivityObserver.isOnline` and Room's today-pending count into a live stream rendered in the Flutter catalogue header.
