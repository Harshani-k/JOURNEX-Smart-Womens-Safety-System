# JOURNEX – Final Production Hardening & Release Validation Report

**Date:** 2026-12-27  
**Project Path:** `C:\Users\ELCOT\.gemini\antigravity-ide\scratch\JOURNEX`  
**Application:** JOURNEX – Smart Women's Safety Check-In and Journey Monitoring System  

> **Executive Summary:** All automated code-level risks identified across the three audit passes — route deviation hardening, Android Keystore JWT encryption, multi-user Room data isolation (no `userId = 0` leaks), wildcard CORS removal, Redis shared rate-limit enforcement, OTP anti-enumeration, user-scoped sweeps & RBAC, ML timezone correctness (including Windows/`tzdata`-free fixed-offset fallback), and externalized Android release signing + R8/ProGuard config — are **implemented and verified**.  
> **Latest Automated Results:** **`170 / 170` backend pytest tests passed**, **`84 / 84` Android unit tests passed across 14 suites**, and **debug APK built cleanly (`32,061,033` bytes)**.  
> **Production Verdict:** **All code-level findings resolved; NOT yet cleared for public production launch** until the external/hardware validations in Section 6 are completed (connected device `10BG2E010L007AJ` is currently `unauthorized` in `adb`).

---

## 1. Completed Fixes (All 3 Audit Passes)

### Round 3 — Production Hardening *(latest)*
- **Priority 1 – Multi-User Room Data Isolation:**
  - `Daos.kt`: Removed `OR userId = 0` from `IncidentJournalDao.getIncidentsForUserFlow()` and `clearForUser()`. Added `clearAll()` to `CheckInRecordDao`, `JourneyLocationDao`, `SafetyEventDao`, `RiskAnalysisDao`, `EmergencyEventDao`, and `EmergencyAlertDispatchDao`.
  - `JournexRepository.kt`: Removed `getAllIncidentsFlow()` fallback when `userId <= 0` (now emits `emptyList()`); `addEncryptedIncident()` throws `IllegalStateException` if unauthenticated instead of inserting `userId = 0`; `clearIncidentLogs()` is a no-op when unauthenticated instead of wiping every user's journal.
  - `AuthRepository.kt`: `clearUserScopedCache()` now clears all 10 cached non-journal user-scoped tables on logout and account switching (`safety_profile`, `trusted_contacts`, `journey_records`, `active_journeys`, `checkin_records`, `journey_locations`, `safety_events`, `risk_analyses`, `emergency_alert_dispatches`, `emergency_events`), while preserving per-user encrypted `incident_journal` rows strictly partitioned by `userId`.
  - Static check confirmed **0 remaining `userId = 0` / `OR userId` queries** in `android/app/src/main/java`.
  - Added `DataIsolationTest.kt` (**3 tests**).

- **Priority 2 – Backend Security Hardening:**
  - `config.py`: Removed wildcard `"*"` CORS default from `BaseConfig` (empty list unless configured). `DevelopmentConfig` sets explicit local dev origins; `ProductionConfig` requires explicit `CORS_ORIGINS` and persistent `RATELIMIT_STORAGE_URI` (no `memory://` fallback). Added `APP_TIMEZONE` (default `"Asia/Kolkata"`).
  - `__init__.py`: `create_app("production")` fails fast if `DATABASE_URL` is missing, `SECRET_KEY`/`JWT_SECRET_KEY` use dev defaults, `CORS_ORIGINS` is empty or contains `"*"`, or `RATELIMIT_STORAGE_URI` is empty/`memory://`. Removed `"*"` fallback from `cors.init_app()`.
  - `requirements.txt`: Added `redis>=5.0.0` (shared production rate-limit store) and `tzdata>=2024.1` (IANA timezone DB).
  - `password_reset_service.py`: Checks SMS provider configuration (`503`) before user lookup, and returns a generic `200` response (no OTP row created, no SMS sent) for unregistered, inactive, or role-mismatched numbers to prevent account/role enumeration. Updated the 3 assertions in `test_password_reset.py` to enforce the stronger non-enumerating contract.
  - `delay_service.py` & `journeys.py`: Scoped `POST /api/v1/journeys/detect-delayed` strictly to the authenticated user's own `user_id`.
  - `checkins.py`: Upgraded `POST /api/v1/checkins/detect-missed` from `@jwt_required()` to `@role_required("USER")`.
  - Route decorator audit confirmed every user-specific and parent-specific endpoint is protected by `@role_required("USER"|"PARENT")` (with `auth` public endpoints rate-limited and `webhook/msg91` fail-closed with `hmac.compare_digest`).

- **Priority 3 – ML Timezone Correctness:**
  - `predictor.py`: Replaced UTC-hour night detection with timezone-aware conversion via `zoneinfo.ZoneInfo` using `APP_TIMEZONE` (`Asia/Kolkata` by default), with explicit fixed-offset fallback for `UTC`/`Asia/Kolkata` on minimal OS environments lacking `tzdata` (such as Windows Python 3.11, which our test suite caught!) and warning + UTC fallback for unknown timezone names. Added `reference_time` and `tz_name` parameters to `extract_features()` and `predict()`.
  - Added `test_production_hardening.py` (**17 tests**, covering CORS, Redis rate-limit guard, user-scoped delay sweep, parent RBAC on `detect-missed`, invalid timezone fallback, and 12 UTC/`Asia/Kolkata` midnight-boundary test cases).

- **Priority 4 – Android Release Readiness:**
  - `proguard-rules.pro`: Added R8/ProGuard keep rules for Room entities/DAOs, Retrofit/OkHttp annotations, Gson models (`data.remote.model.**`), `data.security.**`, and `org.osmdroid.**`.
  - `build.gradle.kts`: Enabled `isMinifyEnabled = true` and `isShrinkResources = true` for `release`, and added optional externalized release signing via gitignored `local.properties` or environment variables (`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) — zero hardcoded credentials. Release signing applies only when all 4 properties and keystore file exist.

### Round 2 — Critical Fixes *(retained & re-verified)*
- **Route deviation (`deviation_service.py` + 6 tests in `test_deviation.py`):** 300m corridor threshold, strict `0 < accuracy <= 50.0m`, 1 valid GPS fix (`DEFAULT_MIN_CONSECUTIVE_FIXES = 1`), rejects invalid/non-finite/stale (`> 15 min`)/future (`> 60s`) fixes, single-alert deduplication across `ACTIVE`/`ACKNOWLEDGED`, auto-resolution on valid return within 300m corridor.
- **Android Keystore JWT encryption (`TokenCipher.kt`, `SessionManager.kt`, `RetrofitClient.kt` + 9 tests in `SessionManagerEncryptionTest.kt`):** Dedicated key alias `JournexSessionTokenKey` (AES-256-GCM, fail-closed), zero plaintext JWT storage, safe legacy plaintext migration/invalidation, safe handling of corrupted ciphertext and key failures, zero token logging.

### Round 1 — Initial Audit Fixes *(retained & re-verified)*
- Removed hardcoded `"journex_webhook_secret_key"` fallback in `emergency_service.py` (fail-closed + `hmac.compare_digest`) and guarded mock retry timestamps.
- Clamped `page >= 1` and `1 <= per_page <= 50` in `parent.py`.
- Fixed `predictor.py` `0.0°` coordinate truthiness check (`is not None`).
- Fixed `EmergencyRepository.syncPendingEmergencies()` to retry `FAILED` SOS events (persisting dispatches) and sync offline `CANCELLED` events.
- Fixed `RetrofitClient.tokenAuthenticator` to clear session only on `401`/`403` (not transient `5xx`).
- Excluded `database` domain alongside `sharedpref` in `backup_rules.xml` and `data_extraction_rules.xml`.
- Aligned `JourneySetupScreen.kt` corridor caption with live backend behavior (`300m threshold, 1 valid GPS fix (accuracy ≤ 50m)`).

---

## 2. Backup Locations

All modified files were backed up prior to editing (no `.env`, local database, `local.properties`, or pre-existing backups were overwritten):
- Round 1: `C:\Users\ELCOT\.gemini\antigravity\brain\99445f29-6a80-48d7-903e-0e9f33a5ab38\scratch\audit_backups\`
- Round 2: `C:\Users\ELCOT\.gemini\antigravity\brain\99445f29-6a80-48d7-903e-0e9f33a5ab38\scratch\audit_backups_round2\`
- Round 3: `C:\Users\ELCOT\.gemini\antigravity\brain\99445f29-6a80-48d7-903e-0e9f33a5ab38\scratch\audit_backups_round3\`

---

## 3. Actual Test & Build Results

### Backend Pytest Suite
- **Command:** `backend\.venv\Scripts\pytest.exe backend\tests -v --tb=short`
- **Result:** **`170 passed, 2 warnings in 47.91s` (Exit code 0)**
- **Warnings:** 2 SQLAlchemy `LegacyAPIWarning` notices for `Journey.query.get(...)` in `test_deviation.py` (non-blocking).
- **SMS safety:** Zero real emergency SMS sent during automated tests (`MockAlertProvider` / mocked HTTP).

### Android Unit Test Suite & Debug APK Build
- **Command:** `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`
- **Result:** **`BUILD SUCCESSFUL in 52s` (Exit code 0)**
- **Total Android Unit Tests:** **`84 / 84` passed across 14 suites (`0` failures, `0` errors, `0` skipped)**

| Test Suite | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| `CheckInTrackingTest` | 6 | 0 | 0 | 0 |
| `DashboardViewModelTest` | 6 | 0 | 0 | 0 |
| `DataIsolationTest` *(new)* | 3 | 0 | 0 | 0 |
| `DestinationPickerViewModelTest` | 9 | 0 | 0 | 0 |
| `EmergencySosTest` | 9 | 0 | 0 | 0 |
| `GpsTrackingTest` | 6 | 0 | 0 | 0 |
| `JournalEncryptionTest` | 3 | 0 | 0 | 0 |
| `JourneyIntegrationModelsTest` | 3 | 0 | 0 | 0 |
| `PasswordResetTest` | 7 | 0 | 0 | 0 |
| `PermissionUtilsTest` | 1 | 0 | 0 | 0 |
| `RiskAnalysisTest` | 6 | 0 | 0 | 0 |
| `RoleBasedAuthTest` | 9 | 0 | 0 | 0 |
| `RouteDeviationTest` | 5 | 0 | 0 | 0 |
| `SessionManagerEncryptionTest` | 9 | 0 | 0 | 0 |

### Debug APK Output
- **Path:** `C:\Users\ELCOT\.gemini\antigravity-ide\scratch\JOURNEX\android\app\build\outputs\apk\debug\app-debug.apk`
- **Size:** `32,061,033` bytes (~30.6 MB)

### Release Build Status
- **Signed release APK (`assembleRelease`):** **Not built** because release signing credentials (`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) are intentionally not provisioned in the local environment.

