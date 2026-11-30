# Ant Container — CI, IPC regression, Android 13 device smoke and stability

## Changes and scope (12 November 2026)

- `Bcore`: `ProcessBootstrapPolicy` validates *host Linux UID* and bootstrap payload before the process binder can be returned. Its private `ProxyContentProvider` still has `exported=false`. This checks the external-process boundary, **not** isolation between guests sharing a UID.
- `Bcore`: pure Java regression tests plus a standalone `javac/java` host test that runs without an Android SDK. `Bcore` lint errors now fail builds (`abortOnError=true`, restricted legacy checks remain documented in `build.gradle`).
- `container`: connected `BootstrapProviderDeviceTest` checks the **installed** providers' exported state and the host's ability to resolve its provider. Device smoke also attempts a `content call` from the shell UID to verify access denial.
- `container`: moved pure board-state prediction/diffing and score reward tap geometry out of the giant `XepGachSession` into tested classes. Stateful session/gestures and lifecycle were **not** refactored, to limit regressions.
- JaCoCo checks **both** container and Bcore XML reports, requires `XepGachSession`, `XepGachVisualMatcher`, `XepGachBoardState` to appear and gates on **1.00% line coverage per module** as a conservative starting point. Increase thresholds after recording verified baseline coverage. Host/Python tests are never folded into JaCoCo.
- All branch and release CI workflows execute the same full quality gate: Python regressions, host process/account/login tests, static source audit, app/build dependencies, both module unit tests, coverage, both module lint tasks and **merged** manifest audit. Any failing step stops publication.

**Not yet proven:** full APK build, unit tests under Android Gradle, lint, JaCoCo actual percentages, game login/stability on Android 13 and real provider behavior on OEM devices. The execution environment used for preparing this patch has no Gradle distribution download connectivity or installed Android SDK/ADB-connected device.

## Windows: full build and quality gate

Open PowerShell from the project root after setting up Android Studio SDK Platform **36**, Build Tools **36.1.0** and NDK **27.0.12077973** with JDK **17**. Run:

```powershell
powershell -ExecutionPolicy Bypass -File .\tools\ci_quality_gate.ps1
```

On Linux/WSL with a configured Android SDK:

```bash
bash tools/ci_quality_gate.sh
```

If `:Bcore:lintDebug` fails, fix reported lint errors; do **not** switch `abortOnError` off. Some vendor/hidden-API code is only checked for `NewApi`, `InlinedApi`, `UnusedResources` in Bcore; do not mistake the resulting lint success for comprehensive code safety. JaCoCo thresholds are intentionally low and need to be raised in subsequent iterations. Running Gradle will likely download dependencies on the first pass.

## Android 13 hardware smoke (API 33, no root)

1. Enable **USB debugging** on a device you own and connect it with `adb devices -l`. Do not put real passwords/credentials in logs.
2. Build and install the app **after** the quality gate. Install connected test APK too:

```powershell
.\gradlew.bat -I tools/build-debug.init.gradle :container:assembleDebug :container:assembleDebugAndroidTest
adb install -r container\build\outputs\apk\debug\container-debug.apk
adb install -r container\build\outputs\apk\androidTest\debug\container-debug-androidTest.apk
adb shell am instrument -w vn.antcontainer.experimental.test/androidx.test.runner.AndroidJUnitRunner
```

   `adb install` paths can vary with AGP output naming; inspect `container/build/outputs/apk` when filenames differ. Tests must report **OK (2 tests)**.
3. Run `python tools/android13_device_smoke.py --launch --instrument --duration-minutes 60 --interval-seconds 30 --report-dir device-smoke-report`. It requires Android **13**, verifies the package is installed, attempts foreign-UID provider access, launches MainActivity, invokes instrumentation and records periodic CPU/PSS/PID/guest-process-count data.
4. During the 60-minute sample, **manually** perform each scenario and record PASS/FAIL/time in your own test notes:
   - Open a guest app in an existing region and sign in with a test account. Relaunch and verify session persistence.
   - Switch to another app and return; verify the guest still responds. Android can reclaim a background process at any time, so do not assume indefinite execution.
   - Open a different region and check that the account and locally stored state remain isolated.
   - Close/reopen one region and verify its resources are reclaimed without disturbing other regions.
   - Simulate normal process reclamation **only on a test device/account** using Android Developer Options or OS background restrictions; reopen and verify the state recovers. Do not force-stop the whole app while editing important data.
5. Inspect `device-smoke-report/samples.csv` and `summary.json`. `automated_smoke_pass` reflects **only host PID availability and absence of detected host restarts**; it does **not** prove that the guest remained alive, logged in, interactive or recovered. Manual fields in the report remain `false` until independently verified.

For multiple connected devices, specify `--serial SERIAL`. If a probe fails because of an OEM-specific `content` command response, inspect the provider using `adb shell dumpsys package vn.antcontainer.experimental` and re-check cross-UID access manually; do not treat an unrecognized response as PASS.

## CI merge/release criteria

- Python regression tests and all host suites pass.
- All Gradle compilation, unit tests and lint tasks finish successfully.
- Both JaCoCo XML reports exist and satisfy the configured nonzero thresholds.
- The **merged** debug manifest is found, scanned, and has no unprotected exported components; `python tools/security_audit.py --require-merged` fails without a merged manifest.
- `:container:assembleRelease` must run **after** the same quality gate. Release signing remains managed by GitHub Secrets.
- Android 13 runtime verification and manual login/soak tests **require a real device**, so they are release checklist items, not falsely marked green by an x86 GitHub Actions host.

## Remaining follow-up

- Obtain first real JaCoCo reports; raise coverage above 1% and add tests to the remaining large session flow.
- Split gesture state, popup handling and lifecycle from the session in independent changes with device regression tests.
- Verify bootstrap/virtualized activity behavior on actual Android 13 Samsung ROM and Android 14 devices, including OEM restrictions on virtual displays and background execution.
- Track PID restarts, PSS growth, CPU and state recovery under a reproducible 1-hour/4-hour soak; report device model and build fingerprint without publishing user account data.
