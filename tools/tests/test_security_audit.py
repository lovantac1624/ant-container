"""Regression tests for strict exported Android component auditing."""
import importlib.util
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('security_audit', ROOT / 'tools/security_audit.py')
audit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(audit)


class ManifestAuditTests(unittest.TestCase):
    def check(self, xml):
        with TemporaryDirectory() as temp:
            path = Path(temp) / 'AndroidManifest.xml'
            path.write_text(xml, encoding='utf-8')
            return audit.audit_manifest_file(path)

    def manifest(self, components, permission=''):
        return ('''<manifest xmlns:android="http://schemas.android.com/apk/res/android">
            %s
            <application>%s</application></manifest>''' % (permission, components))

    def test_proxy_provider_exposed_without_permission_fails(self):
        xml = self.manifest('<provider android:name=".proxy.ProxyContentProvider$P0" android:exported="true"/>')
        self.assertEqual(1, len(self.check(xml)))

    def test_generic_proxy_activity_is_not_whitelisted(self):
        xml = self.manifest('<activity android:name=".proxy.ProxyActivity$P0" android:exported="true"/>')
        self.assertEqual(1, len(self.check(xml)))

    def test_unprotected_exported_receiver_fails(self):
        xml = self.manifest('<receiver android:name=".BadReceiver" android:exported="true"/>')
        self.assertEqual(1, len(self.check(xml)))

    def test_unknown_platform_permission_does_not_count_as_protected(self):
        xml = self.manifest('<service android:name=".BadService" android:exported="true" android:permission="android.permission.INTERNET"/>')
        self.assertEqual(1, len(self.check(xml)))

    def test_signature_protected_component_passes(self):
        permission = '<permission android:name="com.example.INTERNAL" android:protectionLevel="signature" />'
        xml = self.manifest('<provider android:name=".Private" android:exported="true" android:permission="com.example.INTERNAL"/>', permission)
        self.assertFalse(self.check(xml))

    def test_job_scheduler_bound_service_passes(self):
        xml = self.manifest('<service android:name=".Jobs" android:exported="true" android:permission="android.permission.BIND_JOB_SERVICE"/>')
        self.assertFalse(self.check(xml))

    def test_launcher_passes_but_plain_main_action_does_not(self):
        launcher = '''<activity android:name=".Home" android:exported="true"><intent-filter>
                  <action android:name="android.intent.action.MAIN"/>
                  <category android:name="android.intent.category.LAUNCHER"/>
                  </intent-filter></activity>'''
        not_launcher = '<activity android:name=".Entry" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/></intent-filter></activity>'
        self.assertFalse(self.check(self.manifest(launcher)))
        self.assertEqual(1, len(self.check(self.manifest(not_launcher))))

    def test_provider_exported_not_explicit_is_rejected(self):
        self.assertEqual(1, len(self.check(self.manifest('<provider android:name=".Missing"/>'))))

    def test_incomplete_manifest_fails(self):
        self.assertEqual(1, len(self.check('<manifest><application>')))

    def test_ci_requires_merged_manifest_after_build(self):
        # The --require-merged CLI option is mandatory in CI after assembleDebug.
        # A source-only scan cannot validate the manifest merged by AGP.
        with TemporaryDirectory() as folder:
            root = Path(folder)
            (root / 'container/src/main').mkdir(parents=True)
            (root / 'container/src/main/AndroidManifest.xml').write_text(
                self.manifest('<activity android:name=".Main" android:exported="false"/>')
                .replace('<application>', '<application android:allowBackup="false">'))
            findings, has_merged = audit.audit_manifests(root)
            self.assertFalse(findings)
            self.assertFalse(has_merged)

    def test_production_source_bootstrap_guards(self):
        xml = (ROOT / 'Bcore/src/main/AndroidManifest.xml').read_text()
        source = (ROOT / 'Bcore/src/main/java/top/niunaijun/blackbox/proxy/ProxyContentProvider.java').read_text()
        self.assertIn('android:exported="false"', xml)
        self.assertIn('ProcessBootstrapPolicy.enforceHostUid(Binder.getCallingUid(), Process.myUid())', source)
        self.assertIn('appConfig == null', source)
        self.assertIn('ProcessBootstrapPolicy.validateConfig(', source)
        self.assertFalse(audit.audit_manifest_file(ROOT / 'Bcore/src/main/AndroidManifest.xml'))


if __name__ == '__main__':
    unittest.main()
