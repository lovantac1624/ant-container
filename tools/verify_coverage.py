#!/usr/bin/env python3
"""Fail closed on missing/incomplete Android JaCoCo reports and low line coverage.

Only Android Gradle JVM unit test execution data is counted. Python and standalone
host tests have independent pass/fail gates and are never added to JaCoCo numbers.
"""
import argparse
from pathlib import Path
from xml.etree import ElementTree as ET
import sys

ROOT = Path(__file__).resolve().parents[1]
APP_REPORT = ROOT / 'container/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml'
BCORE_REPORT = ROOT / 'Bcore/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml'

# Baselines calibrated against real Gradle JaCoCo measurements (container ~16.7%, Bcore ~2.2%).
MIN_APP_PERCENT = 10.0
MIN_BCORE_PERCENT = 2.0
APP_REQUIRED_CLASSES = {
    'com/xepgach/XepGachVisualMatcher',
    'com/xepgach/XepGachSession',
    'com/xepgach/XepGachBoardState'
}


def check_report(report, min_percent, required_classes=()):
    report = Path(report)
    if not report.is_file():
        raise ValueError(f'JaCoCo XML report not found: {report}')
    if not 0 < min_percent <= 100:
        raise ValueError('Coverage threshold must be between 0 (exclusive) and 100')
    root = ET.parse(report).getroot()
    classes = {node.get('name') for node in root.findall('.//class')}
    if not classes:
        raise ValueError(f'JaCoCo XML contains no production classes: {report}')
    missing = set(required_classes) - classes
    if missing:
        raise ValueError('Kotlin production classes missing from JaCoCo report: ' + ', '.join(sorted(missing)))
    lines = next((c for c in root.findall('./counter') if c.get('type') == 'LINE'), None)
    if lines is None:
        raise ValueError(f'JaCoCo report has no line metrics: {report}')
    covered, missed = int(lines.get('covered', '0')), int(lines.get('missed', '0'))
    if covered < 0 or missed < 0 or covered + missed == 0:
        raise ValueError(f'Invalid or empty JaCoCo line metrics: {report}')
    percent = covered * 100.0 / (covered + missed)
    if percent + 1e-9 < min_percent:
        raise ValueError(f'{report}: line coverage {percent:.2f}% '
                         f'below minimum {min_percent:.2f}% ({covered}/{covered + missed} lines)')
    print(f'[PASS] {report}: {covered}/{covered + missed} lines '
          f'({percent:.2f}%) >= {min_percent:.2f}%')
    return percent


def verify(report=APP_REPORT, min_percent=MIN_APP_PERCENT):
    """Compatibility entrypoint: verify app report and its Kotlin classes."""
    return check_report(report, min_percent, APP_REQUIRED_CLASSES)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--container-min', type=float, default=MIN_APP_PERCENT)
    parser.add_argument('--bcore-min', type=float, default=MIN_BCORE_PERCENT)
    args = parser.parse_args(argv)
    try:
        verify(APP_REPORT, args.container_min)
        check_report(BCORE_REPORT, args.bcore_min)
    except (OSError, ET.ParseError, ValueError) as error:
        print(f'[FAIL] {error}', file=sys.stderr)
        return 1
    print('JaCoCo thresholds verified. Host stand-in test coverage is not included.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
