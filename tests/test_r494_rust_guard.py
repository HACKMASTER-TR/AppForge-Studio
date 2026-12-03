"""Run with python -m unittest discover -s tests -p test_r494_rust_guard.py."""
import pathlib
import os
import socket
import runpy
from unittest.mock import patch
import subprocess
import sys
import unittest

GUARD = pathlib.Path(__file__).resolve().parents[1] / "android-app/app/src/main/assets/device-build/r493-offline-exec.py"

class RustGuardTest(unittest.TestCase):
    def test_stdio_pipe_without_fstat(self):
        guard = runpy.run_path(str(GUARD))
        r, w = os.pipe()
        try:
            with patch("os.fstat", side_effect=PermissionError(1, "denied")):
                guard["check_stdio"](r)
                guard["check_stdio"](w)
        finally:
            os.close(r)
            os.close(w)

    def test_inherited_socket_rejected(self):
        guard = runpy.run_path(str(GUARD))
        a, b = socket.socketpair()
        try:
            with self.assertRaisesRegex(RuntimeError, "inherited socket"):
                guard["check_stdio"](a.fileno())
        finally:
            a.close()
            b.close()

    def test_high_descriptor_is_closed(self):
        r, w = os.pipe()
        try:
            p = subprocess.run([sys.executable, str(GUARD),
                "test ! -e /proc/self/fd/%d && printf CLOSED" % w],
                pass_fds=(w,), capture_output=True, text=True)
            self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
            self.assertIn("CLOSED", p.stdout)
        finally:
            os.close(r)
            os.close(w)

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
