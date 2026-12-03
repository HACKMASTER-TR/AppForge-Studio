"""Run with python -m unittest discover -s tests -p test_r494_rust_guard.py."""
import pathlib
import subprocess
import sys
import unittest

GUARD = pathlib.Path(__file__).resolve().parents[1] / "android-app/app/src/main/assets/device-build/r493-offline-exec.py"

class RustGuardTest(unittest.TestCase):
    def test_guard_allows_local_command(self):
        p = subprocess.run([sys.executable, str(GUARD), "printf R494_LOCAL_OK"],
                           capture_output=True, text=True)
        self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
        self.assertIn("R493_RUST_SOCKET_FILTER=PASS", p.stdout)
        self.assertIn("R494_LOCAL_OK", p.stdout)

    def test_invalid_command_count_fails_closed(self):
        p = subprocess.run([sys.executable, str(GUARD)], capture_output=True, text=True)
        self.assertNotEqual(p.returncode, 0)
        self.assertNotIn("R493_RUST_SOCKET_FILTER=PASS", p.stdout)

if __name__ == "__main__":
    unittest.main()
