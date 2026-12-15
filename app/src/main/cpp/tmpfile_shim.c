#define _GNU_SOURCE
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/stat.h>
#include <unistd.h>

static const char* tmp_dir(void) {
    const char* dir = getenv("TMPDIR");
    return (dir != NULL && dir[0] != '\0') ? dir : "/data/local/tmp";
}

static FILE* fd_to_fp(int fd) {
    FILE* fp = fdopen(fd, "w+");
    if (fp == NULL) close(fd);
    return fp;
}

__attribute__((visibility("default"))) FILE* tmpfile(void) {
    const char* dir = tmp_dir();
    mkdir(dir, 0700);
    int fd = open(dir, O_TMPFILE | O_RDWR | O_CLOEXEC, S_IRUSR | S_IWUSR);
    if (fd >= 0) return fd_to_fp(fd);
    char path[4096];
    snprintf(path, sizeof(path), "%s/omega_tmp.XXXXXXXXXX", dir);
    fd = mkstemp(path);
    if (fd < 0) return NULL;
    unlink(path);
    return fd_to_fp(fd);
}

__attribute__((visibility("default"))) FILE* tmpfile64(void) {
    return tmpfile();
}
