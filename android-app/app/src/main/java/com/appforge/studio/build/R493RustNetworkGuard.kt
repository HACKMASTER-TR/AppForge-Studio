package com.appforge.studio.build

import com.appforge.studio.terminal.ShellEscaper

/** Guard is installed and probed in each guest before project execution. */
internal object R493RustNetworkGuard {
    const val ASSET = "r493-offline-exec.py"
    const val PASS = "R493_RUST_SOCKET_FILTER=PASS"
    fun command(command: String, offline: Boolean): String =
        if (offline) "/usr/bin/python3.12 -I -S /workspace/runtime/" + ASSET + " " + ShellEscaper.quote(command)
        else command
    fun witnessed(output: String): Boolean = output.lineSequence().any { it.trim() == PASS }
}
