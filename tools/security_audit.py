#!/usr/bin/env python3
"""Fail-closed *static* Android manifest / repository security audit.

This is not a penetration test. Source manifests are checked even when no Android SDK
is installed; when available, merged app manifests are checked as well. Runtime IPC
and OS-specific behavior still require on-device tests.
"""

import argparse
import os
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ANDROID_NS = '{http://schemas.android.com/apk/res/android}'

SECRET_PATTERNS = [
    (r'-----BEGIN [A-Z ]*PRIVATE KEY-----', 'Hardcoded private key'),
    (r'(?i)(api_key|apikey|secret_key|secretkey|access_token)\s*=\s*["\'][A-Za-z0-9_\-]{20,}["\']', 'API key / secret token'),
    (r'ghp_[A-Za-z0-9]{36}', 'GitHub personal access token'),
    (r'AIza[0-9A-Za-z-_]{35}', 'Google API key'),
]
IGNORE_DIRS = {'.git', 'build', '.gradle', 'node_modules', 'backup_stable', 'backup_scrcpy_keepalive_stable'}
IGNORE_EXTS = {'.png', '.jpg', '.jpeg', '.webp', '.jar', '.aar', '.class', '.apk', '.zip'}

# Framework-only binder entrypoints require specific protected platform permissions.
# A generic android.permission.* is *not* assumed to be a privileged permission.
SYSTEM_BINDINGS = {
    ('service', 'android.permission.BIND_ACCESSIBILITY_SERVICE'),
    ('service', 'android.permission.BIND_JOB_SERVICE'),
    ('service', 'android.permission.BIND_VPN_SERVICE'),
}
COMPONENT_TAGS = ('activity', 'service', 'receiver', 'provider', 'activity-alias')


def scan_for_secrets(root=ROOT):
    print('[1/3] Scanning source files for credentials...')
    findings = []
    count = 0
    for directory, subdirs, files in os.walk(root):
        subdirs[:] = [d for d in subdirs if d not in IGNORE_DIRS]
        for name in files:
            path = Path(directory) / name
            if path.suffix.lower() in IGNORE_EXTS or path.name == 'security_audit.py':
                continue
            count += 1
            try:
                content = path.read_text(encoding='utf-8', errors='ignore')
            except OSError as e:
                findings.append(f'Cannot scan {path}: {e}')
                continue
            for pattern, desc in SECRET_PATTERNS:
                for m in re.finditer(pattern, content):
                    findings.append(f'{desc}: {path.relative_to(root)}:{content.count(chr(10), 0, m.start()) + 1}')
    print(f'      Scanned {count} files.')
    return findings


def _attr(el, name):
    return el.get(ANDROID_NS + name)


def _has_launcher_intent(component):
    for intent in component.findall('intent-filter'):
        actions = {_attr(a, 'name') for a in intent.findall('action')}
        categories = {_attr(c, 'name') for c in intent.findall('category')}
        if ('android.intent.action.MAIN' in actions
                and 'android.intent.category.LAUNCHER' in categories):
            return True
    return False


def _signature_permissions(manifest):
    return {
        _attr(permission, 'name')
        for permission in manifest.findall('permission')
        if 'signature' in (_attr(permission, 'protectionLevel') or '').split('|')
    }


