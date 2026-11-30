"""Run ObsoleteGameBundles host test."""
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC_BUNDLE = ROOT / 'Bcore' / 'src' / 'main' / 'java' / 'top' / 'niunaijun' / 'blackbox' / 'utils' / 'ObsoleteGameBundles.java'
TEST_FILE = ROOT / 'tools' / 'tests' / 'ObsoleteGameBundlesTest.java'

def main():
    with tempfile.TemporaryDirectory(prefix='ant-bundle-test-') as tmpdir:
        tmp = Path(tmpdir)
        # Copy sources ensuring package structure
        pkg_dir = tmp / 'top' / 'niunaijun' / 'blackbox' / 'utils'
        pkg_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(SRC_BUNDLE, pkg_dir / 'ObsoleteGameBundles.java')
        shutil.copy2(TEST_FILE, tmp / 'ObsoleteGameBundlesTest.java')

        # Compile
        compile_cmd = [
            'javac', '-encoding', 'UTF-8',
            str(pkg_dir / 'ObsoleteGameBundles.java'),
            str(tmp / 'ObsoleteGameBundlesTest.java')
        ]
        res = subprocess.run(compile_cmd, cwd=str(tmp), capture_output=True, text=True)
        if res.returncode != 0:
            print("Compile error:\n" + res.stderr)
            return res.returncode

        # Run
        run_cmd = ['java', '-cp', '.', 'ObsoleteGameBundlesTest']
        res = subprocess.run(run_cmd, cwd=str(tmp), capture_output=True, text=True)
        if res.returncode == 0:
            print(res.stdout.strip())
            return 0
        else:
            print("Test execution error:\n" + res.stderr)
            return res.returncode

if __name__ == '__main__':
    sys.exit(main())
