#include "video_output.h"

#include <cstring>

VideoOutput::~VideoOutput() {
    setWindow(nullptr);
}

void VideoOutput::setWindow(ANativeWindow* window) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (window_ != nullptr) {
        ANativeWindow_release(window_);
    }
    window_ = window;
    width_ = 0;
    height_ = 0;
}

void VideoOutput::setPixelFormat(retro_pixel_format format) {
    std::lock_guard<std::mutex> lock(mutex_);
    format_ = format;
    width_ = 0;
    height_ = 0;
}

void VideoOutput::present(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (data == nullptr || width == 0 || height == 0) {
        return;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    if (window_ == nullptr) {
        return;
    }

    int32_t targetFormat = format_ == RETRO_PIXEL_FORMAT_XRGB8888 ? WINDOW_FORMAT_RGBX_8888 : WINDOW_FORMAT_RGB_565;
    if (width != width_ || height != height_ || targetFormat != windowFormat_) {
        ANativeWindow_setBuffersGeometry(window_, static_cast<int32_t>(width), static_cast<int32_t>(height), targetFormat);
        width_ = width;
        height_ = height;
        windowFormat_ = targetFormat;
    }

    ANativeWindow_Buffer buffer;
    if (ANativeWindow_lock(window_, &buffer, nullptr) != 0) {
        return;
    }

    const auto* src = static_cast<const uint8_t*>(data);
    auto* dst = static_cast<uint8_t*>(buffer.bits);
    unsigned rows = height < static_cast<unsigned>(buffer.height) ? height : static_cast<unsigned>(buffer.height);
    unsigned cols = width < static_cast<unsigned>(buffer.width) ? width : static_cast<unsigned>(buffer.width);

    switch (format_) {
        case RETRO_PIXEL_FORMAT_XRGB8888: {
            for (unsigned y = 0; y < rows; ++y) {
                const auto* s = reinterpret_cast<const uint32_t*>(src + y * pitch);
                auto* d = reinterpret_cast<uint32_t*>(dst + static_cast<size_t>(y) * buffer.stride * 4);
                for (unsigned x = 0; x < cols; ++x) {
                    uint32_t p = s[x];
                    d[x] = 0xFF000000u | ((p & 0x000000FFu) << 16) | (p & 0x0000FF00u) | ((p & 0x00FF0000u) >> 16);
                }
            }
            break;
        }
        case RETRO_PIXEL_FORMAT_RGB565: {
            for (unsigned y = 0; y < rows; ++y) {
                std::memcpy(dst + static_cast<size_t>(y) * buffer.stride * 2, src + y * pitch, cols * 2);
            }
            break;
        }
        default: {
            for (unsigned y = 0; y < rows; ++y) {
                const auto* s = reinterpret_cast<const uint16_t*>(src + y * pitch);
                auto* d = reinterpret_cast<uint16_t*>(dst + static_cast<size_t>(y) * buffer.stride * 2);
                for (unsigned x = 0; x < cols; ++x) {
                    uint16_t p = s[x];
                    d[x] = static_cast<uint16_t>(((p & 0x7FE0u) << 1) | ((p & 0x0200u) >> 4) | (p & 0x001Fu));
                }
            }
            break;
        }
    }

    ANativeWindow_unlockAndPost(window_);
}
