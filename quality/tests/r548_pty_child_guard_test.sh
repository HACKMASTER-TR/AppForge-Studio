#!/usr/bin/env bash
set -euo pipefail
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
cat > "$root/test.c" <<'C'
#define _POSIX_C_SOURCE 200809L
#include <assert.h>
#include <stdio.h>
#include "pty_child_guard.h"
struct wait_args { pid_t pid; int token; int status; };
static void *wait_thread(void *opaque) {
    struct wait_args *a=opaque;
    a->status=pty_guard_wait(a->pid,a->token);
    return NULL;
}
int main(void) {
    pid_t child=fork();
    assert(child>=0);
    if(child==0){_exit(42);}
    int token=pty_guard_register(child);
    assert(token>0);
    assert(pty_guard_wait(child,token)==42);
    assert(pty_guard_wait(child,token)==255);
    pty_guard_terminate(child,token);
    child=fork();
    assert(child>=0);
    if(child==0){for(;;)pause();}
    int next=pty_guard_register(child);
    assert(next>token);
    /* A stale token must not signal even a real currently owned PID. */
    pty_guard_terminate(child,token);
    assert(kill(child,0)==0);
    assert(pty_guard_wait(child,token)==255);
    struct wait_args a={child,next,-1};
    pthread_t thread;
    assert(pthread_create(&thread,NULL,wait_thread,&a)==0);
    pty_guard_terminate(child,next);
    assert(pthread_join(thread,NULL)==0);
    assert(a.status==128+SIGTERM);
    pty_guard_terminate(child,next);
    child=fork();
    assert(child>=0);
    if(child==0){for(;;)pause();}
    int last=pty_guard_register(child);
    assert(last>next);
    pty_guard_abort(child,last);
    assert(pty_guard_wait(child,last)==255);
    assert(waitpid(child,NULL,WNOHANG)==-1 && errno==ECHILD);
    puts("R548_PTY_CHILD_OWNERSHIP=PASS");
    return 0;
}
C
cc -std=c17 -Wall -Wextra -Werror -pthread -I android-app/app/src/main/cpp "$root/test.c" -o "$root/test"
timeout 20 "$root/test"
