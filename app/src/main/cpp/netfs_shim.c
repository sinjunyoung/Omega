// Network folder games run in place: a core opens /omega-net/<share>/<path> like any file.
//
// This library is loaded RTLD_GLOBAL and linked -z global (as libomega_tmpfile.so), so the cores
// dlopen'd after it bind open/fopen/stat/access to these definitions. A path under /omega-net/ is
// served by NetFds (Kotlin): open hands back a StorageManager proxy fd whose reads come from the
// share through a block cache, so read, pread, lseek and fstat work on it as on a local file. Every
// other path goes straight to the real libc function.
//
// What does not work on such an fd, by Android's SELinux policy for app fuse files: opening it again
// by /proc/self/fd/N and mmap. Writes are refused (EROFS): saves go to the save folder, not the share.

#define _GNU_SOURCE
// The fortified inline open/openat of bionic's headers would clash with the definitions here.
#undef _FORTIFY_SOURCE
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <limits.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#define EXPORT __attribute__((visibility("default")))
#define TAG "OmegaNetFs"

static const char kPrefix[] = "/omega-net/";

static JavaVM* g_vm;
static jclass g_class;
static jmethodID g_open;
static jmethodID g_stat;
static pthread_key_t g_detach;
static pthread_once_t g_once = PTHREAD_ONCE_INIT;

static int is_net(const char* path) {
    return path != NULL && strncmp(path, kPrefix, sizeof(kPrefix) - 1) == 0;
}

static void detach_thread(void* vm) {
    if (vm != NULL) {
        (*(JavaVM*)vm)->DetachCurrentThread((JavaVM*)vm);
    }
}

static void make_key(void) {
    pthread_key_create(&g_detach, detach_thread);
}

// The calling thread's JNIEnv; a core's own thread is attached once and detached when it ends.
static JNIEnv* env(void) {
    if (g_vm == NULL) {
        return NULL;
    }
    JNIEnv* result = NULL;
    jint status = (*g_vm)->GetEnv(g_vm, (void**)&result, JNI_VERSION_1_6);
    if (status == JNI_OK) {
        return result;
    }
    if (status != JNI_EDETACHED || (*g_vm)->AttachCurrentThread(g_vm, (void*)&result, NULL) != JNI_OK) {
        return NULL;
    }
    pthread_once(&g_once, make_key);
    pthread_setspecific(g_detach, g_vm);
    return result;
}

// Paths from cores can carry "//" or "/./"; NetFds wants the plain form.
static void normalize(const char* path, char* out, size_t size) {
    size_t length = 0;
    for (const char* p = path; *p != '\0' && length + 1 < size; p++) {
        if (*p == '/' && length > 0 && out[length - 1] == '/') {
            continue;
        }
        if (*p == '.' && length > 0 && out[length - 1] == '/' && (p[1] == '/' || p[1] == '\0')) {
            p += (p[1] == '/') ? 1 : 0;
            continue;
        }
        out[length++] = *p;
    }
    while (length > 1 && out[length - 1] == '/') {
        length--;
    }
    out[length] = '\0';
}

static jstring java_path(JNIEnv* e, const char* path) {
    char clean[PATH_MAX];
    normalize(path, clean, sizeof(clean));
    return (*e)->NewStringUTF(e, clean);
}

// A new fd reading the network file, or -1 with errno set.
EXPORT int omega_netfs_open(const char* path) {
    JNIEnv* e = env();
    if (e == NULL || g_class == NULL) {
        errno = EIO;
        return -1;
    }
    jstring value = java_path(e, path);
    jint fd = (*e)->CallStaticIntMethod(e, g_class, g_open, value);
    (*e)->DeleteLocalRef(e, value);
    if ((*e)->ExceptionCheck(e)) {
        (*e)->ExceptionClear(e);
        errno = EIO;
        return -1;
    }
    if (fd < 0) {
        errno = -fd;
        return -1;
    }
    return fd;
}

