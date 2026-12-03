#!/usr/bin/env python3
"""Deny direct socket creation in Rust workers and descendants.
Not a general filesystem, IPC, or hostile same-UID sandbox."""
import ctypes
import errno
import os
import platform
import socket
import stat
import sys

class Filter(ctypes.Structure):
    _fields_ = [('code', ctypes.c_ushort), ('jt', ctypes.c_ubyte),
                ('jf', ctypes.c_ubyte), ('k', ctypes.c_uint32)]

class Program(ctypes.Structure):
    _fields_ = [('len', ctypes.c_ushort), ('filter', ctypes.POINTER(Filter))]

# Linux seccomp_data: nr at 0, arch at 4, args[0] at 16.
ARCH = {
    'aarch64': (0xc00000b7, 198, 199, (200, 201, 202, 203, 242, 425, 426, 427, 117, 271, 438)),
    'x86_64': (0xc000003e, 41, 53, (42, 43, 49, 50, 288, 425, 426, 427, 101, 311, 438)),
}
DENY = 0x00050000 | errno.EPERM
ALLOW = 0x7fff0000

def install():
    arch, sock, pair, denied = ARCH[platform.machine()]
    for fd in range(3):
        if stat.S_ISSOCK(os.fstat(fd).st_mode):
            raise RuntimeError('inherited socket on stdio')
    for name in os.listdir('/proc/self/fd'):
        fd = int(name)
        if fd > 2:
            try:
                os.close(fd)
            except OSError as e:
                if e.errno != errno.EBADF:
                    raise
    code = [Filter(0x20, 0, 0, 4), Filter(0x15, 1, 0, arch), Filter(0x06, 0, 0, DENY),
            Filter(0x20, 0, 0, 0)]
    if arch == 0xc000003e:
        code += [Filter(0x45, 0, 1, 0x40000000), Filter(0x06, 0, 0, DENY)]
    for nr in (sock, *denied):
        code += [Filter(0x15, 0, 1, nr), Filter(0x06, 0, 0, DENY)]
    # Anonymous local socketpair remains available for Cargo jobserver IPC.
    code += [Filter(0x15, 0, 3, pair), Filter(0x20, 0, 0, 16),
             Filter(0x15, 1, 0, socket.AF_UNIX), Filter(0x06, 0, 0, DENY),
             Filter(0x06, 0, 0, ALLOW)]
    array = (Filter * len(code))(*code)
    program = Program(len(code), array)
    libc = ctypes.CDLL(None, use_errno=True)
    libc.prctl.restype = ctypes.c_int
    if libc.prctl(38, 1, 0, 0, 0) != 0:
        raise OSError(ctypes.get_errno(), 'PR_SET_NO_NEW_PRIVS')
    if libc.prctl(22, 2, ctypes.byref(program), 0, 0) != 0:
        raise OSError(ctypes.get_errno(), 'PR_SET_SECCOMP')

def probe():
    for family in (socket.AF_INET, socket.AF_INET6, socket.AF_UNIX):
        try:
            sock = socket.socket(family, socket.SOCK_STREAM)
        except OSError as e:
            if e.errno != errno.EPERM:
                raise
        else:
            sock.close()
            raise RuntimeError('socket filter not enforced')
    a, b = socket.socketpair()
    try:
        a.send(b'OK')
        if b.recv(2) != b'OK':
            raise RuntimeError('local IPC failed')
    finally:
        a.close(); b.close()

if __name__ == '__main__':
    try:
        if len(sys.argv) != 2:
            raise ValueError('exactly one command required')
        install()
        probe()
        import subprocess
        subprocess.run([sys.executable, '-I', '-S', '-c',
            'import socket,errno\nfor f in (socket.AF_INET,socket.AF_INET6,socket.AF_UNIX):\n try: s=socket.socket(f,socket.SOCK_STREAM)\n except OSError as e:\n  assert e.errno==errno.EPERM\n else:\n  s.close();raise RuntimeError("socket allowed after exec")'], check=True)
        print('R493_RUST_SOCKET_FILTER=PASS', flush=True)
        os.execv('/bin/sh', ['/bin/sh', '-c', sys.argv[1]])
    except Exception as exc:
        print('R493_RUST_SOCKET_FILTER=FAIL: ' + str(exc), file=sys.stderr, flush=True)
        sys.exit(78)