---

## 4. Remaining External / Hardware Validations Pending

1. **Physical device verification (`10BG2E010L007AJ`):** Device is currently listed as **`unauthorized`** in `adb devices -l`. After authorizing USB debugging on the device, verify:
   - Real `AndroidKeyStore` hardware key creation, encrypt/decrypt on login & token refresh, legacy plaintext token migration, and app-restart session restoration.
   - Foreground GPS tracking under Doze/screen-off, check-in alarms, offline-to-online sync, and OSM Nominatim / tiles / OSRM network behavior.
2. **Signed release build & R8 smoke test:** Provision production keystore externally, run `assembleRelease`, and smoke-test all Compose/Room/Retrofit/Gson/osmdroid/Keystore flows on the minified APK.
3. **Production backend infrastructure:** Deploy Flask behind HTTPS (Gunicorn) with PostgreSQL, Redis (`RATELIMIT_STORAGE_URI=redis://...`), explicit `CORS_ORIGINS`, strong `SECRET_KEY`, `JWT_SECRET_KEY`, `MSG91_WEBHOOK_SECRET`, and `APP_TIMEZONE` (`tzdata` installed).
4. **Live MSG91 DLT SMS & webhook receipt testing:** Requires authorized DLT credentials and explicit permission.
5. **OSM public-service replacement:** Replace public Nominatim / OSM `MAPNIK` / OSRM demo servers with self-hosted or SLA-backed equivalents before serving production traffic.
6. **ML model recalibration:** Current `risk_model.joblib` was trained on synthetic data (`dataset_generator.py`); validate against real pilot telemetry before relying on risk scores operationally.

---

## 5. Final Deployment Readiness Verdict

**Code-Level Security & Automated Test Verdict: PASS (`170/170` backend, `94/94` Android across 15 suites, `app-debug.apk` built & installed on Vivo V2513).**  
**Production Launch Verdict: Pending Interactive Device Walkthrough & Production Infrastructure Deployment** (see items below).

---

## 6. Round 4 – GPS Permission Flow & OpenStreetMap Nominatim Search Hardening

