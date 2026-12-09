# ServeEasy Ops — Android & Flutter Operations App

**ServeEasy Ops** is the field-staff and admin operations application for the ServeEasy Service Booking and Order Management System. Built in **Clean Architecture** across multi-module **Kotlin (Jetpack Compose)** and an embedded **Flutter 3.x module (add-to-app)** connected via custom `MethodChannel` and `EventChannel` bridges.

---

## Tooling & Environment Versions

| Component | Version |
| :--- | :--- |
| **JDK** | OpenJDK 21 (Temurin 21.0.11 LTS) |
| **Gradle** | 9.5.0 (Kotlin DSL + Version Catalog `gradle/libs.versions.toml`) |
| **Android Gradle Plugin (AGP)** | 9.3.1 |
| **Kotlin** | 2.4.20 |
| **Flutter SDK** | 3.50.2 (stable) / Dart 3.14.2 |
| **Android SDK** | `minSdk 26`, `targetSdk 35`, `compileSdk 36` |
| **IDE** | Android Studio (Ladybug / Meerkat or newer) |

---

## Quick Setup

1. **Generate the Flutter `.android/` bridge files:**
   ```bash
   cd flutter_catalogue
   flutter pub get
   cd ..
   ```
2. **Create `local.properties` in the project root** (copy from `local.properties.example`, never commit `local.properties`):
   ```properties
   sdk.dir=/path/to/Android/Sdk
   MAPS_API_KEY=YOUR_GOOGLE_MAPS_API_KEY
   ```
3. **Optional — Add Firebase (`google-services.json`):**
   - Create a Firebase project with package name `com.fourteenzones.serveeasy` (and `.mock` / `.staging` variants as needed).
   - Download `google-services.json` into `app/google-services.json` (see `app/google-services.json.template` for structure).
   - Note: `app/build.gradle.kts` conditionally applies `com.google.gms.google-services` and `com.google.firebase.crashlytics` when `app/google-services.json` exists, so `mock` builds compile and run out of the box even before Firebase is configured.

---

## Mock Login Credentials (`mock` Variant)

| Role | Email | Password | Expected Behaviour |
| :--- | :--- | :--- | :--- |
| **ADMIN** | `admin@serveeasy.app` | `admin123` | Full access to Dashboard, Bookings, Map, Catalogue |
| **STAFF** | `staff@serveeasy.app` | `staff123` | Full field staff access |
| **CUSTOMER** | `customer@serveeasy.app` | `customer123` | Rejected with `HTTP 403` (wrong role policy) |

*(In `mockDebug`, quick-fill chips are shown on the Login screen, and a **QA & Mock Simulation Tools** panel is available on the Dashboard to trigger simulated offline mode, live WebSocket bookings, `409` conflicts, `401`/`500` errors, and debug Crashlytics test crashes.)*

---

## Build Variants & Commands

The app defines an `environment` flavor dimension with two flavors:
- **`mock`**: Starts an embedded stateful `okhttp3.mockwebserver.MockWebServer` on `127.0.0.1` (random free port) supporting REST (`/auth/login`, `/auth/refresh`, `/admin/bookings`, `/staff/location`, `/devices`, `/services`) AND live WebSockets (`/ws/admin/bookings`). Both Retrofit and the Flutter `http` client talk to this same local server.
- **`staging`**: Points to `https://staging-api.serveeasy.fourteenzones.example/`.

### Build & Run APKs
```bash
# Mock Debug APK (recommended for local evaluation)
./gradlew :app:assembleMockDebug

# Staging Debug APK
./gradlew :app:assembleStagingDebug
```

### Signed Release Android App Bundle (AAB with R8)
Signing credentials are read from environment variables or `local.properties` (never committed):
- `RELEASE_STORE_FILE`
- `RELEASE_STORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`

```bash
./gradlew :app:bundleStagingRelease
# Output: app/build/outputs/bundle/stagingRelease/app-staging-release.aab
```

---

## Testing & Static Analysis

```bash
# Kotlin unit tests, Room DAO tests, Repository tests, ViewModel (Turbine) tests, and Compose UI tests
./gradlew :core:testDebugUnitTest :feature-bookings:testDebugUnitTest

# Kotlin formatting & lint check
./gradlew :core:ktlintCheck :feature-bookings:ktlintCheck :app:ktlintCheck

# Flutter static analysis & unit/widget tests
cd flutter_catalogue
flutter analyze
flutter test
```

---

## Testing FCM Push Notifications & Deep Links

