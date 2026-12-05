"""Exercise the actual manager with mocked network, clipboard and build core."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

MANAGER = Path(__file__).resolve().parents[2] / 'scripts/appforge-build-manager.sh'


class ReceiptTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.home = self.root / 'home'
        self.state = self.home / '.appforge-build-manager'
        self.state.mkdir(parents=True)
        self.bin = self.root / 'bin'
        self.bin.mkdir()
        self.manager = self.root / MANAGER.name
        shutil.copyfile(MANAGER, self.manager)
        self.manifest = self.root / 'manifest.json'
        self.manifest.write_text(json.dumps(dict(schema=1, source='a'*40,
            profile='appforgeR539UnifiedEngineCandidate', versionCode=685,
            versionName='v159', sourceVersionName='v159', studioTests=1064,
            htmlTests=6, requiredDex='-')))
        self.stub('git', "printf '%040d\\trefs/heads/candidate/r539-unified-stable-engines\\n' 0\n")
        self.stub('curl', 'while [ "$1" != -o ]; do shift; done\ncp "$MOCK_MANIFEST" "$2"\n')
        self.stub('termux-clipboard-set', 'cat > "$MOCK_CLIPBOARD"\n')
        core = self.root / 'appforge-build-core.sh'
        core.write_text('printf "%s\\n" "$@" > "$MOCK_CORE"\nexit 77\n')
        self.env = dict(os.environ, HOME=str(self.home), PATH=str(self.bin)+':'+os.environ['PATH'],
            MOCK_MANIFEST=str(self.manifest), MOCK_CLIPBOARD=str(self.root/'clipboard'),
            MOCK_CORE=str(self.root/'core'))

    def stub(self, name, source):
        p = self.bin/name
        p.write_text('#!/bin/sh\nset -eu\n'+source)
        p.chmod(0o700)

    def run_manager(self, mode):
        return subprocess.run(['bash', str(self.manager), mode], env=self.env,
            text=True, capture_output=True, timeout=15)

    def assert_build(self, reason):
        r = self.run_manager('build')
        self.assertEqual(r.returncode, 77, r.stderr)
        self.assertIn('APK_CACHE=MISS REASON='+reason, r.stdout)
        self.assertIn('BUILD_ACTION=build TARGET=v159/685', r.stdout)
        self.assertNotIn('VERIFIED_APK=NOT_AVAILABLE_OR_CHANGED', r.stdout)
        self.assertNotIn('Traceback', r.stderr)
        self.assertFalse((self.root/'clipboard').exists())
        self.assertEqual((self.root/'core').read_text().splitlines(),
            ['build', 'a'*40, 'appforgeR539UnifiedEngineCandidate', '685', 'v159', 'v159', '1064', '6', '-'])

    def test_first_build(self):
        self.assert_build('NO_RECEIPT')

    def test_invalid_receipt_build(self):
        (self.state/'latest.json').write_text('bad json')
        self.assert_build('INVALID_RECEIPT_OR_APK')

    def test_retry_without_apk(self):
        r = self.run_manager('retry-install')
        self.assertEqual(r.returncode, 1)
        self.assertIn('VERIFIED_APK=NOT_AVAILABLE_OR_CHANGED', r.stdout)
        self.assertIn('REASON=NO_RECEIPT', (self.root/'clipboard').read_text())
        self.assertFalse((self.root/'core').exists())

    def test_verify_invalid_receipt(self):
        (self.state/'latest.json').write_text('{}')
        r = self.run_manager('verify')
        self.assertEqual(r.returncode, 1)
        self.assertIn('REASON=INVALID_RECEIPT_OR_APK', (self.root/'clipboard').read_text())
        self.assertNotIn('Traceback', r.stderr)

    def test_preflight_ignores_receipt(self):
        r = self.run_manager('preflight')
        self.assertEqual(r.returncode, 77, r.stderr)
        self.assertNotIn('APK_CACHE=', r.stdout)
        self.assertFalse((self.root/'clipboard').exists())
        self.assertEqual((self.root/'core').read_text().splitlines()[0], 'preflight')


if __name__ == '__main__':
    unittest.main()
