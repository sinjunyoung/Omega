#pragma once

#include <android/native_window.h>
#include <cstddef>
#include <cstdint>
#include <mutex>

#include "libretro.h"

class VideoOutput {
public:
    ~VideoOutput();

    void setWindow(ANativeWindow* window);
    void setPixelFormat(retro_pixel_format format);
    void present(const void* data, unsigned width, unsigned height, size_t pitch);

private:
    std::mutex mutex_;
    ANativeWindow* window_ = nullptr;
    retro_pixel_format format_ = RETRO_PIXEL_FORMAT_0RGB1555;
    unsigned width_ = 0;
    unsigned height_ = 0;
    int32_t windowFormat_ = 0;
};
