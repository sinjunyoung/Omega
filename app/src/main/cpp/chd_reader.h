#ifndef OMEGA_CHD_READER_H
#define OMEGA_CHD_READER_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct omega_chd omega_chd;

omega_chd *omega_chd_open(const char *path);

/* Takes ownership of [fd] (closed on failure too). */
omega_chd *omega_chd_open_fd(int fd);

int omega_chd_is_cd(const omega_chd *image);

int omega_chd_read_sector(omega_chd *image, uint32_t lba, uint8_t *out);

void omega_chd_close(omega_chd *image);

#ifdef __cplusplus
}
#endif

#endif
