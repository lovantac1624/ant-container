"""Coverage regression tests for both Kotlin inclusion and non-zero thresholds."""
import importlib.util
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('verify_coverage', ROOT / 'tools/verify_coverage.py')
coverage = importlib.util.module_from_spec(spec)
spec.loader.exec_module(coverage)


class CoverageTests(unittest.TestCase):
    def report(self, include_session=True, covered=1, missed=9):
        classes = '<class name="com/xepgach/XepGachVisualMatcher"/>'
        classes += '<class name="com/xepgach/XepGachBoardState"/>'
        if include_session:
            classes += '<class name="com/xepgach/XepGachSession"/>'
        return (f'<report name="app"><package name="com/xepgach">{classes}</package>'
                f'<counter type="LINE" missed="{missed}" covered="{covered}"/></report>')

    def test_includes_kotlin_classes(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / 'report.xml'
            path.write_text(self.report())
            self.assertEqual(10.0, coverage.verify(path))

    def test_fails_for_missing_kotlin_class(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / 'report.xml'
            path.write_text(self.report(False))
            with self.assertRaisesRegex(ValueError, 'Kotlin production classes missing'):
                coverage.verify(path)

    def test_rejects_coverage_below_threshold(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / 'report.xml'
            path.write_text(self.report(covered=1, missed=999))
            with self.assertRaisesRegex(ValueError, 'below minimum'):
                coverage.verify(path, min_percent=1.0)

    def test_rejects_no_lines_even_with_class_names(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / 'report.xml'
            path.write_text(self.report(covered=0, missed=0))
            with self.assertRaisesRegex(ValueError, 'Invalid or empty'):
                coverage.verify(path)

    def test_valid_bcore_report_uses_same_threshold(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / 'report.xml'
            path.write_text('<report><package name="foo"><class name="foo/Bar"/></package>'
                            '<counter type="LINE" missed="99" covered="1"/></report>')
            self.assertEqual(1.0, coverage.check_report(path, min_percent=1.0))

    def test_missing_report_is_a_failure(self):
        with TemporaryDirectory() as folder:
            with self.assertRaisesRegex(ValueError, 'not found'):
                coverage.check_report(Path(folder) / 'missing.xml', 1.0)


if __name__ == '__main__':
    unittest.main()