**Date:** 2026-12-27  
**Backups:** `C:\Users\ELCOT\.gemini\antigravity\brain\99445f29-6a80-48d7-903e-0e9f33a5ab38\scratch\audit_backups_round4\`

### Root Causes Identified
1. **GPS Permission Flow (`JourneySetupScreen.kt`, `PermissionUtils.kt`):**
   - Never checked `RealLocationManager.isLocationEnabled(context)` on screen open and never provided an **Enable Location** button (`Settings.ACTION_LOCATION_SOURCE_SETTINGS`).
   - Silently remained in `"Pending GPS"` when permission was missing instead of prompting/explaining.
   - Did not distinguish **denied** (retryable) vs **permanently denied** (**Open App Settings** via `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`).
   - Did not distinguish **Approximate (`ACCESS_COARSE_LOCATION` only)** vs **Precise (`ACCESS_FINE_LOCATION`)** permissions or adjust `FusedLocationProviderClient` priority accordingly.
   - Did not auto-refresh GPS on `ON_RESUME` when returning from Android Settings.
   - Did not offer a separate post-foreground `ACCESS_BACKGROUND_LOCATION` request per Android 10+/11+ policy.
   - Silently reset the locating indicator when `getCurrentLocation` returned `null` or threw.
2. **Nominatim Search (`OsmGeocodingRepository.kt`, `DestinationPickerSheet.kt`):**
   - Collapsed offline, timeout (`SocketTimeoutException`), DNS (`UnknownHostException`), and connection errors into a single generic message without pre-flight connectivity checking.
   - `parseNominatimSearchResponse()` silently returned `emptyList()` if Nominatim returned an error JSON object (`{"error": ...}`) instead of an array.
   - `PlaceSuggestionRow` did not display coordinates (`lat, lng`) alongside place name and full address.

### Fixes Applied
- `PermissionUtils.kt`: Added `hasPreciseLocationPermission()`, `hasCoarseLocationPermission()`, `hasApproximateOnlyLocationPermission()`, `hasBackgroundLocationPermission()`, `shouldShowLocationRationale()`, `isNetworkConnected()`, `openLocationSettings()`, and `openAppSettings()`.
- `JourneySetupViewModel.kt`: Added `GpsStatus` state machine (`CHECKING`, `READY_PRECISE`, `READY_APPROXIMATE`, `LOCATING`, `GPS_DISABLED`, `PERMISSION_REQUIRED`, `PERMISSION_DENIED`, `PERMISSION_PERMANENTLY_DENIED`, `LOCATION_UNAVAILABLE`), `evaluateLocationEnvironment()`, `onLocationPermissionResult()`, `onBackgroundPermissionResult()`, `onReturnedFromSettings()`, `onOriginFetchFailed()`, and per-query `500ms` double-submit debounce (does not block edited queries).
- `JourneySetupScreen.kt`: Checks GPS hardware and permissions on open; shows actionable cards with **Enable Location**, **Allow Location**, **Open App Settings**, **Enable Precise**, and **Retry GPS**; auto-refreshes on `Lifecycle.Event.ON_RESUME` after returning from Settings; presents a separate post-foreground background-location prompt (`ACCESS_BACKGROUND_LOCATION`); uses `PRIORITY_HIGH_ACCURACY` for precise and `PRIORITY_BALANCED_POWER_ACCURACY` for approximate-only; handles `SecurityException` and null location safely.
- `OsmGeocodingRepository.kt` & `JournexApp.kt`: Wired `isNetworkAvailable = { PermissionUtils.isNetworkConnected(this) }`; added separate handling for offline, `SocketTimeoutException`, `UnknownHostException`, `ConnectException`, HTTP `429`/`403`/`5xx`, and `parseNominatimSearchResponseStrict()` (fails loudly on error objects/malformed JSON — never fabricates results or silently returns `emptyList()`).
- `DestinationPickerSheet.kt`: Displays **place name**, **full address**, **coordinates** (`%.5f, %.5f`), and optional distance on every suggestion row while preserving the `"Search Destination"` heading.
- Added **`GpsPermissionAndSearchTest.kt`** (**10 new tests** covering precise granted, denied, permanently denied, GPS disabled, returning from Settings auto-refresh, approximate-only permission, multi-result search + selection, empty results, offline/timeout/error JSON handling, and strict parsing).

### Verification Results (Round 4)
- **Android unit tests:** **`94 / 94` passed across 15 suites** (`0` failures, `0` errors, `0` skipped; `GpsPermissionAndSearchTest`: 10/10 passed).
- **Debug APK:** `BUILD SUCCESSFUL in 36s` — `android\app\build\outputs\apk\debug\app-debug.apk` (`32,061,033` bytes).
- **Physical Device — Vivo V2513 (`10BG2E010L007AJ`, Android 16 / API 36):**
  - `adb install -r` → **`Success`**
  - Launched `com.journex.safety/.MainActivity` → **`pid 5046`**, `topResumedActivity` confirmed, **0 crashes** in `logcat`.
  - Verified runtime permissions on device: `INTERNET: granted=true`, `ACCESS_NETWORK_STATE: granted=true`, `ACCESS_FINE_LOCATION: granted=true`, `ACCESS_COARSE_LOCATION: granted=true`, `ACCESS_BACKGROUND_LOCATION: granted=false` (ready for separate prompt after foreground).
- **Live Nominatim API Verification (with identifying `User-Agent` & `1.2s` spacing):**
  - `'PSG Hospital Coimbatore'` → **2 results** (`PSG Hospital [11.0187516, 77.0070134]`, `krishnammaal college [11.0246707, 77.0076487]`).
  - `'Gandhipuram Bus Stand Coimbatore'` → **5 results** (e.g. `Mini Garden in Gandhipuram Bus stand`, `Coimbatore Gandhipuram Mofussil Bus Stand`).
  - `'Coimbatore Junction Railway Station'` → **1 result** (`Coimbatore Junction [10.9975682, 76.9663657]`).
- **Pending Manual On-Device Interactive Walkthrough:** Toggling GPS off/on in Quick Settings, testing the interactive permission-revocation/rationale/App Settings loop, typing queries directly inside the Destination Picker UI on the Vivo V2513, selecting a result, and pinning on the OSM map. *(Not automated here to avoid clearing the user's app login session or revoking permissions.)*

---

## 7. Round 5 – Native Background Location Permission Flow (Inline Banner Removed)

**Date:** 2026-12-27  
**Backups:** `C:\Users\ELCOT\.gemini\antigravity\brain\99445f29-6a80-48d7-903e-0e9f33a5ab38\scratch\audit_backups_round5\`

### Changes Applied
- **`JourneySetupScreen.kt`:** Removed the permanent inline background-location banner (`"Allow background location so journey safety tracking stays active when screen is locked."`). Replaced it with two Material 3 `AlertDialog` modals shown only when required:
  - **Background Location Rationale Dialog (`Continue` / `Cancel`):** Triggered only when starting a journey after foreground location is granted, GPS is ON, destination is valid, background permission is missing, and the user has not already dismissed/denied it. On **Android 10 (API 29)**, `Continue` launches the native `ACCESS_BACKGROUND_LOCATION` runtime dialog via `ActivityResultContracts.RequestPermission()`. On **Android 11+ (API 30+, incl. Android 16)**, `Continue` opens Android App Settings (`Settings.ACTION_APPLICATION_DETAILS_SETTINGS`). `Cancel` suppresses repeated prompting.
  - **Permanently Denied Foreground Dialog (`Open Settings` / `Cancel`):** Shown when foreground location permission is permanently denied.
- **`PermissionUtils.kt`:** Added `BackgroundPermissionStrategy` (`NOT_REQUIRED` < API 29, `NATIVE_DIALOG` == API 29, `SETTINGS_RATIONALE` >= API 30), `backgroundPermissionStrategy(sdkInt)`, and `hasRequiredTrackingPermissions()`.
- **`JourneySetupViewModel.kt`:** Added `showBackgroundRationaleDialog`, `showOpenSettingsDialog`, `hasPromptedOrDismissedBackground`, `backgroundPermissionDenied`, `shouldPromptForBackgroundLocation()`, `openBackgroundRationaleDialog()`, `confirmBackgroundRationaleDialog()`, `dismissBackgroundRationaleDialog()`, and `dismissOpenSettingsDialog()`. Updated `onReturnedFromSettings()` to auto-recheck both foreground and background permissions and clear denial/dialog states when granted in Settings.
- **`JourneyTrackingService.kt`:** Added fail-safe permission guard in `startTracking()` so location tracking never starts without runtime location permission (`stopSelf()` without crashing).
- **`GpsPermissionAndSearchTest.kt`:** Added 4 new tests covering Android 9/10/11+/14/16 permission strategies, foreground-before-background enforcement, Android 10 native vs. Android 11+ Settings routing, no-repeat after Cancel/denial, `ON_RESUME` recheck clearing denial, and permanently-denied Settings dialog flow.

### Verification Results (Round 5)
- **Inline banner removal:** Static scan confirmed **0 occurrences** of the removed banner string anywhere in `android/app/src/main/java`.
- **Android unit tests:** **`98 / 98` passed across 15 suites** (`GpsPermissionAndSearchTest`: 14/14 passed; `0` failures, `0` errors, `0` skipped).
- **Debug APK:** `BUILD SUCCESSFUL in 1m 32s` — `android\app\build\outputs\apk\debug\app-debug.apk` (`32,061,033` bytes).
- **Vivo V2513 (`10BG2E010L007AJ`, Android 16 / API 36):**
  - `adb install -r` → **`Success`**
  - Launched `com.journex.safety/.MainActivity` → **`PID: 11656`**, `topResumedActivity` confirmed, **0 crashes** in `AndroidRuntime:E` logcat.
- **Pending Manual UI Confirmation:** Tapping **Start Journey Monitoring** on the Vivo V2513 (with `ACCESS_BACKGROUND_LOCATION=false`) to visually confirm the rationale dialog (`Continue` → Settings → **"Allow all the time"** → return auto-recheck) and confirming **Cancel** does not re-prompt; Android 10 (API 29) native dialog behavior was verified via unit tests only (no physical Android 10 device attached).

---

## 8. Round 6 – India-Wide Destination Search (`countrycodes=in`, Unbiased National Ranking & Caching)

**Date:** 2026-12-27  
**Backups:** `C:\Users\ELCOT\.gemini\antigravity\brain\99445f29-6a80-48d7-903e-0e9f33a5ab38\scratch\audit_backups_round6\`

### Root Causes Identified
1. **Missing `countrycodes=in` filter:** Nominatim requests were worldwide, allowing non-India matches for common place names (e.g., `"MG Road"`, `"Marina Beach"`).
2. **Local GPS `viewbox` bias:** Passing a `±0.25°` (~28 km) `viewbox` around the user's current GPS skewed national searches toward nearby streets/shops instead of ranking across all Indian states and union territories.
3. **Stale previous results during new search:** `submitSearch()` did not immediately clear previous `suggestions`, nor guard against out-of-order responses from rapid successive searches.
4. **No response caching & error/empty overlap:** Repeat identical queries hit Nominatim unnecessarily, and `.onFailure` previously set `hasSearched = true`.

### Fixes Applied
- **`OsmGeocodingRepository.kt`:**
  - Added `buildIndiaSearchUrl()` restricting every search strictly to **`countrycodes=in`** with `format=jsonv2`, `addressdetails=1`, `limit=10`, full URL encoding via OkHttp `HttpUrl.Builder`, `Accept-Language: en-IN,en;q=0.9`, and **zero local `viewbox`/GPS/Coimbatore bias**.
  - Kept GPS coordinates strictly independent of search (used only client-side AFTER results return to compute optional display distance labels).
  - Added defensive `address.country_code == "in"` filtering in `parseNominatimSearchResponse()`.
  - Added bounded LRU in-memory cache (`30` entries, `5 min` TTL, successful responses only — errors are never cached) alongside serialized `1100ms` rate limiting.
- **`JourneySetupViewModel.kt`:** Clears previous `suggestions` and sets `hasSearched = false` immediately when starting a new search; tracks `activeSearchRequestId` so stale out-of-order responses from rapid successive searches are ignored; keeps `hasSearched = false` on `.onFailure` so API/network errors never render as empty-results UI.
- **`DestinationPickerSheet.kt`:** Updated hint examples to reflect India-wide search while keeping the `"Search Destination"` heading and per-row place name, full address, coordinates, and distance.
- **`GpsPermissionAndSearchTest.kt`:** Added 5 regression tests covering `countrycodes=in` URL encoding with no `viewbox`, non-India `country_code` filtering, in-memory cache hit & non-caching of errors (via real OkHttp interceptor), rapid out-of-order search handling with null GPS, and `hasSearched = false` on API failure.

### Live India-Wide Nominatim Verification (`countrycodes=in`, no `viewbox`, `1.2s` spacing)

| Query | Hits | Top Result | Coordinates | `country_code` |
|---|---:|---|---|---|
| `Gandhipuram, Coimbatore` | 1 | Gandhipuram | `11.0182714, 76.9677744` | `in` |
| `Chennai Central Railway Station` | 1 | Chennai Central Railway Station | `13.0825901, 80.2763077` | `in` |
| `Marina Beach, Chennai` | 1 | Marina Beach | `13.0532752, 80.2833106` | `in` |
| `Meenakshi Amman Temple, Madurai` | 1 | Meenakshi Amman Temple | `9.9195433, 78.1188334` | `in` |
| `Bengaluru Airport` | 1 | Bengaluru Airport Bus Depot | `13.2016627, 77.6961206` | `in` |
| `MG Road, Kochi` | 2 | Kochi Metro Rail | `9.9826621, 76.2826314` | `in` |
| `Hyderabad` | 2 | Hyderabad | `17.3605890, 78.4740613` | `in` |
| `Mumbai, Maharashtra` | 1 | Mumbai | `19.0549990, 72.8692035` | `in` |
| `India Gate, Delhi` | 1 | India Gate | `28.6129332, 77.2294928` | `in` |
| `Kolkata, West Bengal` | 2 | Kolkata | `22.5726459, 88.3638953` | `in` |
| `Jaipur, Rajasthan` | 2 | Jaipur | `26.9154576, 75.8189817` | `in` |
| `Tirupati Temple, Andhra Pradesh` | 5 | Sri Venkateshwara Swamy Temple, Tirumala | `13.6827049, 79.3469910` | `in` |
| `MG Road` *(national, no city)* | 8 | Mahatma Gandhi Road (Bengaluru, Mumbai, Kolkata) | `12.9755264, 77.6067902` | `in` |
| `Apollo Hospital` *(national, no city)* | 8 | Apollo Hospital (multiple Indian locations) | `13.0632248, 80.2515817` | `in` |
| `Hope College, Coimbatore` | 1 | hope college | `11.0257673, 77.0166097` | `in` |
| `Hopes Hospital, Coimbatore` | 0 | *(Genuine no-results: OSM indexes locality as `Hope College`, not `Hopes`)* | — | — |

### Build, Test & Vivo V2513 Results (Round 6)
- **Android unit tests:** **`103 / 103` passed across 15 suites** (`GpsPermissionAndSearchTest`: 19/19 passed; `0` failures, `0` errors, `0` skipped).
- **Debug APK:** `BUILD SUCCESSFUL in 1m 2s` — `android\app\build\outputs\apk\debug\app-debug.apk` (`32,061,033` bytes).
- **Vivo V2513 (`10BG2E010L007AJ`, Android 16 / API 36):**
  - `adb install -r` → **`Success`**
  - Launched `com.journex.safety/.MainActivity` → **`PID: 32198`**, `topResumedActivity` confirmed, **0 crashes** in `AndroidRuntime:E` logcat.
- **Note / Limitation:** OpenStreetMap Nominatim returns only places mapped under matching names in OSM (e.g., `"Hope College, Coimbatore"` matches, whereas `"Hopes Hospital, Coimbatore"` is absent in OSM and correctly shows the genuine no-results state rather than fabricated coordinates; users can use manual OpenStreetMap pin selection for unmapped small clinics/shops). Interactive on-screen typing inside the Destination Picker UI on the Vivo V2513 remains for manual visual verification (not automated to preserve your active login session).

---

## 9. Reliable India-Wide Address Search & Multi-Provider Fallback (Round 7)

**Backups:** Saved to `audit_backups_round7/` before editing (`PlaceModels.kt`, `OsmGeocodingRepository.kt`, `JourneySetupViewModel.kt`, `DestinationPickerSheet.kt`, `JourneySetupScreen.kt`, `JournexApp.kt`, `build.gradle.kts`, `GpsPermissionAndSearchTest.kt`, `DestinationPickerViewModelTest.kt`, `JOURNEX_FINAL_AUDIT_REPORT.md`).

### Provider Architecture & Key Requirements

| Priority | Provider | API Key Required? | Active in Current Build? | India-Only Filter | Best For |
|---:|---|---|---|---|---|
| 1 (Primary) | **OpenStreetMap Nominatim** | No | **Yes** | `countrycodes=in` + client `country_code == "in"` | Exact landmarks, streets, PIN codes, shops, towns, villages |
| 2 (Fallback) | **Photon by Komoot (OSM)** | No | **Yes** | `bbox=68.0,6.4,97.6,37.6` + client `countrycode == "IN"` & India bounds | Fuzzy, partial, typo, and area-alias queries when Nominatim returns 0–2 hits or fails |
| 3 (Optional) | **Google Maps Geocoding API** | **Yes** (`GOOGLE_GEOCODING_API_KEY`, billing required) | **No** (no key configured) | `components=country:IN` + `region=in` + client country check | Hyperlocal residential buildings, flat/house numbers, unmapped small shops |
| 4 (Manual) | **OpenStreetMap Interactive Pin (`osmdroid`)** | No | **Yes** | Exact pinned coordinates preserved | Any unmapped address when automated providers return 0 matches |

*No API keys or secrets are hardcoded or committed.* `build.gradle.kts` reads `GOOGLE_GEOCODING_API_KEY` only from gitignored `android/local.properties` or environment variables; when absent, Google Geocoding is never called.

### Changes Applied
- **New:** `android/app/src/main/java/com/journex/safety/data/repository/IndianAddressQueryHelper.kt`
  - Bounded query-candidate generator (`MAX_FALLBACK_CANDIDATES = 4`): original query → normalized query (abbreviation expansion such as `Rd`, `St`, `Hosp`, `Ngr`, `Clg`, `Apt`, `Bldg`, `Jn`, plus spaced Indian PIN code fixing like `641 004` → `641004`) → conservative alternate-spelling variants (`Banglore`→`Bengaluru`, `Coimbator`→`Coimbatore`, `Madras`→`Chennai`, `Bombay`→`Mumbai`, `Cochin`→`Kochi`, `Hopes`→`Hope College`, `Airpot`→`Airport`, `Staton`→`Station`, etc.) → leading door/flat/unit prefix stripping for residential addresses + locality/PIN fallback.
  - India bounding-box guard (`6.4..37.6`, `68.0..97.6`) and proximity/name deduplication across providers (`150m` same name / `25m` same point).
- **`PlaceModels.kt`:** Added `provider: String` to `PlaceSuggestion` & `SelectedDestination`, plus `DestinationSource.PHOTON` and `DestinationSource.GOOGLE_GEOCODING`.
- **`OsmGeocodingRepository.kt`:** Added multi-provider fallback pipeline (Nominatim → Photon → optional key-gated Google Geocoding → remaining Photon locality/PIN candidates), strict Gson parsing for all three providers, truthful error handling (returns `Result.failure` only when all attempted providers fail; never masks errors as empty results; never leaks API keys), and preserves `1100ms` Nominatim throttling + LRU cache.
- **`JourneySetupViewModel.kt`:** Maps selected suggestion's provider to `DestinationSource` and retains `provider` on `SelectedDestination`. GPS origin remains completely independent of destination search.
- **`DestinationPickerSheet.kt`:** Displays **provider badge** alongside **full address**, **coordinates**, and optional **distance** on every suggestion row; keeps `"Search Destination"` heading with no subtitle; adds an explicit **"Select on OpenStreetMap"** button inside the genuine no-results view; updates attribution footer to `© OpenStreetMap contributors • Nominatim & Photon (India)`.
- **`JourneySetupScreen.kt`:** Displays the actual provider name on `SelectedDestinationCard` (`Selected Destination • <provider>` / `Pinned Map Destination (OSM)`). No permanent inline background-location banner.
- **`build.gradle.kts` & `JournexApp.kt`:** Added optional externalized `BuildConfig.GOOGLE_GEOCODING_API_KEY` (empty string when unconfigured).
- **Tests:**
  - Updated `GpsPermissionAndSearchTest.kt` interceptor to validate provider-specific India filters (`countrycodes=in` for Nominatim, `bbox` for Photon) and non-caching on full failure.
  - Added **`ReliableIndiaAddressSearchTest.kt`** (10 tests): normalization/abbreviations/PIN codes, alternate spellings, residential door-number stripping, Photon India-only parsing, Google India-only parsing, Nominatim 0-hit → Photon fallback, Nominatim timeout → Photon fallback + all-fail returns failure, optional key-gated Google Geocoding & no key leak, cross-provider deduplication, and provider persistence + manual map pin coordinate override.

### Live India-Wide Fallback Verification (`Nominatim + Photon`, no paid API key)

| Category | Query | Live Result | Provider |
|---|---|---|---|
| Hospital (area alias) | `Hopes Hospital, Coimbatore` | **5 hits** — Coimbatore Medical College Hospital, Arts College Road, Coimbatore, TN `641002` | **Photon (OSM)** *(Nominatim: 0)* |
| Residential (door + PIN) | `Flat 3B, No. 12, Avinashi Road, Peelamedu, Coimbatore 641004` | **1 hit** — Avinashi Road, Peelamedu, Coimbatore | **Nominatim (OSM)** *(door-prefix stripped)* |
| Apartment / Building | `Prestige Lakeside Habitat, Bengaluru` | **1 Nom + 1 Pho** — Prestige Lakeside Habitat, Varthur, Bengaluru | **Nominatim + Photon** |
| Street | `100 Feet Road, Gandhipuram, Coimbatore` | **1 Nom + 3 Pho** — Gandhipuram / 100 Feet Road, Ward 52, Coimbatore `641001` | **Nominatim + Photon** |
| Shop / Retail | `Saravana Stores, T Nagar, Chennai` | **2 Nom + 2 Pho** — Saravana Stores, Madley Road, T Nagar, Chennai | **Nominatim + Photon** |
| PIN Code (TN) | `641004` | **1 Nom + 1 Pho** — Ward 38, Coimbatore | **Nominatim + Photon** |
| PIN Code (DL) | `110001` | **1 Nom + 1 Pho** — New Delhi, Delhi | **Nominatim + Photon** |
| Small Town (TN) | `Alangulam, Tenkasi` | **2 Nom + 5 Pho** — Alangulam, Tenkasi, Tamil Nadu | **Nominatim + Photon** |
| Small Village (MH) | `Ralegan Siddhi, Maharashtra` | **1 Nom + 3 Pho** — Ralegan Siddhi, Parner, Ahilyanagar District, MH | **Nominatim + Photon** |
| Misspelled (KA) | `Banglore Airpot` | **1 Nom + 3 Pho** — Bengaluru Airport Bus Depot / Kempegowda Airport | **Nominatim + Photon** *(alt-spelling)* |
| Misspelled (TN) | `Coimbator Railway Staton` | **1 Nom + 3 Pho** — Coimbatore Railway Station, State Bank Road | **Nominatim + Photon** *(alt-spelling)* |
| Partial Address (KL) | `MG Rd Kochi` | **2 Nom + 5 Pho** — Kochi Metro Rail, Mahatma Gandhi Road, Ernakulam | **Nominatim + Photon** |
| Unmapped hyperlocal *(control)* | `Sri Murugan Provision Store, Lane 99, XYZ Nagar, Madurai` | **0 matches** *(truthfully triggers manual map-pin fallback)* | None (no fabrication) |

### Final Build, Unit Test & Device Results (Round 7)
- **Android unit tests (`:app:testDebugUnitTest`):** **`111 / 111` passed across `16` suites** (`0` failures, `0` errors, `0` skipped), including `ReliableIndiaAddressSearchTest` (`10/10`) and `GpsPermissionAndSearchTest` (`19/19`).
- **Debug APK (`:app:assembleDebug`):** `BUILD SUCCESSFUL` — `android\app\build\outputs\apk\debug\app-debug.apk` (`32,061,033` bytes).
- **Vivo V2513 (`10BG2E010L007AJ`, Android 16 / API 36):**
  - `adb install -r` → **`Success`**
  - Cold launch `com.journex.safety/.MainActivity` → `Status: ok`, `TotalTime: 2184ms`, **`PID=9497`**, **0 crashes** in `AndroidRuntime:E` logcat.
- **Honest Coverage & Production Readiness Note:** Not every unmapped hyperlocal Indian shop, flat number, or private lane exists in OpenStreetMap/Photon. For maximum Indian residential/street coverage in production, configure a billed `GOOGLE_GEOCODING_API_KEY` externally (or deploy self-hosted Nominatim/Photon). Manual interactive OpenStreetMap pin selection remains available for exact coordinates whenever automated providers return no match. Public Nominatim/Photon/OSRM demo servers are subject to fair-use rate limits and should not be relied upon for high-volume production traffic without dedicated hosting or an SLA-backed provider. Interactive on-screen typing inside the Destination Picker UI on the Vivo V2513 remains for manual visual verification (not automated to preserve your active login session).

---

## 10. Automatic Dynamic ETA Calculation (Round 8)

**Backups:** Saved to `audit_backups_round8/` before editing (`PlaceModels.kt`, `OsmGeocodingRepository.kt`, `JourneySetupViewModel.kt`, `DestinationPickerSheet.kt`, `JourneySetupScreen.kt`, `ActiveJourneyScreen.kt`, `DestinationPickerViewModelTest.kt`, `JOURNEX_FINAL_AUDIT_REPORT.md`).

### Live OSRM Travel Profile Capability Audit
Probed `https://router.project-osrm.org/route/v1/{profile}/76.9558,11.0168;77.0028,11.0247?alternatives=true`:
- `driving`: `5625.2m`, `366.8s` (`55.2 km/h`)
- `foot`: `5625.2m`, `366.8s` (`55.2 km/h` — **identical car graph**)
- `cycling`: `5625.2m`, `366.8s` (`55.2 km/h` — **identical car graph**)