static int net_stat(const char* path, struct stat* out) {
    JNIEnv* e = env();
    if (e == NULL || g_class == NULL) {
        errno = EIO;
        return -1;
    }
    jstring value = java_path(e, path);
    jlongArray result = (jlongArray)(*e)->CallStaticObjectMethod(e, g_class, g_stat, value);
    (*e)->DeleteLocalRef(e, value);
    if ((*e)->ExceptionCheck(e)) {
        (*e)->ExceptionClear(e);
        errno = EIO;
        return -1;
    }
    if (result == NULL) {
        errno = ENOENT;
        return -1;
    }
    jlong fields[3] = {0, 0, 0};
    (*e)->GetLongArrayRegion(e, result, 0, 3, fields);
    (*e)->DeleteLocalRef(e, result);
    memset(out, 0, sizeof(*out));
    out->st_mode = fields[0] ? (S_IFDIR | 0555) : (S_IFREG | 0444);
    out->st_nlink = 1;
    out->st_uid = getuid();
    out->st_gid = getgid();
    out->st_size = fields[1];
    out->st_blksize = 4096;
    out->st_blocks = (fields[1] + 511) / 512;
    out->st_mtim.tv_sec = fields[2] / 1000;
    out->st_mtim.tv_nsec = (fields[2] % 1000) * 1000000;
    out->st_atim = out->st_mtim;
    out->st_ctim = out->st_mtim;
    return 0;
}

static int net_open_flags(const char* path, int flags) {
    if ((flags & O_ACCMODE) != O_RDONLY || (flags & (O_CREAT | O_TRUNC)) != 0) {
        errno = EROFS;
        return -1;
    }
    if (flags & O_DIRECTORY) {
        errno = ENOTDIR;
        return -1;
    }
    return omega_netfs_open(path);
}

static void* real(const char* name) {
    void* function = dlsym(RTLD_NEXT, name);
    if (function == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "no libc %s: %s", name, dlerror());
    }
    return function;
}

typedef int (*open_t)(const char*, int, ...);
typedef int (*open2_t)(const char*, int);
typedef int (*openat_t)(int, const char*, int, ...);
typedef int (*openat2_t)(int, const char*, int);
typedef FILE* (*fopen_t)(const char*, const char*);
typedef int (*stat_t)(const char*, struct stat*);
typedef int (*stat64_t)(const char*, struct stat64*);
typedef int (*fstatat_t)(int, const char*, struct stat*, int);
typedef int (*fstatat64_t)(int, const char*, struct stat64*, int);
typedef int (*access_t)(const char*, int);
typedef int (*faccessat_t)(int, const char*, int, int);
typedef char* (*realpath_t)(const char*, char*);

