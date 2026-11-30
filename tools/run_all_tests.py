#!/usr/bin/env python3
"""Run all Ant Container host tests (Python + Java stand-ins) and report results."""

import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TESTS_DIR = ROOT / 'tools' / 'tests'

HOST_TESTS = [
    ('run_account_isolation_test.py', 'Account Isolation (31 regions & credentials)'),
    ('run_game_login_isolation_test.py', 'Game Login Isolation (RiverSdk auto-login & guest)'),
    ('run_region_game_identity_test.py', 'Region Game Identity (Scoped IDs & multi-process)'),
    ('run_process_cleanup_test.py', 'Process Cleanup (Region isolation & lifecycle death)'),
    ('run_orphan_reclaim_test.py', 'Orphan Process Reclaim (PID reuse & tracked slots)'),
    ('run_obsolete_game_bundles_test.py', 'Obsolete Game Bundles (Asset bundle upgrade pruning)'),
    ('run_region_window_state_test.py', 'Region Window State (Reopen isolation & lifecycle order)'),
    ('run_process_bootstrap_policy_test.py', 'Provider IPC Bootstrap Policy (UID & payload)'),
]

def main():
    print("=" * 68)
    print("      Ant Container — Complete Host Test Suite")
    print("=" * 68)

    passed = 0
    failed = 0

    for script, desc in HOST_TESTS:
        script_path = TESTS_DIR / script
        print(f"\n[RUNNING] {script} — {desc}")
        res = subprocess.run([sys.executable, str(script_path)], cwd=str(ROOT))
        if res.returncode == 0:
            print(f"[PASSED]  {script}")
            passed += 1
        else:
            print(f"[FAILED]  {script} (exit code {res.returncode})")
            failed += 1

    print("\n" + "=" * 68)
    print(f"Results: {passed} passed, {failed} failed out of {len(HOST_TESTS)} test suites")
    print("=" * 68)

    return 0 if failed == 0 else 1

if __name__ == '__main__':
    sys.exit(main())