When `app/google-services.json` is configured, send a Firebase Cloud Messaging **data + notification** payload from the Firebase Console or FCM HTTP v1 API:
```json
{
  "message": {
    "token": "<FCM_DEVICE_TOKEN>",
    "notification": {
      "title": "New Booking BK-201",
      "body": "Deep Home Cleaning · 10:00 AM"
    },
    "data": {
      "type": "new_booking",
      "booking_id": "BK-201",
      "status": "PENDING",
      "customer_name": "Kavita Shrestha",
      "service_name": "Deep Home Cleaning",
      "scheduled_date": "2026-12-02",
      "slot_label": "10:00 AM - 12:00 PM",
      "address": "Patan, Lalitpur",
      "lat": "27.6727",
      "lng": "85.3253"
    }
  }
}
```
- Use `"type": "booking_cancelled"` and `"status": "CANCELLED"` to route to the separate **Booking Cancellations** channel.
- Tapping the notification opens `serveeasy-ops://bookings/{id}` across foreground, background, and cold start. You can also test the deep link directly via `adb`:
  ```bash
  adb shell am start -a android.intent.action.VIEW -d "serveeasy-ops://bookings/BK-101" com.fourteenzones.serveeasy.mock
  ```

---

## Key Technical Decisions

### Flutter State Management: Why BLoC?
The Service Catalogue module uses **`flutter_bloc`**:
- Clear separation between UI widgets, `CatalogueBloc`, `ServiceRepository`, and `NativeBridge` (`MethodChannel` / `EventChannel`).
- Deterministic `Event -> State` transitions make testing with `bloc_test` + `mocktail` concise and reliable without needing `BuildContext` inside business logic.

### StrictMode & Fragmentation Notes
- **`StrictMode` in Debug Builds**: `ServeEasyApplication` enables `ThreadPolicy.detectAll()` and `VmPolicy` leak detectors in `BuildConfig.DEBUG`. To stay clean on the main thread:
  1. `TokenManager` initializes Android Keystore `MasterKey` and `EncryptedSharedPreferences` asynchronously on `Dispatchers.IO`, gating initial route resolution cleanly.
  2. `MockApiServer` binds on `Dispatchers.IO`.
  3. `FlutterBridgeManager` wraps only the main-thread `FlutterEngine` asset bootstrap with a scoped `StrictMode.allowThreadDiskReads()` restoration block.
- **API 26–35+ Compatibility**: Uses `ServiceCompat.startForeground` with `FOREGROUND_SERVICE_TYPE_LOCATION`, runtime `POST_NOTIFICATIONS` request on Android 13+, and `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` handling including "Don't ask again" App Settings navigation.
- **Responsive Layout**: `BookingListScreen` adapts into a side-by-side master/detail two-pane layout on screens `>= 840dp`.

---

## Performance Note (Perfetto Trace, Cold-Start Benchmarks & Baseline Profile)

### 1. What We Measured & Found (Perfetto + `am start -S -W`)
Cold-start traces were captured via `perfetto` (`sched/sched_switch`, `am`, `wm`, `view`, `gfx`, `dalvik`) and `adb shell am start -S -W` on a physical **CPH2793 (Android 16 / API 36)** running `mockDebug`:
- **Finding:** `ServeEasyApplication.onCreate()` previously called `FlutterBridgeManager.getOrCreateCachedEngine(this)` synchronously during `bindApplication`, loading `libflutter.so`, initializing the Dart VM, and running the Dart entrypoint on the main thread **before** `MainActivity` rendered Frame #1.
- **Change Applied:**
  1. Removed eager `FlutterEngine` creation from `ServeEasyApplication.onCreate()` and deferred it to `MainActivity`'s `Looper.myQueue().addIdleHandler` so pre-warming runs only after the initial Compose frame is drawn and the main thread is idle (with a safe fallback in `FlutterCatalogueActivity.provideFlutterEngine` if opened immediately).
  2. Added `android.os.Trace` sections (`ServeEasyApp.onCreate`, `FlutterBridge.createEngine`) for trace visibility.
  3. Added an ART **Baseline Profile** at `app/src/main/baseline-prof.txt` covering cold-start classes (`ServeEasyApplication`, `MainActivity`, `TokenManager`, `ServeEasyDatabase_Impl`, `BookingRepositoryImpl`, Compose screens, and `FlutterBridgeManager`), compiled into Release AAB/APK artifacts via `compileStagingReleaseArtProfile`.

### 2. Measured Cold-Start Results (`CPH2793`, Android 16 / API 36, `mockDebug`)

| Phase | Runs (`TotalTime` ms) | Median (`TotalTime`) |
| :--- | :--- | :--- |
| **Before** (eager `FlutterEngine` in `Application.onCreate`) | `1803`, `1638`, `1627`, `1734` | **`1686 ms`** |
| **After** (deferred `IdleHandler` warm-up + trace instrumentation) | `1002`, `957`, `988`, `975` | **`981.5 ms`** (**~41.8% faster**, ~704 ms saved) |

*(Note: Debug builds run without R8/ART AOT; Release builds additionally apply R8 shrinking and `baseline-prof.txt` pre-compilation.)*

### Tested Devices & Emulators
- **Physical Device:** `CPH2793` (Android 16 / API 36) — verified cold start, Perfetto traces, strict-mode logcat (zero app violations), process-death session survival, and Firebase Crashlytics.