#define REAL(type, name) \
    static type real_##name = NULL; \
    if (real_##name == NULL) real_##name = (type)real(#name)

static mode_t mode_of(int flags, va_list args) {
    return (flags & (O_CREAT | O_TMPFILE)) ? (mode_t)va_arg(args, int) : 0;
}

EXPORT int open(const char* path, int flags, ...) {
    va_list args;
    va_start(args, flags);
    mode_t mode = mode_of(flags, args);
    va_end(args);
    if (is_net(path)) {
        return net_open_flags(path, flags);
    }
    REAL(open_t, open);
    return real_open(path, flags, mode);
}

EXPORT int open64(const char* path, int flags, ...) {
    va_list args;
    va_start(args, flags);
    mode_t mode = mode_of(flags, args);
    va_end(args);
    if (is_net(path)) {
        return net_open_flags(path, flags);
    }
    REAL(open_t, open64);
    return real_open64(path, flags, mode);
}

EXPORT int __open_2(const char* path, int flags) {
    if (is_net(path)) {
        return net_open_flags(path, flags);
    }
    REAL(open2_t, __open_2);
    return real___open_2(path, flags);
}

EXPORT int openat(int directory, const char* path, int flags, ...) {
    va_list args;
    va_start(args, flags);
    mode_t mode = mode_of(flags, args);
    va_end(args);
    if (is_net(path)) {
        return net_open_flags(path, flags);
    }
    REAL(openat_t, openat);
    return real_openat(directory, path, flags, mode);
}

EXPORT int openat64(int directory, const char* path, int flags, ...) {
    va_list args;
    va_start(args, flags);
    mode_t mode = mode_of(flags, args);
    va_end(args);
    if (is_net(path)) {
        return net_open_flags(path, flags);
    }
    REAL(openat_t, openat64);
    return real_openat64(directory, path, flags, mode);
}

EXPORT int __openat_2(int directory, const char* path, int flags) {
    if (is_net(path)) {
        return net_open_flags(path, flags);
    }
    REAL(openat2_t, __openat_2);
    return real___openat_2(directory, path, flags);
}

static FILE* net_fopen(const char* path, const char* mode) {
    if (strpbrk(mode, "wa+") != NULL) {
        errno = EROFS;
        return NULL;
    }
    int fd = omega_netfs_open(path);
    if (fd < 0) {
        return NULL;
    }
    FILE* file = fdopen(fd, "rb");
    if (file == NULL) {
        int saved = errno;
        close(fd);
        errno = saved;
    }
    return file;
}

EXPORT FILE* fopen(const char* path, const char* mode) {
    if (is_net(path)) {
        return net_fopen(path, mode);
    }
    REAL(fopen_t, fopen);
    return real_fopen(path, mode);
}

EXPORT FILE* fopen64(const char* path, const char* mode) {
    if (is_net(path)) {
        return net_fopen(path, mode);
    }
    REAL(fopen_t, fopen64);
    return real_fopen64(path, mode);
}

EXPORT int stat(const char* path, struct stat* out) {
    if (is_net(path)) {
        return net_stat(path, out);
    }
    REAL(stat_t, stat);
    return real_stat(path, out);
}

EXPORT int lstat(const char* path, struct stat* out) {
    if (is_net(path)) {
        return net_stat(path, out);
    }
    REAL(stat_t, lstat);
    return real_lstat(path, out);
}

EXPORT int stat64(const char* path, struct stat64* out) {
    if (is_net(path)) {
        return net_stat(path, (struct stat*)out);
    }
    REAL(stat64_t, stat64);
    return real_stat64(path, out);
}

EXPORT int lstat64(const char* path, struct stat64* out) {
    if (is_net(path)) {
        return net_stat(path, (struct stat*)out);
    }
    REAL(stat64_t, lstat64);
    return real_lstat64(path, out);
}

EXPORT int fstatat(int directory, const char* path, struct stat* out, int flags) {
    if (is_net(path)) {
        return net_stat(path, out);
    }
    REAL(fstatat_t, fstatat);
    return real_fstatat(directory, path, out, flags);
}

EXPORT int fstatat64(int directory, const char* path, struct stat64* out, int flags) {
    if (is_net(path)) {
        return net_stat(path, (struct stat*)out);
    }
    REAL(fstatat64_t, fstatat64);
    return real_fstatat64(directory, path, out, flags);
}

static int net_access(const char* path, int mode) {
    struct stat info;
    if (net_stat(path, &info) != 0) {
        return -1;
    }
    if (mode & W_OK) {
        errno = EROFS;
        return -1;
    }
    return 0;
}

EXPORT int access(const char* path, int mode) {
    if (is_net(path)) {
        return net_access(path, mode);
    }
    REAL(open2_t, access);
    return real_access(path, mode);
}

EXPORT int faccessat(int directory, const char* path, int mode, int flags) {
    if (is_net(path)) {
        return net_access(path, mode);
    }
    REAL(faccessat_t, faccessat);
    return real_faccessat(directory, path, mode, flags);
}

// libc's realpath walks the path with lstat calls of its own, which do not come here.
EXPORT char* realpath(const char* path, char* resolved) {
    if (is_net(path)) {
        struct stat info;
        if (net_stat(path, &info) != 0) {
            return NULL;
        }
        char clean[PATH_MAX];
        normalize(path, clean, sizeof(clean));
        if (resolved == NULL) {
            return strdup(clean);
        }
        strcpy(resolved, clean);
        return resolved;
    }
    REAL(realpath_t, realpath);
    return real_realpath(path, resolved);
}

// Called by libomega_libretro.so after loading this library, with NetFds' static methods.
EXPORT void omega_netfs_init(JavaVM* vm, jclass type, jmethodID openMethod, jmethodID statMethod) {
    g_vm = vm;
    g_class = type;
    g_open = openMethod;
    g_stat = statMethod;
}