**Result:** Public OSRM demo does **not** supply live traffic, bus timetables, rail schedules, or distinct walking speeds. All modes are transparently mapped and labeled accordingly:

| Mode | Routing Support | ETA Calculation | Honest UI Label |
|---|---|---|---|
| `Auto / Cab` | `OSRM_DRIVING` | OSRM driving duration | Estimate without live traffic (OSRM driving profile) |
| `Personal Car` | `OSRM_DRIVING` | OSRM driving duration | Estimate without live traffic (OSRM driving profile) |
| `Bus` | `OSRM_ROAD_ESTIMATE` | OSRM driving duration | Road estimate without live traffic or bus stops |
| `Walk` | `OSRM_DISTANCE_WALK_ESTIMATE` | Real OSRM road distance ÷ `4.8 km/h` | Walk estimate from road distance (~4.8 km/h; no live traffic or dedicated foot profile on public OSRM) |
| `Train` | `UNSUPPORTED` | **None** (`null`, never fabricated) | Live rail ETA unavailable — set expected arrival time manually |

### Changes Applied
- **New Domain Layer:** `android/app/src/main/java/com/journex/safety/domain/EtaCalculator.kt`
  - Computes `ETA = currentDeviceTime + estimatedTravelDuration` using `java.time.Instant` and device local `ZoneId` (injectable for deterministic timezone & midnight rollover tests).
  - Handles midnight rollover (`+1 day` / `+N days`), duration formatting (`35 min`, `1 hr`, `1 hr 15 min`), distance formatting (`m` / `km`), and countdown consistency (`remainingMinutes(arrivalTimeMs, nowMs)`).
