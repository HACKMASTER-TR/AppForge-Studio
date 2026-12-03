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

def stage(name, fn):
    try:
        return fn()
    except Exception as exc:
        raise RuntimeError(name + ': ' + str(exc)) from exc

def check_stdio(fd):
    # SO_TYPE checks the real descriptor without PRoot's stat path handling.
    libc = ctypes.CDLL(None, use_errno=True)
    libc.getsockopt.argtypes = [ctypes.c_int, ctypes.c_int, ctypes.c_int,
                               ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint)]
    libc.getsockopt.restype = ctypes.c_int
    kind = ctypes.c_int()
    length = ctypes.c_uint(ctypes.sizeof(kind))
    rc = libc.getsockopt(fd, socket.SOL_SOCKET, socket.SO_TYPE,
                         ctypes.byref(kind), ctypes.byref(length))
    if rc == 0:
        raise RuntimeError('inherited socket on stdio')
    err = ctypes.get_errno()
    if err == errno.ENOTSOCK or (err == errno.EBADF and fd == 0):
        return
    # If the device restricts getsockopt, retain the original stat proof.
    try:
        mode = os.fstat(fd).st_mode
    except OSError as exc:
        raise RuntimeError('SO_TYPE errno %d; fstat: %s' % (err, exc)) from exc
    if stat.S_ISSOCK(mode):
        raise RuntimeError('inherited socket on stdio')

def close_range_all():
    libc = ctypes.CDLL(None, use_errno=True)
    libc.syscall.restype = ctypes.c_long
    result = libc.syscall(ctypes.c_long(436), ctypes.c_uint(3),
                          ctypes.c_uint(0xffffffff), ctypes.c_uint(0))
    if result != 0:
        raise OSError(ctypes.get_errno(), 'close_range')

def close_proc_fds():
    for name in os.listdir('/proc/self/fd'):
        fd = int(name)
        if fd > 2:
            try:
                os.close(fd)
            except OSError as e:
                if e.errno != errno.EBADF:
                    raise RuntimeError('close fd %d: %s' % (fd, e)) from e

def close_inherited():
    for fd in range(3):
        stage('STDIO_%d' % fd, lambda fd=fd: check_stdio(fd))
    # Prefer the kernel's whole-table operation, avoiding procfs emulation.
    try:
        close_range_all()
    except OSError as first:
        try:
            close_proc_fds()
        except Exception as second:
            raise RuntimeError('CLOSE_RANGE: %s; PROC_FD: %s' % (first, second)) from second

def install():
    arch, sock, pair, denied = ARCH[platform.machine()]
    stage('FD_CLEANUP', close_inherited)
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
    libc.prctl.argtypes = [ctypes.c_int, ctypes.c_ulong, ctypes.c_ulong,
                          ctypes.c_ulong, ctypes.c_ulong]
    if libc.prctl(38, 1, 0, 0, 0) != 0:
        raise OSError(ctypes.get_errno(), 'PR_SET_NO_NEW_PRIVS')
    if libc.prctl(22, 2, ctypes.addressof(program), 0, 0) != 0:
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

def pipe_probe():
    # Cargo can use anonymous pipes. A device may additionally restrict
    # socketpair; that is not evidence that direct network access is allowed.
    r, w = os.pipe()
    try:
        os.write(w, b'OK')
        if os.read(r, 2) != b'OK':
            raise RuntimeError('local pipe failed')
    finally:
        os.close(r); os.close(w)

def descendant_probe():
    # Avoid subprocess/vfork/posix_spawn interactions with PRoot tracing.
    pid = os.fork()
    if pid == 0:
        try:
            os.execv(sys.executable, [sys.executable, '-I', '-S', '-c',
                'import socket,errno\nfor f in (socket.AF_INET,socket.AF_INET6,socket.AF_UNIX):\n try: s=socket.socket(f,socket.SOCK_STREAM)\n except OSError as e:\n  assert e.errno==errno.EPERM\n else:\n  s.close();raise RuntimeError("socket allowed after exec")'])
        except BaseException as exc:
            print('R494_CHILD_EXEC: ' + str(exc), file=sys.stderr, flush=True)
        os._exit(78)
    _, status = os.waitpid(pid, 0)
    if not os.WIFEXITED(status) or os.WEXITSTATUS(status) != 0:
        raise RuntimeError('descendant socket denial not verified: wait status ' + str(status))

if __name__ == '__main__':
    try:
        if len(sys.argv) != 2:
            raise ValueError('exactly one command required')
        stage('FILTER_INSTALL', install)
        stage('DIRECT_SOCKET_PROBE', probe)
        stage('LOCAL_PIPE_PROBE', pipe_probe)
        stage('DESCENDANT_PROBE', descendant_probe)
        print('R493_RUST_SOCKET_FILTER=PASS', flush=True)
        stage('COMMAND_EXEC', lambda: os.execv('/bin/sh', ['/bin/sh', '-c', sys.argv[1]]))
    except Exception as exc:
        print('R493_RUST_SOCKET_FILTER=FAIL: ' + str(exc), file=sys.stderr, flush=True)
        sys.exit(78)
