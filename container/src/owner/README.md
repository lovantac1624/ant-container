# Owner source set — Ant Legion daily-quest auto (in-app)

This source set belongs to the private `owner` build flavor (see the design
doc `~/workspace/blackbox-auto/DESIGN.md` in Muse's workspace). The customer
build must never contain this code.

## Status: staged, NOT wired yet

- The `owner` product flavor does not exist in `container/build.gradle` yet
  (milestone M0). Until it is added, Gradle ignores this directory entirely —
  the current customer build is unaffected by these files.
- The native library is not built yet: M0/M1 must add an
  `externalNativeBuild` block for the owner flavor pointing at
  `src/owner/cpp/CMakeLists.txt` (builds `libautomate_vision.so`).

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

- M0: add `customer`/`owner` flavors; owner keeps the current applicationId;
  verify a customer APK contains none of these classes; wire the native build.
- M1: feed `TemplateMatchingEngine` from `WebControlDisplay.capture(regionId)`
  and drive `VirtualDisplayTouchBridge` from match results (read-only first).
