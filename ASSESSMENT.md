# Android Developer (Kotlin + Flutter) – Technical Assessment

**Date:** Nov 30, 2026 · @SCT

Candidates build the Android operations app for the Service Booking System. Booking management, maps, push and background location are native Kotlin with Jetpack Compose. The service catalogue is a Flutter module inside the same app, connected through custom `MethodChannel`s and `EventChannel`s.

| Item | Detail |
| :--- | :--- |
| **Company** | Fourteen Zones Technology PL |
| **Position** | Android Developer — Native & Cross-Platform (Kotlin + Flutter) |
| **Openings** | 1 |
| **Experience level** | About 2–3 years overall: at least 1 year native Kotlin and at least 1 year Flutter |
| **Assessment type** | Individual technical assignment |
| **Submission window** | 48 hours |
| **Expected effort** | 6–8 hours |

---

## 1. Project Overview

Build **ServeEasy Ops**, an Android app for admins and field staff. It manages the bookings and services of a Service Booking and Order Management System. Staff sign in, see today's and upcoming bookings, move bookings through their statuses, see booking locations on a map, get push alerts for new bookings and manage the service catalogue. The app must keep working when the network is poor.

There is no backend to build. Write a mock API that follows the contract in section 3.7 (contract section), for example an OkHttp `MockWebServer`/interceptor, a local JSON server, or Mockoon. The base URL must be configurable per build variant.

---

## 2. Required Technologies

| Area | Requirement |
| :--- | :--- |
| **Language** | Kotlin 1.9+ or 2.x, coroutines and Flow |
| **UI (native)** | Jetpack Compose (XML views allowed where it makes sense), Material 3, Navigation |
| **Architecture** | MVVM or MVI with Jetpack ViewModel; Hilt or Koin for dependency injection |
| **Networking** | Retrofit (or Ktor) with OkHttp interceptors; OkHttp WebSocket for live updates |
| **Persistence** | Room (offline cache), DataStore |
| **Background work** | WorkManager; a foreground service for location sharing |
| **Security** | Android Keystore with `EncryptedSharedPreferences` (or an equivalent) for the token |
| **Maps and Firebase** | Google Maps SDK (Maps Compose); Firebase Cloud Messaging, Crashlytics and Analytics |
| **Flutter** | Flutter 3.x module added to the app (add-to-app), cached `FlutterEngine`, BLoC, Riverpod or Provider |
| **Flutter ↔ Android bridge** | Custom `MethodChannel` and `EventChannel` in Kotlin (Pigeon allowed) |
| **Tooling** | Android Studio, Gradle Kotlin DSL, `minSdk 26`, `targetSdk 34+`, Git/GitHub |

---

## 3. Functional Requirements

### 3.1 Authentication
- Login screen with validation; only users with the `ADMIN` or `STAFF` role may sign in.
- JWT stored encrypted with an Android Keystore key (`EncryptedSharedPreferences` or equivalent), never in plain `SharedPreferences`.
- An OkHttp interceptor adds the token; a `401` signs the user out and returns to login.
- Session survives process death and app restart.

### 3.2 Bookings and Live Updates (Native Kotlin + Compose)
- Dashboard with today's counts by status (`Pending`, `Confirmed`, `In progress`).
- Booking list with paging (Paging 3 or manual), filter by status and date range, and search by customer name.
- Booking detail screen with customer, service, slot, address, notes and a status history.
- Status updates follow the rules in section 3.3. Show only the actions that are allowed for the current status.
- Live updates: new bookings and status changes arrive over a WebSocket and update Room, so every screen refreshes on its own. Reconnect with backoff after a network drop.
- Pull-to-refresh and a clear "last synced" time.

### 3.3 Status Transition Rules

| From | Allowed next status |
| :--- | :--- |
| `PENDING` | `CONFIRMED`, `CANCELLED` |
| `CONFIRMED` | `IN_PROGRESS`, `CANCELLED` |
| `IN_PROGRESS` | `COMPLETED` |
| `COMPLETED` | none (final) |
| `CANCELLED` | none (final) |

Enforce these rules in the domain layer and cover them with unit tests. Do not rely only on hiding buttons.