- **Multi-Route OSRM Support:** `PlaceModels.kt` & `OsmGeocodingRepository.kt`
  - Added `alternatives=true` to OSRM requests and `parseOsrmRoutesResponse()` sorted fastest-first with `routeIndex` and leg summary `label`.
  - Added `fetchRouteAlternatives()` on `DestinationLocationDataSource` (backward-compatible default wraps `fetchRoutePreview`).
  - Added explicit `isNetworkAvailable()` pre-check and `SocketTimeoutException` error message for route failures.
- **ViewModel Dynamic ETA Logic:** `JourneySetupViewModel.kt`
  - Added injectable `clockMillis` and `zoneIdProvider`.
  - Auto-recalculates route & ETA when destination changes, pickup moves `>= 50m` (ignoring GPS jitter `< 50m`), or transport mode changes.
  - Supports alternative route selection (`selectRouteAlternative(index)`) and recalculates ETA immediately with zero extra API requests.
  - Deduplicates identical in-flight/resolved route requests and discards stale responses via `activeRouteRequestId`.
  - Protects user manual overrides (`isManualEtaOverride = true`): route updates surface `autoEtaSuggestedMinutes` + **"Use Auto ETA"** (`resetToAutoEta()`) instead of silently overwriting the manual choice.
  - `refreshEtaWithCurrentTime()` refreshes arrival time against current device time without extra HTTP requests.
  - `selectedEtaMinutesForSubmit()` supplies the exact submitted integer minutes.
- **Start New Journey UI:** `DestinationPickerSheet.kt` & `JourneySetupScreen.kt`
  - Added interactive route alternative chips (`Fastest`, `Alt 1`, …) showing distance and mode-adjusted duration.
  - Upgraded Step 3 card to show **ARRIVAL** (`7:45 PM`), **DURATION** (`35 min`), **DISTANCE** (`5.6 km`), honest traffic/profile disclaimer, last-updated timestamp, loading state, clear error + **Retry** (no fabricated ETA), and manual override banner with **Use Auto ETA**.
  - Added `LaunchedEffect` 15s clock sync calling `setupViewModel.refreshEtaWithCurrentTime()`.
- **Active Journey Live ETA:** `ActiveJourneyScreen.kt`
  - Observes `ActiveJourneyEntity` destination coordinates from Room.
  - Refreshes live route ETA every **60s** or when moved **`>= 100m`** from the last ETA fix, keeping live countdown (`remainingMinutes`) and displayed arrival time synchronized via a 15s clock ticker.
  - Shows a non-blocking warning + **Retry ETA** on failure while keeping original server-planned arrival visible (never fabricates a live ETA).
- **Tests:** Added **`DynamicEtaCalculationTest.kt`** (`7/7` tests): ETA formula & IST/UTC timezone formatting, midnight rollover (`+1 day`), honest profile handling (`Walk` distance-based / `Bus` / `Train` returns `null`), destination/pickup/jitter/mode/alternative-route/clock-advance recalculation, route error without fabrication + retry recovery, stale response rejection + manual override protection, and `parseOsrmRoutesResponse` sorting.

### Live OSRM Dynamic ETA Verification (`Asia/Kolkata`, `alternatives=true`)

| Route | Mode | Routes Returned | Distance | Duration | Clock → ETA |
|---|---|---:|---:|---:|---|
| Gandhipuram → PSG Hospital | `Auto / Cab` | **2** | `7.0 km` | `10 min` | `7:58 PM` → `8:08 PM` |
| Gandhipuram → Coimbatore Airport | `Personal Car` | 1 | `10.2 km` | `15 min` | `7:58 PM` → `8:12 PM` |
| Gandhipuram → PSG Hospital | `Walk` *(road distance est.)* | **2** | `7.0 km` | `89 min` | `7:58 PM` → `9:26 PM` |
| Chennai Central → Marina Beach | `Auto / Cab` | 1 | `4.2 km` | `6 min` | `7:58 PM` → `8:03 PM` |

### Final Build, Unit Test & Device Results (Round 8)
- **Android unit tests (`:app:testDebugUnitTest`):** **`118 / 118` passed across `17` suites** (`0` failures, `0` errors, `0` skipped), including `DynamicEtaCalculationTest` (`7/7`).
- **Debug APK (`:app:assembleDebug`):** `BUILD SUCCESSFUL in 1m 25s` — `android\app\build\outputs\apk\debug\app-debug.apk` (`32,061,033` bytes).
- **Vivo V2513 (`10BG2E010L007AJ`, Android 16 / API 36):**
  - `adb install -r` → **`Success`**
  - Cold launch `com.journex.safety/.MainActivity` → `Status: ok`, `TotalTime: 2121ms`, **`PID=15826`**, **0 crashes** in `AndroidRuntime:E` logcat.
- **Note on Interactive Device Verification:** Interactive on-screen tapping/switching of destinations, transport modes, and active-journey GPS movement on the Vivo V2513 remains for manual visual verification (not automated to preserve your active login session). Live traffic-aware ETA requires a commercial traffic routing API (e.g., Google Routes API / Mapbox / HERE) if needed in production.

---

## 11. Route Distance, ETA Consistency & Change Button Fixes (Round 9)

**Backups:** Saved to `audit_backups_round9/` before editing (`EtaCalculator.kt`, `JourneySetupViewModel.kt`, `JourneySetupScreen.kt`, `DestinationPickerSheet.kt`, `DynamicEtaCalculationTest.kt`, `JOURNEX_FINAL_AUDIT_REPORT.md`).

### Root Causes Found in Screenshots
1. **Distance mismatch (`3.5 km` vs `1.6 km corridor`):**
   - `JourneySetupViewModel.corridorDistanceKm` computed direct Haversine straight-line distance (`1.56 km` → `1.6 km` for the Peelamedu → GRG Parking coordinates) and `SelectedDestinationCard` mislabeled it as `"1.6 km corridor"` next to the route icon.
   - The ETA card used the authoritative OSRM road route (`3,214.8 m`–`3,500 m` curving along Peelamedu / Vilankurichi Road).
2. **ETA off-by-1-minute clock mismatch (`Updated 8:00 PM` + `6 min` = `8:05 PM`):**
   - `EtaCalculator` used `ceil(durationSeconds / 60.0)` for displayed minutes (`305.5s` → `6 min`) while formatting arrival time from exact seconds (`8:00 + 5m5s` → `8:05 PM`).
3. **Vertical `Change` button wrap (`C/h/a/n/g/e`):**
   - In `SelectedDestinationCard` (`JourneySetupScreen.kt`), the left label `Row` (`"Selected Destination • Nominatim (OSM)"`) had no `Modifier.weight(1f)` and crushed the `Change` `TextButton` into a narrow vertical column.
4. **Stale data risk during route reloads:**
   - `fetchRoutePreview()` set `isLoadingRoutePreview = true` without immediately clearing prior `routePreview` / `etaResult` when pickup or transit mode changed.

*Repository check:* Confirmed no separate `RoutingRepository.kt` exists; all routing lives in `OsmGeocodingRepository.kt`.

### Exact Fixes Applied
- **`EtaCalculator.kt`:**
  - Added `metersToKm(meters) = meters / 1000.0` and standardized `formatDistanceMeters()` to `%.1f km` (one decimal place).
  - Kept `arrivalTimeMs = nowMs + round(effectiveDurationSeconds * 1000.0)` from exact route seconds, and aligned displayed `durationMinutes` with the displayed clock minute difference (`ChronoUnit.MINUTES.between(nowZdt.truncatedTo(MINUTES), arrivalZdt.truncatedTo(MINUTES))`, coerced `>= 1`), eliminating `8:00 PM + 6 min = 8:05 PM`.
- **`JourneySetupViewModel.kt`:**
  - Renamed `corridorDistanceKm` → **`straightLineDistanceKm`** (clearly documented as direct geographic distance, NOT route distance and NOT the `300 m` threshold).
  - Added **`selectedRouteDistanceKm`** sourced strictly from `routePreview.distanceMeters / 1000.0` and **`ROUTE_DEVIATION_THRESHOLD_METERS = 300`**.
  - Immediately clears `routePreview`, `routeAlternatives`, `selectedRouteIndex`, `etaResult`, and `autoEtaSuggestedMinutes` whenever a new route fetch starts (no stale distance/ETA shown while loading).
- **`JourneySetupScreen.kt`:**
  - Calls `setupViewModel.refreshEtaWithCurrentTime()` inside `ON_RESUME`.
  - Fixed `SelectedDestinationCard` header row: left `Row` has `Modifier.weight(1f)` + `padding(end = 8.dp)` with `"Selected Destination"` (`maxLines = 1, Ellipsis`) and provider subtitle below; `Change` `TextButton` uses `wrapContentWidth()`, compact `contentPadding`, and `Text("Change", maxLines = 1, softWrap = false)`.
  - Replaced `"1.6 km corridor"` with separate, unambiguous labels:
    - **`Route: X.X km`** (authoritative OSRM distance; `"Route: …"` while loading, `"Route: —"` when unavailable)
    - **`Straight-line distance: X.X km (direct, not road route)`**
    - **`Route deviation threshold: 300 m (1 valid GPS fix, accuracy ≤ 50 m).`**
- **`DestinationPickerSheet.kt`:**
  - `OsmRoutePreviewCard` uses `EtaCalculator.formatDistanceMeters(routePreview.distanceMeters)` consistently and suppresses old route polyline while `isLoading` is true.
- **`DynamicEtaCalculationTest.kt`:** Added 2 new regression tests (`9/9` total):
  - `testOsrmDistanceConversionAndClockConsistencyRegression`: verifies `3500.0 m = 3.5 km`, `450.0 m = 0.5 km`, `ROUTE_DEVIATION_THRESHOLD_METERS == 300`, and `8:00:05 PM + 310s = 8:05 PM` with **`5 min`** displayed.
  - `testRouteDistanceEtaSeparationAndImmediateInvalidationOnLoading`: verifies road route (`3.5 km`) stays separate from straight-line (`< 2.0 km`), and old route distance & ETA become `null` while loading a new destination.

### Live Verification & Device Results (Round 9)
- **Live OSRM check (Peelamedu `11.0370, 77.0155` → GRG PARKING `11.02562, 77.00709`):**
  - Direct straight-line: `1.56 km` (**`1.6 km`** — matches Screenshot 2)
  - OSRM road route: **`3,214.8 m` (`3.2 km`)**, **`305.5 s` (`5m 5.5s`)** → `8:06 PM + 5 min => 8:11 PM` (consistent clock math).
