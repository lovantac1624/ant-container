"""Host-standalone regression for bootstrap IPC policy (no Android SDK needed)."""
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'Bcore/src/main/java/top/niunaijun/blackbox/proxy/ProcessBootstrapPolicy.java'
TEST = ROOT / 'tools/tests/ProcessBootstrapPolicyHostTest.java'


def main():
    with TemporaryDirectory(prefix='ant-ipc-policy-') as folder:
        for cmd in (["javac", "-encoding", "UTF-8", "-d", folder, str(SRC), str(TEST)],
                    ["java", "-cp", folder, "top.niunaijun.blackbox.proxy.ProcessBootstrapPolicyHostTest"]):
            result = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True)
            if result.returncode:
                print(result.stdout, result.stderr, file=sys.stderr)
                return result.returncode
            if result.stdout.strip():
                print(result.stdout.strip())
    return 0


if __name__ == '__main__':
    sys.exit(main())