### 3.4 Offline Support
- Cache bookings in Room; the list renders from the database (single source of truth).
- Status changes made offline are queued and sent by WorkManager when the network returns.
- If the server rejects a queued change (`409` conflict), show it to the user and roll back the local state.

### 3.5 Map and Field Location
- Map screen (Google Maps SDK / Maps Compose) with today's bookings as markers, coloured by status; tapping a marker opens the booking detail.
- Show the staff member's current location after asking for location permission; handle "denied" and "don't ask again".
- Location sharing: when a booking moves to `IN_PROGRESS`, start a foreground service (`type location`) with an ongoing notification. It sends the location every 60 seconds to `POST /staff/location` and stops on `COMPLETED`, `CANCELLED` or when the user stops it.
- Use your own free Maps API key from `local.properties`; never commit keys.

### 3.6 Push Notifications and Firebase
- Firebase Cloud Messaging for "new booking" and "booking cancelled by customer", with separate notification channels.
- Tapping a notification opens the booking detail through the deep link `serveeasy-ops://bookings/{id}`, from foreground, background and a cold start.
- Data messages also update Room, so lists are fresh when the app opens.
- Android 13+ `POST_NOTIFICATIONS` permission, asked at a sensible moment.
- Crashlytics: report non-fatal errors for failed API calls, and add a debug-only "test crash" option.
- Analytics: log at least 3 events, such as `booking_status_changed`, `map_opened` and `service_saved`.
- Do not commit `google-services.json`; explain in the README how reviewers add their own Firebase project, and how to send a test push.

### 3.7 Mock API Contract

| Method | Endpoint | Purpose |
| :--- | :--- | :--- |
| `POST` | `/auth/login` | Returns `access_token`, `expires_in`, `user` with `role` |
| `GET` | `/admin/bookings?status=&from=&to=&q=&page=` | Paginated bookings with address and coordinates |
| `GET` | `/admin/bookings/{id}` | Booking detail with history |
| `PATCH` | `/admin/bookings/{id}/status` | Body `{ "status": "CONFIRMED" }` |
| `POST` | `/staff/location` | Body `{ lat, lng, booking_id, recorded_at }` |
| `POST` | `/devices` | Register the FCM token |
| `GET` | `/services?page=&q=` | Service list |
| `POST` / `PUT` | `/services`, `/services/{id}` | Create or update a service |
| `PATCH` | `/services/{id}/active` | Activate or deactivate a service |
| `WS` | `/ws/admin/bookings` | Sends new bookings and status changes |

The mock must return realistic errors: `400`, `401`, `403` for the wrong role, `404`, `409` for an invalid or stale transition, and `500`. It must also be able to simulate WebSocket events.

---

## 4. Native Android Requirements (Kotlin)
- Compose UI with Material 3, light and dark theme, and state hoisting.
- Unidirectional data flow: the ViewModel exposes `StateFlow<UiState>`, and one-off events are handled safely.
- Repository pattern with Room as the source of truth and REST plus WebSocket as sync sources.
- Background work that respects Android limits: WorkManager for the offline queue, a correctly declared foreground service for location, and nothing on the main thread that could cause an ANR.
- Configuration changes and process death do not lose user input (`SavedStateHandle`).
- Device and OS fragmentation: run the app on an API 26 emulator and an API 34+ emulator, plus one small and one large screen. Enable `StrictMode` in debug builds and fix what it reports.

---

## 5. Flutter Module Requirements
- Create the Service Catalogue as a Flutter module embedded in the Android app (add-to-app).
- Screens: service list with search, service detail, create/edit service form, activate/deactivate toggle.
- Use a cached `FlutterEngine` so the module opens quickly.
- Custom `MethodChannel` (Kotlin): Flutter asks the native side for the auth token and base URL. Flutter must not store the token itself.
- Custom `EventChannel` (Kotlin): the native side streams connectivity status and the live pending-booking count into the Flutter header.
- When a service is saved in Flutter, notify the native side so the dashboard refreshes.
- Flutter state management: BLoC, Riverpod or Provider; explain your choice.

---

## 6. Additional Technical Requirements
- JUnit tests for the status-transition rules, the repository and ViewModels (with Turbine or similar for Flow).
- At least 1 Room DAO test and 1 Compose UI test.
- At least 2 Flutter widget or unit tests for the catalogue module.
- Build variants `mock` and `staging` with separate base URLs.
- `ktlint` or `detekt` and `flutter analyze` pass.
- Release readiness: a signed release Android App Bundle (AAB) built with R8, with signing details read from environment variables or `local.properties`, never committed.
- Meaningful Git commits that show progress.

