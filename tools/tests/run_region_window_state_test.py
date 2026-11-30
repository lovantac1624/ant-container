"""Run RegionWindowState host test."""
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC_STATE = ROOT / 'container' / 'src' / 'main' / 'java' / 'vn' / 'antcontainer' / 'RegionWindowState.java'
TEST_FILE = ROOT / 'tools' / 'tests' / 'RegionWindowStateTest.java'

def main():
    with tempfile.TemporaryDirectory(prefix='ant-window-state-test-') as tmpdir:
        tmp = Path(tmpdir)
        pkg_dir = tmp / 'vn' / 'antcontainer'
        pkg_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(SRC_STATE, pkg_dir / 'RegionWindowState.java')
        shutil.copy2(TEST_FILE, pkg_dir / 'RegionWindowStateTest.java')

        # Compile
        compile_cmd = [
            'javac', '-encoding', 'UTF-8',
            str(pkg_dir / 'RegionWindowState.java'),
            str(pkg_dir / 'RegionWindowStateTest.java')
        ]
        res = subprocess.run(compile_cmd, cwd=str(tmp), capture_output=True, text=True)
        if res.returncode != 0:
            print("Compile error:\n" + res.stderr)
            return res.returncode

        # Run
        run_cmd = ['java', '-cp', '.', 'vn.antcontainer.RegionWindowStateTest']
        res = subprocess.run(run_cmd, cwd=str(tmp), capture_output=True, text=True)
        if res.returncode == 0:
            print(res.stdout.strip())
            return 0
        else:
            print("Test execution error:\n" + res.stderr)
            return res.returncode

if __name__ == '__main__':
    sys.exit(main())
