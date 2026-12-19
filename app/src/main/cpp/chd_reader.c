#include "chd_reader.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include <libchdr/chd.h>

#define CD_FRAME_SIZE 2448
#define SECTOR_SIZE 2048

struct omega_chd {
    chd_file *chd;
    FILE *file; /* set when opened from an fd: libchdr does not close it */
    uint32_t hunk_bytes;
    uint32_t total_hunks;
    uint32_t units_per_hunk;
    uint32_t unit_bytes;
    uint32_t data_offset;
    uint32_t first_frame;
    int cd;
    uint8_t *hunk;
    int64_t cached_hunk;
};

static uint32_t data_offset_for(const char *type) {
    if (strcmp(type, "MODE1_RAW") == 0) {
        return 16;
    }
    if (strcmp(type, "MODE2_RAW") == 0) {
        return 24;
    }
    if (strcmp(type, "MODE2") == 0 || strcmp(type, "MODE2_FORM_MIX") == 0) {
        return 8;
    }
    return 0;
}

/*
 * Reads the CD track list and keeps where the first data track starts. Its first sector is a disc's track one for most
 * systems; a PC Engine CD starts with an audio track (the warning not to play it in a CD player) and has its data on
 * track two. The frames of each track in the CHD are laid out as Mednafen's CDAccess_CHD reads them: a pregap kept in
 * the file ('V') comes first, a postgap after, and each track is padded to four frames.
 */
static int read_first_data_track(omega_chd *image) {
    uint32_t physical = 0;
    for (uint32_t index = 0; index < 99; index++) {
        char text[256];
        uint32_t length = 0;
        uint32_t tag = 0;
        uint8_t flags = 0;
        int track = 0;
        int frames = 0;
        int pregap = 0;
        int postgap = 0;
        int pad = 0;
        char type[32] = {0};
        char subtype[32] = {0};
        char pgtype[32] = {0};
        char pgsub[32] = {0};

        memset(text, 0, sizeof(text));
        if (chd_get_metadata(image->chd, CDROM_TRACK_METADATA2_TAG, index, text, sizeof(text) - 1, &length, &tag, &flags) == CHDERR_NONE) {
            if (sscanf(text, CDROM_TRACK_METADATA2_FORMAT, &track, type, subtype, &frames, &pregap, pgtype, pgsub, &postgap) < 4) {
                return 0;
            }
        } else if (memset(text, 0, sizeof(text)),
                   chd_get_metadata(image->chd, GDROM_TRACK_METADATA_TAG, index, text, sizeof(text) - 1, &length, &tag, &flags) == CHDERR_NONE) {
            if (sscanf(text, GDROM_TRACK_METADATA_FORMAT, &track, type, subtype, &frames, &pad, &pregap, pgtype, pgsub, &postgap) < 4) {
                return 0;
            }
        } else if (memset(text, 0, sizeof(text)),
                   chd_get_metadata(image->chd, CDROM_TRACK_METADATA_TAG, index, text, sizeof(text) - 1, &length, &tag, &flags) == CHDERR_NONE) {
            if (sscanf(text, CDROM_TRACK_METADATA_FORMAT, &track, type, subtype, &frames) < 4) {
                return 0;
            }
        } else {
            /* An audio CD has tracks but no data: still read as a CD, from its first frame. */
            return index > 0;
        }
        uint32_t in_file = (pgtype[0] == 'V') ? (uint32_t)pregap : 0;
        uint32_t start = physical + in_file;
        if (strcmp(type, "AUDIO") != 0) {
            image->data_offset = data_offset_for(type);
            image->first_frame = start;
            return 1;
        }
        physical = start + ((uint32_t)frames - in_file) + (uint32_t)postgap + ((((uint32_t)frames + 3) & ~3u) - (uint32_t)frames);
    }
    return 1;
}

static omega_chd *wrap(chd_file *chd, FILE *file);

omega_chd *omega_chd_open(const char *path) {
    chd_file *chd = NULL;
    if (chd_open(path, CHD_OPEN_READ, NULL, &chd) != CHDERR_NONE || chd == NULL) {
        return NULL;
    }
    return wrap(chd, NULL);
}

omega_chd *omega_chd_open_fd(int fd) {
    FILE *file = fdopen(fd, "rb");
    if (file == NULL) {
        close(fd);
        return NULL;
    }
    chd_file *chd = NULL;
    if (chd_open_file(file, CHD_OPEN_READ, NULL, &chd) != CHDERR_NONE || chd == NULL) {
        fclose(file);
        return NULL;
    }
    return wrap(chd, file);
}

static omega_chd *wrap(chd_file *chd, FILE *file) {
    /* From here on [file] is closed with the image, or here when there is none. */
    omega_chd *image = calloc(1, sizeof(omega_chd));
    if (image == NULL) {
        chd_close(chd);
        if (file != NULL) {
            fclose(file);
        }
        return NULL;
    }
    image->file = file;
    const chd_header *header = chd_get_header(chd);
    image->chd = chd;
    image->hunk_bytes = header->hunkbytes;
    image->total_hunks = header->totalhunks;
    image->cached_hunk = -1;
    image->cd = read_first_data_track(image);
    image->unit_bytes = image->cd ? CD_FRAME_SIZE : SECTOR_SIZE;
    image->units_per_hunk = image->hunk_bytes / image->unit_bytes;
    image->hunk = malloc(image->hunk_bytes);
    if (image->hunk == NULL || image->units_per_hunk == 0) {
        omega_chd_close(image);
        return NULL;
    }
    return image;
}

int omega_chd_is_cd(const omega_chd *image) {
    return image != NULL && image->cd;
}

int omega_chd_read_sector(omega_chd *image, uint32_t lba, uint8_t *out) {
    if (image == NULL || out == NULL) {
        return 0;
    }
    uint64_t unit = (uint64_t)lba + image->first_frame;
    uint64_t hunk = unit / image->units_per_hunk;
    if (hunk >= image->total_hunks) {
        return 0;
    }
    if ((int64_t)hunk != image->cached_hunk) {
        if (chd_read(image->chd, (uint32_t)hunk, image->hunk) != CHDERR_NONE) {
            image->cached_hunk = -1;
            return 0;
        }
        image->cached_hunk = (int64_t)hunk;
    }
    uint32_t offset = (uint32_t)(unit % image->units_per_hunk) * image->unit_bytes + (image->cd ? image->data_offset : 0);
    memcpy(out, image->hunk + offset, SECTOR_SIZE);
    return 1;
}

void omega_chd_close(omega_chd *image) {
    if (image == NULL) {
        return;
    }
    if (image->chd != NULL) {
        chd_close(image->chd);
    }
    if (image->file != NULL) {
        fclose(image->file);
    }
    free(image->hunk);
    free(image);
}