def audit_manifest_file(path, extra_signature_permissions=()):
    """Return actionable findings, never silently exempt components by class name."""
    findings = []
    try:
        manifest = ET.parse(path).getroot()
    except (ET.ParseError, OSError) as error:
        return [f'{path}: cannot parse manifest: {error}']
    app = manifest.find('application')
    if app is None:
        return findings

    signature_permissions = _signature_permissions(manifest) | set(extra_signature_permissions)
    for component in app:
        if component.tag not in COMPONENT_TAGS:
            continue
        name = _attr(component, 'name') or '<unnamed>'
        exported = _attr(component, 'exported')
        permission = _attr(component, 'permission') or _attr(app, 'permission')
        if exported is None:
            if component.findall('intent-filter') or component.tag == 'provider':
                findings.append(f'{path}: {component.tag} {name} has no explicit android:exported')
            continue
        if exported not in ('true', 'false'):
            findings.append(f'{path}: {component.tag} {name} has invalid android:exported={exported}')
            continue
        if exported == 'false':
            continue
        # The publicly accessible launcher is the sole unprotected public entrypoint.
        if component.tag in ('activity', 'activity-alias') and _has_launcher_intent(component):
            continue
        if (component.tag, permission) in SYSTEM_BINDINGS:
            continue
        if permission and (permission in signature_permissions or permission == '${applicationId}.permission.INTERNAL'
                           and '${applicationId}.permission.INTERNAL' in signature_permissions):
            continue
        findings.append(f'{path}: exported {component.tag} {name} is not protected by a known signature/system permission'
                        + (f' (declares {permission})' if permission else ' (no permission)'))
    return findings


def _source_manifests(root):
    return sorted(root.glob('*/src/main/AndroidManifest.xml'))


def _merged_manifests(root):
    base = root / 'container' / 'build' / 'intermediates'
    paths = []
    for branch in ('merged_manifests', 'merged_manifest'):
        paths.extend((base / branch).glob('**/AndroidManifest.xml'))
    return sorted(set(paths))


def audit_manifests(root=ROOT):
    print('[2/3] Auditing ALL exported manifest components...')
    findings = []
    source_manifests = _source_manifests(root)
    if not source_manifests:
        return [f'{root}: no Android source manifests found'], False
    # Manifest placeholders can be shared between app + library after merge.
    signature_permissions = set()
    for manifest_path in source_manifests:
        try:
            signature_permissions.update(_signature_permissions(ET.parse(manifest_path).getroot()))
        except (ET.ParseError, OSError):
            pass
    merged_manifests = _merged_manifests(root)
    for path in source_manifests + merged_manifests:
        issues = audit_manifest_file(path, signature_permissions)
        findings.extend(issues)
        print(f'      {path.relative_to(root)}: {len(issues)} issue(s)')
    if not merged_manifests:
        print('      [INFO] Merged app manifest not present; source-only static audit.')
    else:
        print(f'      [INFO] Checked {len(merged_manifests)} merged manifest(s).')
    return findings, bool(merged_manifests)


def audit_dangerous_configs(root=ROOT):
    print('[3/3] Checking backup/debuggable policy...')
    findings = []
    app_manifest = root / 'container' / 'src' / 'main' / 'AndroidManifest.xml'
    try:
        tree = ET.parse(app_manifest)
        app = tree.getroot().find('application')
    except (OSError, ET.ParseError) as e:
        return [f'Cannot parse {app_manifest}: {e}']
    if app is None:
        return ['Missing application element in app manifest']
    if _attr(app, 'debuggable') == 'true':
        findings.append('App manifest hardcodes debuggable=true')
    if _attr(app, 'allowBackup') != 'false':
        findings.append('App manifest must explicitly disable backup (allowBackup=false)')
    return findings


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--require-merged', action='store_true',
                        help='Fail when no merged APK manifest is present (required after build in CI)')
    args = parser.parse_args(argv)
    print('Ant Container — static security audit (NOT a guarantee of runtime security)')
    issues = scan_for_secrets()
    manifest_issues, merged_checked = audit_manifests()
    issues.extend(manifest_issues)
    if args.require_merged and not merged_checked:
        issues.append('Merged app manifest missing; build the debug APK before auditing')
    issues.extend(audit_dangerous_configs())
    for issue in issues:
        print(f'      [FAIL] {issue}')
    if issues:
        print(f'Security audit: FAILED — {len(issues)} static issue(s).')
        return 1
    print('Security audit: PASSED — static checks only; runtime IPC testing is still required.'
          + ('' if merged_checked else ' Merged manifest was not checked.'))
    return 0


if __name__ == '__main__':
    sys.exit(main())
