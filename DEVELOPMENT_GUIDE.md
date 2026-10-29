# DEVELOPMENT_GUIDE.md — rules for every coding session on IsdaYou

IsdaYou is a native Android app (Kotlin, Jetpack Compose) for municipal fishers on Laguna de Bay.
It identifies 45 fish species (31 Laguna + 14 Cebu) on-device and warns fishers about restricted zones and lake advisories,
working **fully offline**. The manuscript (Software Engineering, BSCS 3A) is the source of truth.
If code and manuscript disagree, stop and ask the user before changing either.

## Team and ownership (two builders)
- **Troy** (main PC): Android app core — `ml/`, `ui/IdentifyScreen.kt`, `geo/`, `map/`, `sync/` download, `MainActivity.kt`.
- **Diana** (laptop): data and backend — `assets/species.json`, `backend/`, `log/` (Room catch/identification log).
- **Step 5b exception (Troy):** the log upload — `sync/UploadSync.kt`, `log/LogSync.kt`, `log/Consent.kt`,
  the consent screen `log/SettingsScreen.kt`, and `backend/supabase/upload_logs.sql` — was built by Troy and is his.
- **Step 8e exception (Troy):** the web admin Dashboard — `web-admin/src/pages/Dashboard.tsx`,
  `web-admin/src/pages/DashboardMap.tsx` and `backend/supabase/dashboard.sql` — was built by Troy and is his.
- **Design-portal exception (Troy):** the web admin visual redesign (theme in `web-admin/src/styles.css`, `theme.ts`, `icons.tsx`, `nav.ts`,
  `web-admin/public/`, the auth pages `Login.tsx`, `ForgotPassword.tsx`, `ResetPassword.tsx`, `AuthShell.tsx` and the
  layout in `App.tsx`) was done by Troy with Diana's agreement. Data, queries and RLS in her pages stay hers.
- **Design-app exception (Troy):** the Android app visual redesign (theme in `ui/theme/`, `ui/WelcomeScreen.kt`,
  `ui/FirstLaunch.kt`, splash screen, `res/font/`, `res/drawable*`, the monochrome launcher layer) was done by Troy with
  Diana's agreement. It included styling-only edits in her `log/LogScreen.kt`, `log/CatchForm.kt` and `log/LogThisCatch.kt`;
  their logic stays hers.
- Only edit files in the current user's area. If a change is needed in the other person's files, say so instead.

## Never break these rules
1. **No pixel normalization in Kotlin.** Resize the whole photo to 224 × 224 (no crop) and pass raw RGB 0–255.
   Normalization is inside the model (manuscript Section 7.2). Input dtype is read from the model (FLOAT32 for FP16).
2. **Model:** `assets/species_classifier.tflite` = DenseNet121 FP16, 45 classes (13.5 MB, test accuracy 87.3 ± 0.2%).
   Stored uncompressed in the APK (`noCompress "tflite"`), run with 4 threads, never on the main thread.
3. **Thresholds:** primary result only if top probability ≥ **0.50**; otherwise show "Not sure" and the best guess.
   Alternatives: other classes ≥ **0.10**, at most **3**. Constants live in `FishClassifier`.
4. **labels.txt = model output order, sorted A–Z** (0 = Anchovies … 44 = Tilapia). It is NOT the species id.
   Species ids are stable and equal `species.json` `index` and `species.id` in Supabase: Laguna 0–30 (0 = Bangus … 30 = Tilapia),
   Cebu 31–44. Map a prediction to a species **by name** (`SpeciesRepository.byName`, trim + case-insensitive).
   Store and show only the species id, never the model output index. A label without a species.json entry shows "Details coming soon".
5. **Zone checks run offline** against polygons cached in Room, using `geo/PointInPolygon`. Internet is only for refreshing data.
6. **Android Geofencing API = trigger only** (circles, max 100 per app). The decision is always the point-in-polygon check.
7. **minSdk 28** (Android 9). Target phone for testing: Redmi 15 5G (Troy's).
8. **Uploads need consent** (MLR-016). Nothing leaves the phone unless the user turned sharing on.
   The only exception is "Also delete what I already shared". Phones upload only through the RPC functions in
   `backend/supabase/upload_logs.sql` (the app key has no direct access to `identifications` / `catch_logs`).
9. **No secrets in Git.** The Supabase URL and anon key go in `mobile-app/local.properties` (ignored), read via BuildConfig.
10. Do not invent zone boundaries, regulations or species facts. Use only data the team provides with a source.

## Stack
Kotlin 2.0, Compose Material 3, LiteRT (TensorFlow Lite) 1.0, Room (KSP), WorkManager, Play Services Location,
osmdroid (OpenStreetMap, no API key), OkHttp + kotlinx.serialization for the Supabase REST API.
Backend: Supabase (PostgreSQL + PostGIS). Schema: `backend/supabase/schema.sql`. Admins edit data in the Supabase dashboard.

## How to work
- One step from `docs/BUILD_PLAN.md` per session. Read the step first, then make the smallest change that completes it.
- After changes: build (`./gradlew :app:assembleDebug` or Android Studio ▶), run unit tests (`./gradlew :app:testDebugUnitTest`),
  and tell the user exactly what to test on the phone, including an **airplane-mode** check where it applies.
- Explain changes in plain language; the users are students learning Android.
- Commit message format: `Step N: what changed (manuscript section/requirement)`.