- **Android unit tests (`:app:testDebugUnitTest`):** **`120 / 120` passed across `17` suites** (`0` failures, `0` errors, `0` skipped; `DynamicEtaCalculationTest`: `9/9`).
- **Debug APK (`:app:assembleDebug`):** `BUILD SUCCESSFUL in 57s` — `android\app\build\outputs\apk\debug\app-debug.apk` (`32,061,033` bytes).
- **Vivo V2513 (`10BG2E010L007AJ`, Android 16 / API 36):**
  - `adb install -r` → **`Success`**
  - Cold launch `com.journex.safety/.MainActivity` → `Status: ok`, `TotalTime: 2029ms`, **`PID=20924`**, **0 crashes** in `AndroidRuntime:E` logcat.
- **Note on On-Screen Visual Inspection:** After cold launch, navigating manually into **Start New Journey → GRG PARKING** on the Vivo V2513 to visually confirm the single-line `Change` button, `Route: 3.5 km`, `Straight-line distance: 1.6 km`, and `Route deviation threshold: 300 m` was left to you to avoid interacting with your active session.

---

## 12. Cross-Device Android Compatibility, Laptop Independence & Release AAB (Round 10)

**Backups:** Saved to `audit_backups_round10/` before editing (`AndroidManifest.xml`, `network_security_config.xml`, `RetrofitClient.kt`, `DashboardViewModel.kt`, `DashboardViewModelTest.kt`, `ActiveJourneyScreen.kt`, `MainActivity.kt`, `JOURNEX_FINAL_AUDIT_REPORT.md`).

### SDK & Hardware Compatibility Configuration
- **`minSdk = 26` (Android 8.0 Oreo)** — justified by `java.time` APIs (no core library desugaring needed), notification channels, `startForegroundService`, and Android Keystore AES-256-GCM. Covers mainstream Samsung, Vivo, Oppo, OnePlus, Xiaomi/Redmi/POCO, Motorola, Realme, and Google Pixel devices.
- **`compileSdk = 34`, `targetSdk = 34`** — compatible with Android 14/15/16 devices; *note: Google Play requires `targetSdk = 35`+ for new Play Store submissions starting Aug 2025, which requires testing edge-to-edge system bar insets on Android 15/16 before raising `targetSdk`.*
- **Optional hardware declarations (`AndroidManifest.xml`):** Added `android:required="false"` for `android.hardware.telephony`, `android.hardware.location.gps`, and `android.hardware.location.network` so devices without telephony (e.g., Wi-Fi tablets) or varied GPS chipsets are not excluded.

### Hardening Changes Applied
- **New:** `android/app/src/main/java/com/journex/safety/utils/DeviceCompatibilityHelper.kt`
  - `isIgnoringBatteryOptimizations(context)` (`PowerManager`) and safe `openBatteryOptimizationSettings(context)` (`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` with fallback to `ACTION_APPLICATION_DETAILS_SETTINGS`).
  - `oemBackgroundGuidance(manufacturer)` providing accurate manual settings paths for **Samsung One UI**, **Vivo / iQOO FuntouchOS & OriginOS**, **Xiaomi / Redmi / POCO HyperOS & MIUI**, **Oppo / Realme ColorOS & Realme UI**, **OnePlus OxygenOS**, **Motorola**, **Google Pixel**, and generic Android.
  - `hasGpsHardware(context)` / `hasNetworkLocationProvider(context)` helpers.
  - `validateProductionBaseUrl(url)` rejecting empty URLs, cleartext `http://`, `localhost`, `127.0.0.1`, `10.0.2.2`, IPv6 loopback, and private LAN/laptop IPv4 ranges (`10.x`, `172.16–31.x`, `192.168.x`, `169.254.x`).
- **Laptop Independence (`network_security_config.xml` + `RetrofitClient.kt`):**
  - Main `app/src/main/res/xml/network_security_config.xml` now allows **zero cleartext HTTP** in release builds.
  - Moved developer cleartext exceptions (`127.0.0.1`, `localhost`, `10.0.2.2`) exclusively into `app/src/debug/res/xml/network_security_config.xml`.
  - `RetrofitClient.BASE_URL` invokes `DeviceCompatibilityHelper.validateProductionBaseUrl()` in release builds.
- **Permissions, Offline & SOS Truthfulness (`ActiveJourneyScreen.kt`, `DashboardViewModel.kt`, `DashboardViewModelTest.kt`):**
  - Added Android 13+ (API 33+) runtime `POST_NOTIFICATIONS` permission request in `ActiveJourneyScreen` (previously `hasNotificationPermission()` existed but was never requested anywhere).
  - Added an **Offline Mode** status card showing queued local location count and explicitly stating alerts cannot reach guardians over the internet until connectivity returns.
  - Added a **dismissible OEM Battery Optimization Guidance card** inside `ActiveJourneyScreen` (shown only when restricted) with a direct **Battery Settings** action.
  - Fixed false SOS delivery claim in `DashboardViewModel.kt` (previously reported `"EMERGENCY ALERT DISPATCHED"` when `emergencyRepository == null`) and updated `ActiveJourneyScreen` silent alert & SOS snackbars to explicitly state `"OFFLINE — NOT yet delivered"` when queued locally.
  - Updated `DashboardViewModelTest.triggerEmergencySos_withoutRepositoryNeverClaimsDelivered` to verify this truthfulness contract.
- **New Test Suite:** `CrossDeviceCompatibilityTest.kt` (`3/3` passed) — validates production HTTPS/laptop-independence URL rules, all target OEM battery guidance entries, and API 26–36 background permission strategy matrix.

### Device Compatibility & Verification Test Matrix

*Note: No Android Virtual Devices (AVDs) are currently installed locally (`emulator -list-avds` returned empty). Physical verification has been executed ONLY on the connected Vivo V2513. Other OEMs MUST be tested on real hardware or emulators before claiming full multi-device certification.*

| Area / Device Class | Automated (Unit / Lint / Build) | Emulator | Physical Device Verified | Notes / Remaining Work |
|---|---|---|---|---|
| **API 26–28** (Android 8.0–9) | Unit tested (`NOT_REQUIRED` bg perm) | Not run (no AVD) | Not tested | Needs AVD or old device check |
| **API 29** (Android 10) | Unit tested (`NATIVE_DIALOG` bg perm) | Not run (no AVD) | Not tested | Verify native Allow-all-the-time prompt |
| **API 30–32** (Android 11–12L) | Unit tested (`SETTINGS_RATIONALE`) | Not run (no AVD) | Not tested | Verify Settings bg-location return flow |
| **API 33–34** (Android 13–14) | Unit tested (`POST_NOTIFICATIONS` + FGS `location`) | Not run (no AVD) | Not tested | Verify notification prompt & FGS banner |
| **Vivo V2513** (API 36 / Android 16) | Unit + Lint + APK passed | N/A | **Installed & Cold Launch OK** (`PID=27387`, 0 crashes) | Interactive OEM background-lock test pending |
| **Samsung (One UI)** | OEM guidance unit tested | Not run | **Not tested** | Test Sleeping/Deep Sleeping apps & Unrestricted battery |
| **Xiaomi / Redmi / POCO** | OEM guidance unit tested | Not run | **Not tested** | Test MIUI/HyperOS Autostart & Battery saver |
| **Oppo / Realme (ColorOS)** | OEM guidance unit tested | Not run | **Not tested** | Test Allow background activity & auto-launch |
| **OnePlus (OxygenOS)** | OEM guidance unit tested | Not run | **Not tested** | Test Don't optimize / FGS persistence |
| **Motorola / Google Pixel** | OEM guidance unit tested | Not run | **Not tested** | Test Doze mode & adaptive battery |
| **Screen sizes, font scale, landscape, gesture/3-btn nav** | Responsive Compose + `weight`/`wrapContentWidth` fixes | Not run (no AVD) | **Manual spot-check on Vivo V2513** | Test small (`320dp`), large, `1.3x`–`2.0x` font scale & landscape |
| **Offline tracking & SOS truthfulness** | Unit tested (`DashboardViewModelTest`, `EmergencyRepository` queue) | Not run | Not tested | Toggle Airplane Mode mid-journey on real device |
| **Laptop independence (HTTPS prod)** | Unit tested (`validateProductionBaseUrl`), debug/release split `network_security_config.xml`, R8 AAB built | N/A | Pending deployed HTTPS backend | Provision production HTTPS API (`-PprodApiUrl=https://...`) & test off-USB on mobile data |

### Final Build, Lint, AAB & Privacy Audit Results (Round 10)
- **Android unit tests (`:app:testDebugUnitTest`):** **`123 / 123` passed across `18` suites** (`0` failures, `0` errors, `0` skipped).
- **Android lint (`:app:lintDebug`):** **`0` errors, `0` fatal, `24` warnings** (`GradleDependency`: 11, `ObsoleteSdkInt`: 5, `ClickableViewAccessibility`: 2, `ModifierParameter`: 2, `UnusedResources`: 1, `InlinedApi`: 1, `QueryPermissionsNeeded`: 1, `KaptUsageInsteadOfKsp`: 1). HTML report: `android/app/build/reports/lint-results-debug.html`.
- **Debug APK (`:app:assembleDebug`):** `android/app/build/outputs/apk/debug/app-debug.apk` (`32,061,033` bytes).
- **Release Android App Bundle (`:app:bundleRelease`):** **`BUILD SUCCESSFUL`** (full R8 minification & resource shrinking) — `android/app/build/outputs/bundle/release/app-release.aab` (**`5,028,066` bytes / ~4.8 MB**).
  - *Signing status:* **Unsigned locally** (no `RELEASE_STORE_FILE` / passwords present in `local.properties` or env vars). Provide externalized signing credentials before Play Store upload.
- **Permissions & Privacy Review:**
  - `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` / `ACCESS_BACKGROUND_LOCATION` / `FOREGROUND_SERVICE_LOCATION`: required for active journey monitoring; guarded by runtime permission checks.
  - `SEND_SMS` / `CALL_PHONE`: declared for emergency workflows; marked `android.hardware.telephony required="false"`. *Note: Play Store requires a SMS/Call Log permission declaration form for `SEND_SMS` / `CALL_PHONE` — verify whether backend SMS + `ACTION_DIAL` suffice if avoiding restricted Play Store declarations.*
  - `POST_NOTIFICATIONS`: now requested on Android 13+ when entering active journey monitoring.
  - `backup_rules.xml` & `data_extraction_rules.xml`: exclude both `sharedpref` and `database` from cloud backup and device-to-device transfer.
