#pragma once

#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/native_window.h>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <vector>

#include "libretro.h"

enum class VideoFilter : int {
    Nearest = 0,
    Bilinear = 1,
    Sharp = 2,
    Crt = 3,
    Lcd = 4,
    Count = 5,
};

class VideoOutput {
public:
    ~VideoOutput();

    void setWindow(ANativeWindow* window);
    void setPixelFormat(retro_pixel_format format);
    void setFilter(int filter);
    void present(const void* data, unsigned width, unsigned height, size_t pitch);
    void redraw();
    void releaseRenderer();
    bool capture(std::vector<uint32_t>& pixels, unsigned& width, unsigned& height);

private:
    void convert(const void* data, unsigned width, unsigned height, size_t pitch);
    void render();
    bool ensureSurface();
    bool ensureContext();
    void destroySurface();
    void destroyContext();
    GLuint program(VideoFilter filter);

    std::mutex windowMutex_;
    ANativeWindow* pendingWindow_ = nullptr;
    bool windowChanged_ = false;

    std::mutex frameMutex_;
    std::vector<uint32_t> frame_;
    unsigned frameWidth_ = 0;
    unsigned frameHeight_ = 0;
    bool frameDirty_ = false;
    retro_pixel_format format_ = RETRO_PIXEL_FORMAT_0RGB1555;

    std::atomic<int> filter_{static_cast<int>(VideoFilter::Sharp)};

    ANativeWindow* window_ = nullptr;
    EGLDisplay display_ = EGL_NO_DISPLAY;
    EGLConfig config_ = nullptr;
    EGLContext context_ = EGL_NO_CONTEXT;
    EGLSurface surface_ = EGL_NO_SURFACE;
    GLuint texture_ = 0;
    GLuint programs_[static_cast<int>(VideoFilter::Count)]{};
    unsigned textureWidth_ = 0;
    unsigned textureHeight_ = 0;
};
