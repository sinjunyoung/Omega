#pragma once

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <android/native_window.h>
#include <atomic>
#include <memory>
#include <string>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <vector>

#include "libretro.h"
#include "libretro_vulkan.h"
#include "shader_chain.h"
#include "vulkan_bridge.h"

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
    void setSecondaryWindow(ANativeWindow* window);
    void setCrop(int output, float x0, float y0, float x1, float y1);
    void setPlacement(int piece, float x0, float y0, float x1, float y1);
    void setSplit(bool enabled);
    bool setHardware(retro_hw_render_callback* callback);
    void requestSharedContext();
    bool usesSharedContext() const;
    bool makeCoreCurrent();
    bool hardware() const { return hardware_; }
    bool beginFrame(unsigned maxWidth, unsigned maxHeight);
    void setPixelFormat(retro_pixel_format format);
    void setFilter(int filter);
    void setSourceScale(int scale);
    void setShader(std::shared_ptr<const ShaderConfig> config);
    void setShaderParameter(const std::string& name, float value);
    int shaderState() const { return shaderState_.load(); }
    std::string shaderError();
    void present(const void* data, unsigned width, unsigned height, size_t pitch);
    void redraw();
    void releaseRenderer();
    void destroyHardwareContext();
    bool capture(std::vector<uint32_t>& pixels, unsigned& width, unsigned& height);
    void setVulkanNegotiation(const retro_hw_render_context_negotiation_interface_vulkan* negotiation);
    const retro_hw_render_interface_vulkan* vulkanInterface() const;
    void releaseVulkan();

private:
    void convert(const void* data, unsigned width, unsigned height, size_t pitch);
    void render();
    bool ensureSurface();
    bool ensureContext();
    void destroySurface();
    void destroyContext();
    GLuint program(VideoFilter filter);
    bool makeCurrent();
    void syncCoreFrame();
    void destroyCoreContext();
    bool ensureSecondarySurface();
    void destroySecondarySurface();
    void draw(EGLSurface target, int output, VideoFilter filter, GLuint source, const GLfloat* base, unsigned sourceWidth, unsigned sourceHeight, const float* crop, const float* placement, bool clear);
    void applyShader();
    bool ensureFramebuffer(unsigned width, unsigned height);
    void destroyFramebuffer();
    void resetState();
    bool captureHardware(std::vector<uint32_t>& pixels, unsigned& width, unsigned& height);
    static uintptr_t currentFramebuffer();
    static retro_proc_address_t procAddress(const char* symbol);
    bool importVulkanFrame();
    void destroyVulkanImage();
    bool waitOnGpu(int fd);
    void markVulkanRead(uint32_t slot);
    void waitVulkanRead(uint32_t slot);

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
    std::atomic<int> sourceScale_{1};
    std::atomic<uint64_t> frameCount_{0};

    std::mutex shaderMutex_;
    std::shared_ptr<const ShaderConfig> pendingShader_;
    bool shaderChanged_ = false;
    std::vector<std::pair<std::string, float>> pendingParameters_;
    std::string shaderError_;
    std::atomic<int> shaderState_{0};
    ShaderChain shaders_;

    ANativeWindow* window_ = nullptr;
    EGLDisplay display_ = EGL_NO_DISPLAY;
    EGLConfig config_ = nullptr;
    EGLContext context_ = EGL_NO_CONTEXT;
    EGLContext coreContext_ = EGL_NO_CONTEXT;
    EGLSurface coreSurface_ = EGL_NO_SURFACE;
    bool sharedContext_ = false;
    EGLSurface surface_ = EGL_NO_SURFACE;
    GLuint texture_ = 0;
    GLuint programs_[static_cast<int>(VideoFilter::Count)]{};
    unsigned textureWidth_ = 0;
    unsigned textureHeight_ = 0;

    bool hardware_ = false;
    bool hardwareReady_ = false;
    int glesMajor_ = 3;
    retro_hw_render_callback hw_{};
    EGLSurface pbuffer_ = EGL_NO_SURFACE;
    GLuint framebuffer_ = 0;
    GLuint framebufferTexture_ = 0;
    GLuint framebufferDepth_ = 0;
    unsigned framebufferWidth_ = 0;
    unsigned framebufferHeight_ = 0;
    unsigned hardwareWidth_ = 0;
    unsigned hardwareHeight_ = 0;
    bool hardwareFrame_ = false;
    bool offscreenPresent_ = false;
    bool vulkan_ = false;
    VulkanBridge vulkanBridge_;
    // One texture per host image slot; vulkanReads_ marks when OpenGL has finished sampling a slot, so
    // Vulkan does not copy the next frame into it while OpenGL still reads it.
    EGLImageKHR vulkanImages_[VulkanBridge::kSlots]{EGL_NO_IMAGE_KHR, EGL_NO_IMAGE_KHR, EGL_NO_IMAGE_KHR};
    uint64_t vulkanGenerations_[VulkanBridge::kSlots]{};
    GLuint vulkanTextures_[VulkanBridge::kSlots]{};
    EGLSyncKHR vulkanReads_[VulkanBridge::kSlots]{EGL_NO_SYNC_KHR, EGL_NO_SYNC_KHR, EGL_NO_SYNC_KHR};
    int vulkanSlot_ = -1;
    int nativeFenceSync_ = -1;
    unsigned vulkanTextureWidth_ = 0;
    unsigned vulkanTextureHeight_ = 0;

    ANativeWindow* secondaryPending_ = nullptr;
    bool secondaryChanged_ = false;
    ANativeWindow* secondaryWindow_ = nullptr;
    EGLSurface secondarySurface_ = EGL_NO_SURFACE;
    std::mutex cropMutex_;
    float crops_[2][4] = {{0.0f, 0.0f, 1.0f, 1.0f}, {0.0f, 0.0f, 1.0f, 1.0f}};
    float placements_[2][4] = {{0.0f, 0.0f, 1.0f, 1.0f}, {0.0f, 0.0f, 1.0f, 1.0f}};
    bool split_ = false;
};