- **Vivo V2513 (`10BG2E010L007AJ`, Android 16 / API 36):** `adb install -r` → **`Success`**, cold launch `Status: ok`, `TotalTime: 2091ms`, **`PID=27387`**, **0 crashes** in `AndroidRuntime:E` logcat.

---

## 13. Production Deployment Readiness Audit (Round 11)

**Backups:** Saved to `audit_backups_round11/` before editing (`requirements.txt`, `.env.example`, `wsgi.py`, `config.py`, `JOURNEX_FINAL_AUDIT_REPORT.md`).

### Verdict: **NOT YET PRODUCTION-READY (4 External Blockers Remaining)**
Codebase, unit tests (`170/170` backend, `123/123` Android), lint (`0` errors), debug APK, and unsigned release AAB are ready. **Do NOT declare production readiness** until all four external blockers below are completed:
1. **Deploy the Flask backend** to a public HTTPS host with managed **PostgreSQL**, **Redis**, and real **MSG91 DLT SMS** credentials.
2. **Generate a signed release AAB** using your private upload keystore (`-PprodApiUrl=https://<your-live-domain>/`).
3. **Verify off-laptop operation** with laptop shut down, USB disconnected, and ADB reverse absent (over mobile data & Wi-Fi).
4. **Verify critical journey, background tracking, and SOS workflows** across target Android OEM hardware/emulators (currently only cold-launch checked on Vivo V2513).

### Backend Deployment Hardening Completed (Zero Secrets or Fake URLs)
- **`backend/requirements.txt`:** Added missing production dependencies **`gunicorn>=22.0.0`** and **`psycopg2-binary>=2.9.9`** (alongside existing `redis>=5.0.0`, `tzdata>=2024.1`, `PyMySQL>=1.1.0`).
- **`backend/app/config.py`:** Added `_normalize_database_url()` converting legacy `postgres://...` URIs to `postgresql+psycopg2://...` for SQLAlchemy 2.x compatibility on Render/Railway/Heroku.
- **`backend/wsgi.py`:** Added optional `ProxyFix` (`ENABLE_PROXY_FIX=1`) so rate limiting and HTTPS scheme detection read real client headers behind TLS-terminating reverse proxies.
- **`backend/.env.example`:** Fixed broken `RATELIMIT_STORAGE_URI=memory://` default (which fails fast in `ProductionConfig`) → Redis placeholder; added missing `APP_TIMEZONE=Asia/Kolkata`, `ENABLE_PROXY_FIX=1`, `MSG91_OTP_TEMPLATE_ID`, and Gunicorn tuning vars.
- **New deployment templates:**
  - `backend/Dockerfile` (non-root `python:3.11-slim`, installs `libpq5` + `curl`, ensures `risk_model.joblib` exists since `*.joblib` is gitignored, runs `flask db upgrade && exec gunicorn ...`, healthcheck `/api/v1/health`).
  - `backend/.dockerignore` (excludes `.venv`, `.env`, SQLite DBs, tests, scratch scripts).
  - `backend/Procfile` (PaaS compatibility).
  - `backend/render.yaml` (Render Blueprint template for Docker web service + PostgreSQL + Redis; every secret marked `sync: false` or `generateValue: true`).

### Required Backend Production Environment Variables
| Variable | Purpose | Required in Prod? |
|---|---|---|
| `FLASK_ENV` | Set to `production` (enables fail-fast guards) | **Yes** |
| `SECRET_KEY` / `JWT_SECRET_KEY` | 64-char random hex secrets (`secrets.token_hex(32)`) | **Yes** |
| `DATABASE_URL` | Managed PostgreSQL URI (`postgresql+psycopg2://...`) | **Yes** |
| `RATELIMIT_STORAGE_URI` | Managed Redis URI (`redis://` or `rediss://`; `memory://` rejected) | **Yes** |
| `CORS_ORIGINS` | Explicit comma-separated HTTPS origins (wildcard `*` rejected) | **Yes** |
| `APP_TIMEZONE` | Local timezone for night-risk analytics (default `Asia/Kolkata`) | Recommended |
| `ENABLE_PROXY_FIX` | `1` behind TLS-terminating reverse proxy | Recommended |
| `ALERT_PROVIDER_TYPE` | `MSG91` for live SMS (`MOCK` sends no real SMS) | **Yes** (live SMS) |
| `MSG91_AUTH_KEY`, `MSG91_SENDER_ID`, `MSG91_TEMPLATE_ID`, `MSG91_OTP_TEMPLATE_ID`, `MSG91_WEBHOOK_SECRET` | DLT-approved SMS & OTP gateway credentials + webhook verification token | **Yes** (live SMS) |

*Note on ML artifact:* `backend/app/ml/models/risk_model.joblib` (`554 KB`) is gitignored by `*.joblib`. `Dockerfile` handles this safely by running `python -m app.ml.train` during image build if the file is absent.

### Android Production URL, Laptop Independence & Release Signing
- **Retrofit URL enforcement:** `RetrofitClient.BASE_URL` calls `DeviceCompatibilityHelper.validateProductionBaseUrl()` in release builds — rejects HTTP, `localhost`, `127.0.0.1`, `10.0.2.2`, IPv6 loopback, and private LAN/laptop IPs (`10.x`, `172.16–31.x`, `192.168.x`, `169.254.x`).
- **Placeholder warning:** `android/app/build.gradle.kts` still defaults `prodApiUrl` to placeholder `https://api.journex.org/` when `-PprodApiUrl` is omitted. **Do NOT ship a build using that placeholder.** Pass your real deployed HTTPS domain:
  ```powershell
  .\gradlew.bat :app:bundleRelease -PprodApiUrl=https://<your-deployed-domain>/
  ```
- **Release signing template:** Added `android/signing.properties.example` (no keystore or passwords committed).
- **`.gitignore` verified (`git check-ignore -q`):** `android/local.properties`, `*.jks`, `*.keystore`, `android/signing.properties`, `backend/.env`, `backend/instance/journex.db`, and `*.aab` are ALL **ignored**.

### Target SDK 35+ Migration Audit & Play Store Permission Audit
1. **Target SDK 35+ (Android 15/16) Requirements (currently `targetSdk = 34`):**
   - **Edge-to-edge enforcement (mandatory on API 35+):** Add `enableEdgeToEdge()` in `MainActivity.onCreate()` and audit every screen's `Scaffold` / `statusBarsPadding()` / `navigationBarsPadding()` / `imePadding()` across gesture and 3-button navigation before raising `targetSdk` to `35`.
   - **16 KB page size compliance:** `mergeDebugNativeLibs NO-SOURCE` / `stripReleaseDebugSymbols NO-SOURCE` — app ships **no custom native `.so` libraries**, so 16 KB page alignment is unaffected.
   - **Foreground service (`location`):** Already declares `FOREGROUND_SERVICE_LOCATION` and `android:foregroundServiceType="location"`, with runtime permission guard in `JourneyTrackingService.startTracking()`. Note API 35+ restricts starting location FGS from `BOOT_COMPLETED` (not used here).
   - **Dependency updates:** 11 `GradleDependency` lint warnings remain for upgrading AGP/Compose/Room/OkHttp to latest patch releases prior to Play Store targetSdk 35 bump.
2. **`SEND_SMS` & `CALL_PHONE` Play Store Declaration Audit (CRITICAL FINDING):**
   - Static scan across all Kotlin sources confirmed **`0` usages of `SmsManager`** (all emergency/OTP SMS is sent server-side via Flask/MSG91) and **`0` usages of `ACTION_CALL`** (dialing in `ActiveJourneyScreen.kt:1165` and `SafePlacesScreen.kt:193` uses **`Intent.ACTION_DIAL`**, which requires **zero runtime permissions**).
   - **Recommendation:** Remove unused `SEND_SMS` and `CALL_PHONE` from `AndroidManifest.xml` before Google Play submission to avoid mandatory restricted-permission review rejections.

### Consolidated Test & Deployment Readiness Matrix
| Check | Result | Status |
|---|---|---|
| Backend pytest (`backend/.venv/Scripts/python.exe -m pytest -q`) | **`170 passed, 2 warnings in 41.88s`** (2 pre-existing `LegacyAPIWarning` in `test_deviation.py`) | **VERIFIED** |
| Backend DB URL normalization (`postgres://` → `postgresql+psycopg2://`) | `CONFIG_NORM_OK` | **VERIFIED** |
| Android unit tests (`:app:testDebugUnitTest`) | **`123 / 123` passed across `18` suites** | **VERIFIED** |
| Android lint (`:app:lintDebug`) | **`0` errors, `24` warnings** | **VERIFIED** |
| Release AAB (`:app:bundleRelease`, R8 shrunk) | `app-release.aab` (`5,028,066` bytes), **unsigned** | **VERIFIED (unsigned)** |
| Gitignore secret hygiene | 7/7 sensitive paths confirmed ignored | **VERIFIED** |
| Live HTTPS backend deployment (Postgres + Redis + MSG91) | Not yet provisioned | **PENDING (Blocker)** |
| Signed release AAB with real `-PprodApiUrl` | No keystore / live URL provisioned | **PENDING (Blocker)** |
| Off-laptop / USB-disconnected E2E test (Journey + SOS) | Depends on live HTTPS backend | **PENDING (Blocker)** |
| Multi-OEM & API 26–36 emulator/physical matrix (Samsung, Xiaomi/Redmi/POCO, Oppo, Realme, OnePlus, Motorola, Pixel) | Only cold-launch verified on Vivo V2513 (`PID=27387`, 0 crashes); 0 AVDs installed | **PENDING** |
| `targetSdk = 35` edge-to-edge migration & removing unused `SEND_SMS` / `CALL_PHONE` | Audited above | **PENDING (Pre-Play Store)** |

---

## 14. Play Store Permission Cleanup, Edge-to-Edge Readiness & External Blockers (Round 12)

**Backups:** Saved to `audit_backups_round12/` before editing (`AndroidManifest.xml`, `build.gradle.kts`, `MainActivity.kt`, `JOURNEX_FINAL_AUDIT_REPORT.md`).

