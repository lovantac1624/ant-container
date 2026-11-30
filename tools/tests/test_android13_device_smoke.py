"""Fast offline parser tests: no adb, no device required."""
import importlib.util
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('android13_device_smoke', ROOT / 'tools/android13_device_smoke.py')
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


class SmokeParsingTests(unittest.TestCase):
    def test_meminfo_summary_formats(self):
        self.assertEqual(54321, smoke.mem_pss_kb('TOTAL PSS: 54,321 TOTAL RSS: 12345'))
        self.assertEqual(1234, smoke.mem_pss_kb('     TOTAL  1,234  5 6\n'))
        self.assertIsNone(smoke.mem_pss_kb('no PSS reported'))

    def test_cpuinfo_aggregates_host_subprocesses(self):
        data = ('  10% 555/vn.antcontainer.experimental: 4% user\n'
                '   3.5% 777/vn.antcontainer.experimental:p0: 2% user\n'
                '   99% 999/com.other: 9% user')
        self.assertEqual(13.5, smoke.cpu_percent(data))
        self.assertIsNone(smoke.cpu_percent('no CPU samples'))


if __name__ == '__main__':
    unittest.main()