---

## 7. Bonus (Optional)
- A short performance note: one Android Studio Profiler or Perfetto trace, what you found and what you changed.
- Baseline Profile or a measured cold-start time.
- Jetpack Glance home-screen widget showing today's pending count.
- Refresh-token flow with an OkHttp `Authenticator`.
- Multi-module Gradle setup (`:core`, `:feature-bookings`, `:flutter-catalogue`).
- CI on GitHub Actions running tests and building the AAB.
- Tablet or foldable layout for the booking list and detail.

---

## 8. Submission Requirements
- GitHub repository (public, or shared with reviewers).
- `README` with setup steps, Android Studio, JDK and Flutter versions, how to build each variant, and how to add a Maps key and a Firebase project.
- A debug APK attached to a GitHub release, and the command that builds the signed AAB.
- Architecture write-up (half a page): modules, data flow, offline and WebSocket sync, background work, and how Kotlin and Flutter communicate.
- Screenshots or a screen recording (3 minutes or less) showing an offline-then-sync flow, the map, a push tap and location sharing.
- Which emulators or devices you tested on, and any fragmentation issues you hit.
- Mock login credentials for an `ADMIN` and a `STAFF` user.

---

## 9. Time Allocation

| Activity | Suggested time |
| :--- | :--- |
| Architecture, models, mock API (REST + WebSocket) and DI | 1 hour |
| Native booking feature (Compose, Room, WorkManager) | 2 hours |
| Maps, location service, FCM and Firebase | 1.5 hours |
| Flutter catalogue module and channels | 1.5 hours |
| Testing and documentation | 1 hour |
| Polish and buffer | 0.5–1 hour |

---

## 10. Evaluation Criteria

| Criterion | Points |
| :--- | :--- |
| Android architecture and Kotlin code quality | 15 |
| Jetpack Compose UI and UX states | 10 |
| Data layer: networking, WebSocket, Room, offline sync | 15 |
| Business logic (status transitions, role handling) | 10 |
| Maps, background location service, FCM and Firebase | 15 |
| Flutter module and custom Method/EventChannels | 15 |
| Security, release build and device compatibility | 5 |
| Testing | 10 |
| Documentation, Git history and build setup | 5 |
| **Total** | **100** |
| Bonus items | up to +5 |

| Score | Outcome |
| :--- | :--- |
| 85–100 | Strong candidate |
| 70–84 | Good candidate |
| 55–69 | Requires further evaluation |
| Below 55 | Not recommended |

---

## 11. Follow-up Discussion

Shortlisted candidates join a 30–45 minute technical discussion. Expect questions on:
- How Room, Flow, REST and the WebSocket stay consistent, and how sync conflicts are resolved.
- Coroutine scopes, cancellation and dispatchers in your ViewModels, workers and service.
- Foreground service types, background-location rules and Doze on Android 10–14.
- FCM: notification vs data messages, token refresh and delivery when the app was killed.
- How you would debug an ANR or a crash that only happens on one manufacturer's devices.
- Recomposition: stability, `remember`, `derivedStateOf`, and how you found extra recompositions.
- Add-to-app trade-offs: engine caching, memory, app size and navigation between Kotlin and Flutter.
- Google Play: App Bundles, Play App Signing, staged rollouts, and policy for location and notification permissions.

You may also be asked to make a small live change, such as a new filter or a new allowed transition.

---

## 12. Demo Video Requirements

A short screen-recorded demo of your completed technical task is strongly recommended for all developer positions. Professional editing is not required.

Your demo video should include:
- Show the application or project running successfully.
- Demonstrate the main features and functionality you implemented.
- Walk through the key user flows relevant to the assigned technical task.
- Demonstrate how the application handles errors, edge cases, or empty states.
- Briefly explain your code structure, architecture, and important technical decisions.
- Highlight any challenges you faced and how you solved them.

---

## Final Notes

Code quality, problem-solving and understanding matter more than the number of features. Optional and bonus items are not required to pass. Work individually; you may use documentation and public resources, and you must be able to explain every line you submit.
