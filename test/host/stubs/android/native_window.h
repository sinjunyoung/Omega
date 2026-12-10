#pragma once
#include <cstdint>
struct ANativeWindow;
typedef struct { int32_t width, height, stride, format; void* bits; uint32_t reserved[6]; } ANativeWindow_Buffer;
enum { WINDOW_FORMAT_RGBA_8888=1, WINDOW_FORMAT_RGBX_8888=2, WINDOW_FORMAT_RGB_565=4 };
void ANativeWindow_release(ANativeWindow*);
int32_t ANativeWindow_setBuffersGeometry(ANativeWindow*, int32_t, int32_t, int32_t);
int32_t ANativeWindow_lock(ANativeWindow*, ANativeWindow_Buffer*, void*);
int32_t ANativeWindow_unlockAndPost(ANativeWindow*);
