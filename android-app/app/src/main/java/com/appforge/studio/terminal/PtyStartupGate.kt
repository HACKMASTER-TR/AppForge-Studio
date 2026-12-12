package com.appforge.studio.terminal

/** All calls are made under the owning session's lifecycle lock.
 * A closed session cannot restart. Stop during slow startup rejects handoff.
 * The starting reservation survives until the caller leaves start(). */
internal class PtyStartupGate {
    private var starting=false
    private var closed=false
    private var stopping=false
    fun begin(){
        check(!closed && !starting){"PTY startup unavailable"}
        starting=true
        stopping=false
    }
    fun requireHandoff(){
        check(starting && !closed && !stopping){"PTY startup canceled"}
    }
    fun handoff(){requireHandoff()}
    fun requestStop(){if(starting)stopping=true}
    fun finish(){starting=false;stopping=false}
    fun close(){closed=true;stopping=true}
}
