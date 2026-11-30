#!/usr/bin/env python3
"""Non-root Android 13 connected-device smoke/soak probe for Ant Container.

Run only after installing a debug APK on a device you control. Guest login and
app switching remain manual observations; this script does NOT claim to validate
credentials or gameplay. Output contains process IDs and aggregate metrics only.
"""
import argparse
import csv
import json
import re
import shlex
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

HOST = 'vn.antcontainer.experimental'


def adb(serial, *args, timeout=25):
    command = ['adb'] + (['-s', serial] if serial else []) + list(args)
    result = subprocess.run(command, capture_output=True, text=True, timeout=timeout)
    return result.returncode, result.stdout.strip(), result.stderr.strip()


def shell(serial, *args, timeout=25):
    return adb(serial, 'shell', ' '.join(shlex.quote(s) for s in args), timeout=timeout)


def mem_pss_kb(output):
    match = re.search(r'^\s*TOTAL PSS:\s*([\d,]+)', output, re.MULTILINE)
    if match:
        return int(match.group(1).replace(',', ''))
    # Older Android meminfo summary: TOTAL  12345 ...
    match = re.search(r'^\s*TOTAL\s+([\d,]+)\s+', output, re.MULTILINE)
    return int(match.group(1).replace(',', '')) if match else None


def cpu_percent(output, package=HOST):
    total = 0.0
    found = False
    for line in output.splitlines():
        if re.search(r'\d+/' + re.escape(package) + r'(?::[^:\s]+)?(?::\s|\s|$)', line):
            match = re.search(r'([\d.]+)%', line)
            if match:
                total += float(match.group(1))
                found = True
    return round(total, 2) if found else None


def probe_external_uid(serial, package):
    authority = package + '.proxy_content_provider_0'
    code, stdout, stderr = shell(serial, 'content', 'call', '--uri',
                                 'content://' + authority, '--method', '_Black_|_init_process_')
    combined = (stdout + '\n' + stderr).lower()
    denied = any(s in combined for s in (
        'permission denial', 'securityexception', 'not exported', 'access denied',
        'failed to find provider', 'no provider found', 'could not find provider'))
    if not denied:
        raise RuntimeError('Cannot establish external UID denial. Inspect adb output manually: '
                           + combined[:350] + f' (exit={code})')
    print('[PASS] shell UID cannot call private bootstrap provider')


def instrument(serial, package):
    test_package = package + '.test'
    status, _, _ = shell(serial, 'pm', 'path', test_package)
    if status != 0:
        raise RuntimeError('Instrumentation test APK is not installed: ' + test_package)
    code, out, err = shell(serial, 'am', 'instrument', '-w',
                           test_package + '/androidx.test.runner.AndroidJUnitRunner', timeout=120)
    if code != 0 or 'FAILURES' in out or 'INSTRUMENTATION_FAILED' in out or 'OK (2 tests)' not in out:
        raise RuntimeError(f'Android instrumentation failed ({code}):\n{out[-1800:]}\n{err[-300:]}')
    print('[PASS] connected bootstrap provider tests: 2/2')