### Completed Locally (Verified)
- **Removed unused high-risk permissions (`AndroidManifest.xml`):** Deleted **`SEND_SMS`**, **`CALL_PHONE`**, and `android.hardware.telephony`. Emergency SMS is sent server-side (Flask/MSG91) and dialing uses permission-free `Intent.ACTION_DIAL`. Verified **`0` occurrences** of `SEND_SMS|CALL_PHONE` in the final merged release manifest (`app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml`).
- **Enabled Edge-to-Edge & safe window insets (`MainActivity.kt`):** Added `enableEdgeToEdge()` before `super.onCreate()` and wrapped the root `NavHost` in `Box(modifier = Modifier.fillMaxSize().safeDrawingPadding())` inside the edge-to-edge `Surface`. Full-screen modal dialogs (`DestinationPickerDialog`, `MapLocationPickerDialog`) remain properly inset via their own `statusBarsPadding()` / `navigationBarsPadding()`.
- **Backend pytest (from Round 11, unchanged backend code):** **`170 passed, 2 warnings in 41.88s`**.
- **Android unit tests (`:app:testDebugUnitTest`):** **`123 / 123` passed across `18` suites** (`0` failures, `0` errors, `0` skipped).
- **Android lint (`:app:lintDebug`):** **`0` errors**.
- **Debug APK (`:app:assembleDebug`):** `android/app/build/outputs/apk/debug/app-debug.apk` (`32,061,033` bytes).
- **Release AAB (`:app:bundleRelease`, R8 shrunk):** `android/app/build/outputs/bundle/release/app-release.aab` (**`5,032,671` bytes**, **unsigned locally**).
- **Vivo V2513 (`10BG2E010L007AJ`, Android 16 / API 36):** `adb install -r` → **`Success`**, cold launch `Status: ok`, `TotalTime: 2339ms`, **`PID=2579`**, **0 crashes** in `AndroidRuntime:E` logcat.

### Exact External / Local Environment Blockers (NOT Fabricated)
| Requested Task | Exact Missing Prerequisite | Status |
|---|---|---|
| **1–2. Deploy Flask backend to Render + managed PostgreSQL + Redis + MSG91 DLT** | `render` CLI & `docker` are not installed; `RENDER_API_KEY` & `MSG91_AUTH_KEY` are `NOT_SET`. Requires your Render account (Blueprint connected to `github.com/Harshani-k/JOURNEX-Smart-Womens-Safety-System`), managed Postgres + Redis, and genuine MSG91 DLT auth key + approved emergency/OTP templates. | **BLOCKED (External Accounts / Credentials)** |
| **3–4. Run live migrations & verify all prod API endpoints / CORS / Redis rate limit** | Depends on the deployed HTTPS backend URL from #1–2. | **BLOCKED (Depends on #1–2)** |
| **5. Point Android release build to real deployed HTTPS API URL** | No live HTTPS domain provisioned yet (`prodApiUrl` still defaults to placeholder `https://api.journex.org/`). Pass `-PprodApiUrl=https://<your-live-domain>/` once deployed. | **BLOCKED (Depends on #1–2)** |
| **7. Bump `compileSdk` & `targetSdk` to `35`** | `platforms/android-35` and `cmdline-tools` are **not installed locally** (only `android-34` and `android-36.1` exist in `Sdk/platforms`). Install **Android SDK Platform 35** in Android Studio SDK Manager (and consider upgrading AGP `8.4.1` → `8.6+`), then change `compileSdk = 35` / `targetSdk = 35`. Edge-to-edge code is already in place. | **PARTIAL (`enableEdgeToEdge()` done; SDK 35 missing locally)** |
| **8–9. Generate signed release AAB** | No `.jks` / `.keystore` exists locally and `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD` are `NOT_SET`. `keytool.exe` is available at `C:\Users\ELCOT\.jdks\jdk-17.0.21.1+2\bin\keytool.exe`. Create and back up your own upload keystore (commands in `android/signing.properties.example`), then run `:app:bundleRelease -PprodApiUrl=https://<live-domain>/`. | **BLOCKED (Missing Private Upload Keystore)** |
| **10–12. Off-laptop / USB-disconnected / mobile-data E2E & real SOS SMS delivery** | Requires deployed HTTPS backend (#1–2), MSG91 DLT credentials (#2), and shutting down your laptop to test over mobile data. | **BLOCKED (Depends on #1–2, #8–9)** |
| **13. Multi-OEM physical/emulator matrix (Samsung, Vivo, Oppo, Realme, OnePlus, Xiaomi, Motorola, Pixel)** | No AVDs installed locally; only Vivo V2513 (`PID=2579`) is physically connected. All other brands & API 26–34 emulators remain pending. | **PARTIAL (Vivo cold launch only)** |

### Exact Next Steps for You to Complete Production Launch
1. **Push backend changes** (after reviewing `git status`/`git diff`) and deploy `backend/render.yaml` on Render with PostgreSQL + Redis, populating all `sync: false` secrets (`CORS_ORIGINS`, `MSG91_AUTH_KEY`, `MSG91_SENDER_ID`, `MSG91_TEMPLATE_ID`, `MSG91_OTP_TEMPLATE_ID`, `MSG91_WEBHOOK_SECRET`).
2. **Verify live health:** `curl https://<your-live-domain>/api/v1/health` returns `200` with healthy database.
3. **Install Android SDK Platform 35** in Android Studio SDK Manager → bump `compileSdk = 35` and `targetSdk = 35` in `android/app/build.gradle.kts`.
4. **Create & securely back up your upload keystore** using `keytool` (see `android/signing.properties.example`), place credentials in gitignored `android/local.properties` or CI env vars.
5. **Build signed release AAB:** `.\gradlew.bat :app:bundleRelease -PprodApiUrl=https://<your-live-domain>/`.
6. **Shut down laptop, disconnect USB**, install signed build via internal testing track / `bundletool`, and execute E2E registration, login, India-wide destination search, route/ETA, background GPS, Airplane Mode offline queue, and real SOS SMS test.

---

## 15. External Blocker Resolution & Executable Deployment Package (Round 13)

### Real Deployment Bug Caught & Fixed
- **Misplaced `render.yaml`:** Previously placed at `backend/render.yaml`, where Render Blueprints do **not** auto-detect it by default. Moved the single authoritative Blueprint to repository root **`render.yaml`** (`rootDir: backend`, `dockerfilePath: ./Dockerfile`, Gunicorn vars included) and removed the duplicate `backend/render.yaml` to eliminate drift.
- **Verified ML trainer for Docker builds:** Confirmed `python -c "import app.ml.train"` succeeds (`TRAIN_IMPORT_OK ['train_and_evaluate', 'train_test_split']`), so `backend/Dockerfile` can regenerate `risk_model.joblib` cleanly even though `*.joblib` is gitignored.
- **Verified production fail-fast guard:** `create_app('production')` without `DATABASE_URL` raises `RuntimeError: ProductionConfig requires DATABASE_URL environment variable.`

### Executable Artifacts Added (Zero Hardcoded Secrets / URLs)
- **`render.yaml`** (repo root): Render Blueprint for `journex-api` (Docker), `journex-db` (PostgreSQL), and `journex-redis` (Redis). Every external secret uses `sync: false` or `generateValue: true`.
- **`scripts/verify_production_backend.ps1`** (PowerShell syntax verified: **`PS1_PARSE_ERRORS=0`**): Read-only/fail-closed verifier taking `-BaseUrl "https://<your-deployed-domain>"` to verify HTTPS, `/api/v1/health` + DB vitality, `401` JWT enforcement on `/profile`/`/contacts`/`/journeys/active`, non-wildcard CORS, and `403` fail-closed MSG91 webhook rejection.
- **`JOURNEX_RELEASE_CHECKLIST.md`** (repo root): Complete executable guide with exact Render dashboard steps, every env var's exact source, exact MSG91 DLT Flow API v5 + webhook (`POST /api/v1/emergency-events/webhook/msg91`, `X-MSG91-Signature`) configuration, Android Studio SDK 35 installation steps, interactive `keytool` upload keystore generation command, signed AAB build & `jarsigner` verify commands, off-laptop / USB-disconnected test plan, and the 8-OEM compatibility test matrix.

### Local Environment Check Summary
- **Git repo:** Branch `main`, remote `origin = https://github.com/Harshani-k/JOURNEX-Smart-Womens-Safety-System.git` (many local uncommitted changes present — review & commit/push before deploying Render Blueprint; **not pushed automatically**).
- **Android Studio:** Installed at `C:\Program Files\Android\Android Studio\bin\studio64.exe`.
- **Android SDKs installed locally:** `android-34` (`build-tools/34.0.0`) and `android-36.1` (`build-tools/36.0.0`). **`android-35` and `build-tools/35.0.0` are NOT installed** and must be installed via Android Studio SDK Manager before raising `compileSdk`/`targetSdk` to `35`.
- **Keystore:** NOT generated automatically (so you permanently own and choose your private Play Store upload key password & DN). Use `keytool.exe` (`C:\Users\ELCOT\.jdks\jdk-17.0.21.1+2\bin\keytool.exe`) per `JOURNEX_RELEASE_CHECKLIST.md` Section 4.

### Actions Requiring Your Account Access / Credentials
1. Commit & push reviewed changes to GitHub (`origin main`).
2. Create & apply the Render Blueprint (`render.yaml`) in your Render account and populate `CORS_ORIGINS` + MSG91 DLT variables (`MSG91_AUTH_KEY`, `MSG91_SENDER_ID`, `MSG91_TEMPLATE_ID`, `MSG91_OTP_TEMPLATE_ID`, `MSG91_WEBHOOK_SECRET`).
3. Run `.\scripts\verify_production_backend.ps1 -BaseUrl "https://<your-deployed-domain>"`.
4. Install **Android 15.0 (API 35)** + **Build-Tools 35.0.0** in Android Studio SDK Manager → bump `compileSdk = 35` & `targetSdk = 35` → re-run tests/lint.
5. Generate your private upload keystore interactively with `keytool` → configure gitignored `android/local.properties` → build & verify signed AAB with `-PprodApiUrl=https://<your-deployed-domain>/`.
6. Execute the off-laptop mobile-data E2E + live MSG91 SMS delivery test and multi-OEM matrix from `JOURNEX_RELEASE_CHECKLIST.md` Sections 5–6.
