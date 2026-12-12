#ifndef APPFORGE_PTY_CHILD_GUARD_H
#define APPFORGE_PTY_CHILD_GUARD_H

#include <errno.h>
#include <limits.h>
#include <pthread.h>
#include <signal.h>
#include <string.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>

/* Process-local owner identities, never persisted. A PID alone is not an
 * authority. Keep the exited child unreaped until the guarded final wait,
 * serializing actual reaping with all signal requests. */
#define PTY_GUARD_CAPACITY 128
struct pty_guard_slot { pid_t pid; int token; int waiting; };
static struct pty_guard_slot pty_guard_slots[PTY_GUARD_CAPACITY];
static pthread_mutex_t pty_guard_mutex = PTHREAD_MUTEX_INITIALIZER;
static int pty_guard_next = 0;

/* All slot access is under pty_guard_mutex. */
static struct pty_guard_slot *pty_guard_find(pid_t pid, int token) {
    if (pid <= 0 || token <= 0) return NULL;
    for (int i=0; i<PTY_GUARD_CAPACITY; ++i)
        if (pty_guard_slots[i].pid==pid && pty_guard_slots[i].token==token)
            return &pty_guard_slots[i];
    return NULL;
}
static int pty_guard_register(pid_t pid) {
    int token=0;
    if (pid<=0) return 0;
    pthread_mutex_lock(&pty_guard_mutex);
    if (pty_guard_next<INT_MAX) {
        int free_slot=-1;
        int duplicate=0;
        for (int i=0; i<PTY_GUARD_CAPACITY; ++i) {
            if (pty_guard_slots[i].pid==pid) duplicate=1;
            if (pty_guard_slots[i].pid==0 && free_slot<0) free_slot=i;
        }
        if (!duplicate && free_slot>=0) {
            token=++pty_guard_next;
            pty_guard_slots[free_slot]=(struct pty_guard_slot){pid,token,0};
        }
    }
    pthread_mutex_unlock(&pty_guard_mutex);
    return token;
}
static int pty_guard_observe(pid_t pid, siginfo_t *info, int flags) {
    int rc;
    memset(info,0,sizeof(*info));
    do {rc=waitid(P_PID,(id_t)pid,info,flags);} while(rc<0 && errno==EINTR);
    return rc;
}
static void pty_guard_terminate(pid_t pid, int token) {
    pthread_mutex_lock(&pty_guard_mutex);
    struct pty_guard_slot *slot=pty_guard_find(pid, token);
    siginfo_t info;
    if (slot && pty_guard_observe(pid,&info,WEXITED|WNOWAIT|WNOHANG)==0 && info.si_pid==0) {
        /* The owned child cannot be reaped by our waiter under this lock. */
        (void)kill(-pid, SIGHUP);
        (void)kill(-pid, SIGTERM);
        (void)kill(pid, SIGTERM);
    }
    pthread_mutex_unlock(&pty_guard_mutex);
}
static int pty_guard_wait(pid_t pid, int token) {
    pthread_mutex_lock(&pty_guard_mutex);
    struct pty_guard_slot *slot=pty_guard_find(pid, token);
    if (!slot || slot->waiting) {
        pthread_mutex_unlock(&pty_guard_mutex);
        return 255;
    }
    slot->waiting=1;
    pthread_mutex_unlock(&pty_guard_mutex);

    siginfo_t info;
    int rc=pty_guard_observe(pid,&info,WEXITED | WNOWAIT);
    pthread_mutex_lock(&pty_guard_mutex);
    slot=pty_guard_find(pid, token);
    int status=0;
    pid_t result=-1;
    if (slot) {
        if (rc==0 && info.si_pid==pid) {
            do {result=waitpid(pid,&status,0);} while(result<0 && errno==EINTR);
        }
        *slot=(struct pty_guard_slot){0,0,0};
    }
    pthread_mutex_unlock(&pty_guard_mutex);
    if (result!=pid) return 255;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128+WTERMSIG(status);
    return 255;
}
/* Only for JNI spawn-result failure, before any waiter can own the child. */
static void pty_guard_abort(pid_t pid, int token) {
    pthread_mutex_lock(&pty_guard_mutex);
    struct pty_guard_slot *slot=pty_guard_find(pid, token);
    siginfo_t info;
    if (slot && !slot->waiting) {
        if (pty_guard_observe(pid,&info,WEXITED|WNOWAIT|WNOHANG)==0 && info.si_pid==0) {
            (void)kill(-pid,SIGKILL);
            (void)kill(pid,SIGKILL);
        }
        int status;
        pid_t result;
        do {result=waitpid(pid,&status,0);} while(result<0 && errno==EINTR);
        *slot=(struct pty_guard_slot){0,0,0};
    }
    pthread_mutex_unlock(&pty_guard_mutex);
}
#endif
