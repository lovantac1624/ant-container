# Owner source set — Ant Legion daily-quest auto (in-app)

This source set belongs to the private `owner` build flavor (see the design
doc `~/workspace/blackbox-auto/DESIGN.md` in Muse's workspace). The customer
build must never contain this code.

## Status: wired (M0) — flavors + spike, BUILD-VERIFIED 2026-12-03

- `container/build.gradle` declares flavor dimension `edition` with
  `customer` and `owner` flavors. Neither overrides the applicationId
  (`vn.antcontainer.experimental`), so the owner build installs over the
  existing host app. Only the `owner` flavor compiles this source set; the
  customer build contains none of it.
- Native library: AGP 8.13's flavor-level cmake DSL has no `path`
  property, so instead of an `externalNativeBuild` wiring,
  `libautomate_vision.so` ships as a **prebuilt** in
  `src/owner/jniLibs/arm64-v8a/` (26 KB, built from `src/owner/cpp`).
  Source-set rules then package it for owner variants only. Rebuild it
  after changing `automate_vision.c` (NDK 27, from `container/`):
  `aarch64-linux-android26-clang -std=c11 -O3 -fvisibility=hidden -ffunction-sections -fdata-sections -shared -o src/owner/jniLibs/arm64-v8a/libautomate_vision.so src/owner/cpp/automate_vision.c -ljnigraphics -lm -llog -Wl,--gc-sections -Wl,-z,max-page-size=16384`
- Verified on Muse's VM (Gradle 8.14.5, lint-vital tasks excluded — the
  VM's proxy could not download the lint artifact; unrelated to the code):
  `assembleOwnerRelease` and `assembleCustomerRelease` both succeed; the
  owner APK contains `lib/arm64-v8a/libautomate_vision.so` plus the
  `NativeVision` / `AntAutoSpike` classes; the customer APK contains
  **none** of them. The APKs come out of this repo's Gradle config
  unsigned — sign with the usual release flow before installing.
- Known follow-up: the `jacocoTestReport` task in `container/build.gradle`
  still references the pre-flavor task name `testDebugUnitTest` (now
  `testCustomerDebugUnitTest` / `testOwnerDebugUnitTest`); it only matters
  when that report task is invoked and was left untouched in M0.

## M0 spike — build, install, run (host phone)

The spike (`vn.antcontainer.auto.AntAutoSpikeActivity`, declared in
`src/owner/AndroidManifest.xml`) proves the frame/input bridge on
**region 1 only**, without altering the game: interlock check → one frame
capture → NativeVision self-test (center crop of the frame matched against
the frame itself) → optionally one tap at explicitly passed coordinates.

1. Build the owner variant (release matches the host's installed build):
   `./gradlew :container:assembleOwnerRelease`
   (customer check: `./gradlew :container:assembleCustomerRelease`)
2. Install over the existing app (same applicationId + signing, data kept):
   `adb install -r container/build/outputs/apk/owner/release/container-owner-release.apk`
   (confirm the exact APK file name on disk after the first build.)
3. On the phone, start region 1 and open the game as usual. If region 1 is
   a non-shell session, its screen must be presented (fullscreen or
   overlay) for capture/input; shell-backed sessions work headless. Make
   sure no Web Control session is live on region 1 — the spike refuses to
   run while one is.
4. Trigger the spike (capture + vision self-test only):
   `adb shell am start -n vn.antcontainer.experimental/vn.antcontainer.auto.AntAutoSpikeActivity`
5. Optional single tap at a **verified-safe** pixel point of the captured
   frame (watch the phone while doing this):
   `adb shell am start -n vn.antcontainer.experimental/vn.antcontainer.auto.AntAutoSpikeActivity --ei tap_x 360 --ei tap_y 640`
6. Watch results: `adb logcat -s AntAutoSpike` — the same summary is also
   recorded via `LaunchDiagnostics` (lines starting `AntAutoSpike:`).

Success looks like (logcat, tag `AntAutoSpike`):

- `session displayId=… size=… shellBacked=…` — answers which session type
  Machine 1 uses.
- `capture size=WxH` then `capture ok attempts=1 latencyMs=…` — the real
  capture resolution (templates must be harvested at exactly this size)
  and the per-step latency.
- `vision nativeLoaded=true` and `vision selftest PASS confidence≈1.0
  at=(x,y) expected=(x,y)` — the lifted C engine works in-app.
- With tap extras: `tap sent=true completed=true … roundTripMs=…`.

Safety: region 1 only; refuses when `WebControlSessions.isLive(1)` or a
backup/restore suspension is active (via `vn.antcontainer.AutoOwnerGate`,
an owner-only bridge to those package-private guards); no tap unless both
`tap_x` and `tap_y` extras are supplied; interlock is re-checked
immediately before the tap.

## Vision core — lifted from AutoMate (Joshua's G:\AutoMate, :core-detection)

Lifted 2026-12-03. Package names are kept identical to upstream on purpose:
the JNI symbols in `automate_vision.c` bind to
`hieu9779.automate.core.detection.NativeVision`, so the C file and most
Kotlin files are byte-identical to upstream and can be re-synced.

| File | State |
|---|---|
| `cpp/automate_vision.c`, `cpp/CMakeLists.txt` | verbatim (C11 NCC matcher: FFT + integral image) |
| `NativeVision.kt` | verbatim (JNI bridge + mathematically equivalent pure-Kotlin fallback) |
| `model/GrayImage.kt`, `model/MatchResult.kt` | verbatim |
| `cache/TemplateCache.kt` | verbatim |
| `util/BitmapUtils.kt`, `util/ImageOptimizer.kt` | verbatim |
| `model/Region.kt` | copied from AutoMate core-domain, `@Serializable` dropped |
| `detector/TemplateDetector.kt` | one import changed (Region → local model) |
| `TemplateMatchingEngine.kt` | adapted: SettingsRepository → `enhancementEnabled: () -> Boolean` provider; analytics block removed; settings-flow cache invalidation removed. Matching math unchanged |
| `java/timber/log/Timber.kt` | new minimal shim forwarding to `android.util.Log`, so the lifted files keep their upstream `Timber` calls |

Deliberately NOT lifted: `OpenCVManager` (no OpenCV in this project),
`TextRecognitionEngine` (ML Kit OCR — points are read by glyph matching
instead), `capture/ScreenCaptureRegistry` (frames come from
`WebControlDisplay.capture`), `repository/VisionRepositoryImpl` and
`di/DetectionModule` (AutoMate domain/Koin wiring — the auto engine calls
`TemplateDetector` directly).

## Next steps (design milestones)

- M0 (done in code, pending live verification): flavors + native wiring +
  spike above. Live pass = build owner, install over the host app, run the
  spike on region 1 (20 consecutive on-target taps is the design's full M0
  bar; the spike supports one tap per launch), and inspect a customer APK
  for auto classes.
- M1: feed `TemplateMatchingEngine` from `WebControlDisplay.capture(regionId)`
  and drive `VirtualDisplayTouchBridge` from match results (read-only first).
