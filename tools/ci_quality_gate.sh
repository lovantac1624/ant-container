#!/usr/bin/env bash
# CI & local Linux/WSL release prerequisite: do not ship if any gate fails.
set -euo pipefail
cd "$(dirname "$0")/.."

python3 -m unittest discover -s tools/tests -p 'test_*.py' -v
python3 tools/run_all_tests.py
python3 tools/security_audit.py

chmod +x gradlew
./gradlew -I tools/build-debug.init.gradle \
    :container:assembleDebug :Bcore:assembleDebug \
    :compiler:build :black-reflection:build \
    :container:testDebugUnitTest :Bcore:testDebugUnitTest \
    :container:jacocoTestReport :Bcore:jacocoTestReport \
    :container:lintDebug :Bcore:lintDebug --stacktrace

python3 tools/verify_coverage.py
python3 tools/security_audit.py --require-merged
python3 tools/check_elf_alignment.py container/build/outputs/apk/debug/container-debug.apk --allow-4k libadb.so
