#include <jni.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <linux/fs.h>
#include <errno.h>
#include <string.h>
#if defined(__has_include)
#if __has_include(<linux/fsverity.h>)
#include <linux/fsverity.h>
#define APPFORGE_HAVE_FSVERITY 1
#endif
#endif

static jboolean clone_regular(JNIEnv *env, jstring source, jstring target, int durable) {
    const char *src = (*env)->GetStringUTFChars(env, source, 0);
    if (!src) return JNI_FALSE;
    const char *dst = (*env)->GetStringUTFChars(env, target, 0);
    if (!dst) { (*env)->ReleaseStringUTFChars(env, source, src); return JNI_FALSE; }
    int in = open(src, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    int out = -1, ok = 0;
    struct stat st;
    if (in >= 0 && fstat(in, &st) == 0 && S_ISREG(st.st_mode)) {
        out = open(dst, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
        if (out >= 0) ok = ioctl(out, FICLONE, in) == 0 && fchmod(out, st.st_mode & 0777) == 0 && (!durable || fsync(out) == 0);
    }
    if (out >= 0) { close(out); if (!ok) unlink(dst); }
    if (in >= 0) close(in);
    (*env)->ReleaseStringUTFChars(env, target, dst);
    (*env)->ReleaseStringUTFChars(env, source, src);
    return ok ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT jboolean JNICALL Java_com_appforge_studio_build_RuntimeFileClone_cloneFile(JNIEnv *env, jobject self, jstring source, jstring target) {
    (void)self;
    return clone_regular(env, source, target, 1);
}

/* Only unpublished, disposable diagnostic clones may omit the durability flush. */
JNIEXPORT jboolean JNICALL Java_com_appforge_studio_build_RuntimeFileClone_cloneScratchFile(JNIEnv *env, jobject self, jstring source, jstring target) {
    (void)self;
    return clone_regular(env, source, target, 0);
}
JNIEXPORT jlong JNICALL Java_com_appforge_studio_build_RuntimeFileClone_allocated(JNIEnv *env, jobject self, jstring path) {
    (void)self;
    const char *p = (*env)->GetStringUTFChars(env, path, 0);
    if (!p) return -1;
    struct stat st;
    jlong result = lstat(p, &st) == 0 ? (jlong)st.st_blocks * 512 : -1;
    (*env)->ReleaseStringUTFChars(env, path, p);
    return result;
}

JNIEXPORT jboolean JNICALL Java_com_appforge_studio_build_RuntimeFileClone_syncPath(JNIEnv *env, jobject self, jstring path, jboolean directory) {
    (void)self;
    const char *p = (*env)->GetStringUTFChars(env, path, 0);
    if (!p) return JNI_FALSE;
    int fd = open(p, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | (directory ? O_DIRECTORY : 0));
    int ok = fd >= 0 && fsync(fd) == 0;
    if (fd >= 0) close(fd);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return ok ? JNI_TRUE : JNI_FALSE;
}

/* Diagnostic only, on an app-created disposable regular file. Do not bypass
 * Android permissions, change SELinux policy or attempt privileged operations.
 * 0 means enable, measurement and write-open rejection were all observed.
 * Negative values identify the failed phase; positive values are enable errno. */
JNIEXPORT jint JNICALL Java_com_appforge_studio_build_RuntimeFileClone_probeVerityFile(JNIEnv *env, jobject self, jstring path) {
    (void)self;
#ifndef APPFORGE_HAVE_FSVERITY
    (void)env; (void)path;
    return -1;
#else
    const char *p = (*env)->GetStringUTFChars(env, path, 0);
    if (!p) return -2;
    int fd = open(p, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    int result = -2;
    struct stat st;
    if (fd >= 0 && fstat(fd, &st) == 0 && S_ISREG(st.st_mode) && st.st_nlink == 1 && st.st_size == 8192) {
        struct fsverity_enable_arg arg;
        memset(&arg, 0, sizeof(arg));
        arg.version = 1;
        arg.hash_algorithm = FS_VERITY_HASH_ALG_SHA256;
        arg.block_size = 4096;
        if (ioctl(fd, FS_IOC_ENABLE_VERITY, &arg) != 0) {
            result = errno;
        } else {
            unsigned char storage[sizeof(struct fsverity_digest) + 64] __attribute__((aligned(8)));
            memset(storage, 0, sizeof(storage));
            struct fsverity_digest *digest = (struct fsverity_digest *)storage;
            digest->digest_size = 64;
            if (ioctl(fd, FS_IOC_MEASURE_VERITY, digest) != 0 ||
                digest->digest_algorithm != FS_VERITY_HASH_ALG_SHA256 || digest->digest_size != 32) {
                result = -3;
            } else {
                int writer = open(p, O_WRONLY | O_CLOEXEC | O_NOFOLLOW);
                if (writer >= 0) {
                    close(writer);
                    result = -4;
                } else {
                    result = (errno == EPERM || errno == EACCES) ? 0 : -5;
                }
            }
        }
    }
    if (fd >= 0) close(fd);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return result;
#endif
}