def run(args):
    package = args.package
    code, api, err = shell(args.serial, 'getprop', 'ro.build.version.sdk')
    if code or api != '33':
        raise RuntimeError(f'Android 13 (API 33) required, detected {api!r}: {err}')
    code, model, _ = shell(args.serial, 'getprop', 'ro.product.model')
    code, path, _ = shell(args.serial, 'pm', 'path', package)
    if code or not path.startswith('package:'):
        raise RuntimeError(f'{package} not installed on Android 13 device')
    print(f'Android 13 device: {model}, host: {package}')
    probe_external_uid(args.serial, package)
    if args.instrument:
        instrument(args.serial, package)
    if args.launch:
        code, out, err = shell(args.serial, 'am', 'start', '-W', '-n',
                               package + '/vn.antcontainer.MainActivity')
        if code or ('Error:' in out) or ('Exception' in out):
            raise RuntimeError('MainActivity failed to start: ' + out + '\n' + err)
        print('[PASS] MainActivity launch accepted by ActivityManager')

    report_dir = Path(args.report_dir).resolve()
    report_dir.mkdir(parents=True, exist_ok=True)
    rows = []
    deadline = time.monotonic() + args.duration_minutes * 60
    print('Monitoring host; manually open a guest, sign in using test credentials, '
          'switch apps, resume guest, and check region isolation. This probe cannot grade those steps.')
    while True:
        code, stdout, _ = shell(args.serial, 'pidof', package)
        host_pid = stdout if code == 0 and re.fullmatch(r'[\d\s]+', stdout) else ''
        _, mem, _ = shell(args.serial, 'dumpsys', 'meminfo', package)
        _, cpu, _ = shell(args.serial, 'dumpsys', 'cpuinfo')
        _, ps, _ = shell(args.serial, 'ps', '-A', '-o', 'PID,NAME')
        subprocesses = sorted({line.strip().split()[-1]
                               for line in ps.splitlines() if package + ':p' in line})
        row = {'utc': datetime.now(timezone.utc).isoformat(),
               'host_pid': host_pid,
               'guest_process_count': len(subprocesses),
               'pss_kb': mem_pss_kb(mem),
               'cpu_percent': cpu_percent(cpu, package)}
        rows.append(row)
        print(f"{row['utc']}: pid={host_pid or 'ABSENT'} guest={row['guest_process_count']} "
              f"PSS={row['pss_kb']}KB CPU={row['cpu_percent']}%", flush=True)
        if time.monotonic() >= deadline:
            break
        time.sleep(min(args.interval_seconds, max(0, deadline - time.monotonic())))

    with (report_dir / 'samples.csv').open('w', newline='', encoding='utf-8') as file:
        writer = csv.DictWriter(file, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    pids = [row['host_pid'] for row in rows if row['host_pid']]
    pid_changes = sum(a != b for a, b in zip(pids, pids[1:]))
    absent = sum(not row['host_pid'] for row in rows)
    summary = {
        'device_model': model, 'api': 33, 'package': package,
        'samples': len(rows), 'host_missing_samples': absent,
        'host_pid_changes': pid_changes,
        'max_pss_kb': max((r['pss_kb'] for r in rows if r['pss_kb'] is not None), default=None),
        'max_cpu_percent': max((r['cpu_percent'] for r in rows if r['cpu_percent'] is not None), default=None),
        'automated_smoke_pass': absent == 0 and pid_changes == 0,
        'manual_guest_login_verified': False,
        'manual_background_resume_verified': False,
        'manual_region_isolation_verified': False,
        'note': 'Manual items require user confirmation. PID stability alone cannot prove game stability.'
    }
    (report_dir / 'summary.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n')
    print(json.dumps(summary, indent=2, ensure_ascii=False))
    return 0 if summary['automated_smoke_pass'] else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', help='ADB device serial (required if multiple devices)')
    parser.add_argument('--package', default=HOST)
    parser.add_argument('--duration-minutes', type=float, default=30)
    parser.add_argument('--interval-seconds', type=float, default=30)
    parser.add_argument('--report-dir', default='device-smoke-report')
    parser.add_argument('--launch', action='store_true', help='Start MainActivity once before monitoring')
    parser.add_argument('--instrument', action='store_true', help='Run installed connected test APK')
    args = parser.parse_args()
    if args.duration_minutes <= 0 or args.interval_seconds <= 0:
        parser.error('Duration and interval must be positive')
    try:
        return run(args)
    except (OSError, subprocess.TimeoutExpired, RuntimeError) as error:
        print('[FAIL] Android 13 device smoke: ' + str(error), file=sys.stderr)
        return 1


if __name__ == '__main__':
    sys.exit(main())
