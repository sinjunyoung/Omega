#include "video_output.h"

#include <GLES2/gl2ext.h>
#include <dlfcn.h>
#include <unistd.h>

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <cstring>

#include "log.h"

namespace {

const char* kVertexShader = R"(
attribute vec2 aPosition;
attribute vec2 aTexCoord;
varying vec2 vTexCoord;
void main() {
    vTexCoord = aTexCoord;
    gl_Position = vec4(aPosition, 0.0, 1.0);
}
)";

const char* kSourceHeader = R"(
uniform vec4 uTexTransform;
vec4 source(sampler2D image, vec2 coord) {
    return texture2D(image, coord * uTexTransform.xy + uTexTransform.zw);
}
)";

const char* kPlainShader = R"(
precision mediump float;
uniform sampler2D uSource;
varying vec2 vTexCoord;
void main() {
    gl_FragColor = vec4(source(uSource, vTexCoord).rgb, 1.0);
}
)";

const char* kSharpShader = R"(
precision highp float;
uniform sampler2D uSource;
uniform vec2 uSourceSize;
uniform vec2 uOutputSize;
varying vec2 vTexCoord;
vec2 sharpCoord(vec2 texel, vec2 scale) {
    vec2 region = 0.5 - 0.5 / scale;
    vec2 fromCenter = fract(texel) - 0.5;
    vec2 blend = (fromCenter - clamp(fromCenter, -region, region)) * scale + 0.5;
    return (floor(texel) + blend) / uSourceSize;
}
void main() {
    vec2 scale = max(floor(uOutputSize / uSourceSize), vec2(1.0));
    vec2 texel = vTexCoord * uSourceSize;
    gl_FragColor = vec4(source(uSource, sharpCoord(texel, scale)).rgb, 1.0);
}
)";

const char* kCrtShader = R"(
precision highp float;
uniform sampler2D uSource;
uniform vec2 uSourceSize;
uniform vec2 uOutputSize;
uniform vec2 uGridSize;
varying vec2 vTexCoord;
void main() {
    vec2 scale = max(uOutputSize / uSourceSize, vec2(1.0));
    vec2 texel = vTexCoord * uSourceSize;
    float sx = max(floor(scale.x), 1.0);
    float region = 0.5 - 0.5 / sx;
    float fromCenter = fract(texel.x) - 0.5;
    float x = floor(texel.x) + (fromCenter - clamp(fromCenter, -region, region)) * sx + 0.5;
    vec2 coord = vec2(x, floor(texel.y) + 0.5) / uSourceSize;
    vec3 color = source(uSource, coord).rgb;
    color = pow(color, vec3(2.2));
    vec2 gridScale = max(uOutputSize / uGridSize, vec2(1.0));
    float distance = abs(fract(vTexCoord.y * uGridSize.y) - 0.5) * 2.0;
    float strength = clamp((gridScale.y - 1.0) / 2.0, 0.0, 1.0);
    float scanline = mix(1.0, 1.0 - 0.6 * distance * distance, strength);
    float slot = mod(floor(gl_FragCoord.x), 3.0);
    vec3 mask = slot < 1.0 ? vec3(1.0, 0.82, 0.82) : (slot < 2.0 ? vec3(0.82, 1.0, 0.82) : vec3(0.82, 0.82, 1.0));
    mask = mix(vec3(1.0), mask, strength);
    color = color * scanline * mask * 1.35;
    gl_FragColor = vec4(pow(clamp(color, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
}
)";

const char* kLcdShader = R"(
precision highp float;
uniform sampler2D uSource;
uniform vec2 uSourceSize;
uniform vec2 uOutputSize;
uniform vec2 uGridSize;
varying vec2 vTexCoord;
void main() {
    vec2 scale = max(uOutputSize / uGridSize, vec2(1.0));
    vec2 texel = vTexCoord * uSourceSize;
    vec3 color = source(uSource, (floor(texel) + 0.5) / uSourceSize).rgb;
    vec2 edge = abs(fract(vTexCoord * uGridSize) - 0.5) * 2.0;
    vec2 width = clamp(1.0 - 1.5 / scale, 0.0, 0.95);
    vec2 line = smoothstep(width, vec2(1.0), edge);
    float strength = clamp((min(scale.x, scale.y) - 1.5) / 2.0, 0.0, 1.0);
    float grid = 1.0 - 0.35 * strength * max(line.x, line.y);
    gl_FragColor = vec4(color * grid, 1.0);
}
)";

const GLfloat kQuad[] = {
    -1.0f, -1.0f, 0.0f, 1.0f,
    1.0f, -1.0f, 1.0f, 1.0f,
    -1.0f, 1.0f, 0.0f, 0.0f,
    1.0f, 1.0f, 1.0f, 0.0f,
};

GLuint compile(GLenum type, const char* source) {
    GLuint shader = glCreateShader(type);
    if (type == GL_FRAGMENT_SHADER) {
        const char* precision = std::strstr(source, "precision highp") != nullptr ? "precision highp float;\n" : "precision mediump float;\n";
        const char* parts[] = {precision, kSourceHeader, source};
        glShaderSource(shader, 3, parts, nullptr);
    } else {
        glShaderSource(shader, 1, &source, nullptr);
    }
    glCompileShader(shader);
    GLint ok = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetShaderInfoLog(shader, sizeof(log), nullptr, log);
        LOGE("Shader compile failed: %s", log);
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

GLuint link(const char* fragment) {
    GLuint vs = compile(GL_VERTEX_SHADER, kVertexShader);
    GLuint fs = compile(GL_FRAGMENT_SHADER, fragment);
    if (vs == 0 || fs == 0) {
        return 0;
    }
    GLuint program = glCreateProgram();
    glAttachShader(program, vs);
    glAttachShader(program, fs);
    glBindAttribLocation(program, 0, "aPosition");
    glBindAttribLocation(program, 1, "aTexCoord");
    glLinkProgram(program);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(program, GL_LINK_STATUS, &ok);
    if (!ok) {
        LOGE("Shader link failed");
        glDeleteProgram(program);
        return 0;
    }
    return program;
}

const char* fragmentFor(VideoFilter filter) {
    switch (filter) {
        case VideoFilter::Sharp: return kSharpShader;
        case VideoFilter::Crt: return kCrtShader;
        case VideoFilter::Lcd: return kLcdShader;
        default: return kPlainShader;
    }
}

VideoOutput* g_active = nullptr;

}

VideoOutput::~VideoOutput() {
    if (g_active == this) {
        g_active = nullptr;
    }
    std::lock_guard<std::mutex> lock(windowMutex_);
    if (pendingWindow_ != nullptr) {
        ANativeWindow_release(pendingWindow_);
        pendingWindow_ = nullptr;
    }
    if (window_ != nullptr) {
        ANativeWindow_release(window_);
        window_ = nullptr;
    }
    if (secondaryPending_ != nullptr) {
        ANativeWindow_release(secondaryPending_);
        secondaryPending_ = nullptr;
    }
    if (secondaryWindow_ != nullptr) {
        ANativeWindow_release(secondaryWindow_);
        secondaryWindow_ = nullptr;
    }
}

void VideoOutput::setWindow(ANativeWindow* window) {
    std::lock_guard<std::mutex> lock(windowMutex_);
    if (pendingWindow_ != nullptr) {
        ANativeWindow_release(pendingWindow_);
    }
    pendingWindow_ = window;
    windowChanged_ = true;
}

bool VideoOutput::setHardware(retro_hw_render_callback* callback) {
    if (callback->context_type == RETRO_HW_CONTEXT_VULKAN) {
        hw_ = *callback;
        hw_.bottom_left_origin = false;
        hardware_ = true;
        vulkan_ = true;
        glesMajor_ = 3;
        g_active = this;
        LOGI("Hardware rendering with Vulkan");
        return true;
    }
    int major = 0;
    switch (callback->context_type) {
        case RETRO_HW_CONTEXT_OPENGLES2:
            major = 2;
            break;
        case RETRO_HW_CONTEXT_OPENGLES3:
            major = 3;
            break;
        case RETRO_HW_CONTEXT_OPENGLES_VERSION:
            major = static_cast<int>(callback->version_major);
            break;
        default:
            break;
    }
    if (major < 2 || major > 3) {
        LOGE("Unsupported hardware context type %d (%u.%u)", callback->context_type, callback->version_major, callback->version_minor);
        return false;
    }
    callback->get_current_framebuffer = currentFramebuffer;
    callback->get_proc_address = procAddress;
    hw_ = *callback;
    hardware_ = true;
    glesMajor_ = major;
    g_active = this;
    const char* offscreen = std::getenv("OMEGA_OFFSCREEN_PRESENT");
    offscreenPresent_ = offscreen != nullptr && offscreen[0] == '1';
    LOGI("Hardware rendering with OpenGL ES %d (depth %d, stencil %d, bottom-left %d)", major, hw_.depth ? 1 : 0, hw_.stencil ? 1 : 0, hw_.bottom_left_origin ? 1 : 0);
    return true;
}

void VideoOutput::requestSharedContext() {
    sharedContext_ = true;
    LOGI("Core requested a shared OpenGL ES context");
}

bool VideoOutput::usesSharedContext() const {
    return sharedContext_ && hardware_ && !vulkan_;
}

bool VideoOutput::makeCoreCurrent() {
    if (!usesSharedContext()) {
        return makeCurrent();
    }
    if (!ensureContext()) {
        return false;
    }
    if (coreContext_ == EGL_NO_CONTEXT) {
        const EGLint contextAttributes[] = {EGL_CONTEXT_CLIENT_VERSION, glesMajor_ >= 3 ? 3 : 2, EGL_NONE};
        coreContext_ = eglCreateContext(display_, config_, context_, contextAttributes);
        if (coreContext_ == EGL_NO_CONTEXT) {
            LOGE("eglCreateContext (core, shared) failed: 0x%x", eglGetError());
            return false;
        }
    }
    if (coreSurface_ == EGL_NO_SURFACE) {
        const EGLint attributes[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
        coreSurface_ = eglCreatePbufferSurface(display_, config_, attributes);
        if (coreSurface_ == EGL_NO_SURFACE) {
            LOGE("eglCreatePbufferSurface (core) failed: 0x%x", eglGetError());
            return false;
        }
    }
    if (eglGetCurrentContext() != coreContext_ && !eglMakeCurrent(display_, coreSurface_, coreSurface_, coreContext_)) {
        LOGE("eglMakeCurrent (core) failed: 0x%x", eglGetError());
        return false;
    }
    return true;
}

void VideoOutput::syncCoreFrame() {
    if (!usesSharedContext() || coreContext_ == EGL_NO_CONTEXT || eglGetCurrentContext() != coreContext_) {
        return;
    }
    if (glesMajor_ >= 3) {
        GLsync fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        glFlush();
        if (fence != nullptr && makeCurrent()) {
            glWaitSync(fence, 0, GL_TIMEOUT_IGNORED);
        }
        if (fence != nullptr) {
            glDeleteSync(fence);
        }
    } else {
        glFinish();
    }
}

void VideoOutput::destroyCoreContext() {
    if (display_ == EGL_NO_DISPLAY) {
        return;
    }
    if (coreContext_ != EGL_NO_CONTEXT && eglGetCurrentContext() == coreContext_) {
        eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    }
    if (coreSurface_ != EGL_NO_SURFACE) {
        eglDestroySurface(display_, coreSurface_);
        coreSurface_ = EGL_NO_SURFACE;
    }
    if (coreContext_ != EGL_NO_CONTEXT) {
        eglDestroyContext(display_, coreContext_);
        coreContext_ = EGL_NO_CONTEXT;
    }
}

uintptr_t VideoOutput::currentFramebuffer() {
    return g_active != nullptr ? g_active->framebuffer_ : 0;
}

retro_proc_address_t VideoOutput::procAddress(const char* symbol) {
    static void* library = [] {
        void* handle = dlopen("libGLESv3.so", RTLD_NOW | RTLD_LOCAL);
        return handle != nullptr ? handle : dlopen("libGLESv2.so", RTLD_NOW | RTLD_LOCAL);
    }();
    void* address = library != nullptr ? dlsym(library, symbol) : nullptr;
    if (address == nullptr) {
        address = reinterpret_cast<void*>(eglGetProcAddress(symbol));
    }
    return reinterpret_cast<retro_proc_address_t>(address);
}

bool VideoOutput::beginFrame(unsigned maxWidth, unsigned maxHeight) {
    if (!hardware_) {
        return true;
    }
    if (!makeCoreCurrent()) {
        return false;
    }
    if (vulkan_) {
        if (!hardwareReady_) {
            if (!vulkanBridge_.initialize()) {
                return false;
            }
            hardwareReady_ = true;
            if (hw_.context_reset != nullptr) {
                hw_.context_reset();
            }
        }
        return true;
    }
    if (!ensureFramebuffer(std::max(maxWidth, 1u), std::max(maxHeight, 1u))) {
        return false;
    }
    if (!hardwareReady_) {
        hardwareReady_ = true;
        if (hw_.context_reset != nullptr) {
            hw_.context_reset();
        }
        LOGI("Hardware context ready (%ux%u)", framebufferWidth_, framebufferHeight_);
    }
    return true;
}

bool VideoOutput::makeCurrent() {
    if (ensureSurface()) {
        return true;
    }
    if (!ensureContext()) {
        return false;
    }
    if (pbuffer_ == EGL_NO_SURFACE) {
        const EGLint attributes[] = {EGL_WIDTH, offscreenPresent_ ? 640 : 1, EGL_HEIGHT, offscreenPresent_ ? 480 : 1, EGL_NONE};
        pbuffer_ = eglCreatePbufferSurface(display_, config_, attributes);
        if (pbuffer_ == EGL_NO_SURFACE) {
            LOGE("eglCreatePbufferSurface failed: 0x%x", eglGetError());
            return false;
        }
    }
    if (eglGetCurrentSurface(EGL_DRAW) != pbuffer_ && !eglMakeCurrent(display_, pbuffer_, pbuffer_, context_)) {
        LOGE("eglMakeCurrent pbuffer failed: 0x%x", eglGetError());
        return false;
    }
    return true;
}

bool VideoOutput::ensureFramebuffer(unsigned width, unsigned height) {
    if (framebuffer_ != 0 && width <= framebufferWidth_ && height <= framebufferHeight_) {
        return true;
    }
    width = std::max(width, framebufferWidth_);
    height = std::max(height, framebufferHeight_);
    if (framebuffer_ == 0) {
        glGenFramebuffers(1, &framebuffer_);
        glGenTextures(1, &framebufferTexture_);
    }
    glBindTexture(GL_TEXTURE_2D, framebufferTexture_);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, static_cast<GLsizei>(width), static_cast<GLsizei>(height), 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    glBindFramebuffer(GL_FRAMEBUFFER, framebuffer_);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, framebufferTexture_, 0);
    if (hw_.depth || hw_.stencil) {
        if (framebufferDepth_ == 0) {
            glGenRenderbuffers(1, &framebufferDepth_);
        }
        glBindRenderbuffer(GL_RENDERBUFFER, framebufferDepth_);
        if (glesMajor_ >= 3) {
            glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, static_cast<GLsizei>(width), static_cast<GLsizei>(height));
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, framebufferDepth_);
        } else {
            glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT16, static_cast<GLsizei>(width), static_cast<GLsizei>(height));
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, framebufferDepth_);
        }
        glBindRenderbuffer(GL_RENDERBUFFER, 0);
    }
    GLenum status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    if (status != GL_FRAMEBUFFER_COMPLETE) {
        LOGE("Hardware framebuffer incomplete: 0x%x", status);
        return false;
    }
    glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
    glBindFramebuffer(GL_FRAMEBUFFER, framebuffer_);
    glClear(GL_COLOR_BUFFER_BIT);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    framebufferWidth_ = width;
    framebufferHeight_ = height;
    return true;
}

void VideoOutput::destroyFramebuffer() {
    if (framebufferDepth_ != 0) {
        glDeleteRenderbuffers(1, &framebufferDepth_);
        framebufferDepth_ = 0;
    }
    if (framebufferTexture_ != 0) {
        glDeleteTextures(1, &framebufferTexture_);
        framebufferTexture_ = 0;
    }
    if (framebuffer_ != 0) {
        glDeleteFramebuffers(1, &framebuffer_);
        framebuffer_ = 0;
    }
    framebufferWidth_ = 0;
    framebufferHeight_ = 0;
}

void VideoOutput::resetState() {
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_STENCIL_TEST);
    glDisable(GL_SCISSOR_TEST);
    glDisable(GL_BLEND);
    glDisable(GL_CULL_FACE);
    glDisable(GL_DITHER);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glActiveTexture(GL_TEXTURE0);
    glBindBuffer(GL_ARRAY_BUFFER, 0);
    if (glesMajor_ >= 3) {
        glBindVertexArray(0);
        glBindSampler(0, 0);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
    }
}

void VideoOutput::setPixelFormat(retro_pixel_format format) {
    std::lock_guard<std::mutex> lock(frameMutex_);
    format_ = format;
}

void VideoOutput::setFilter(int filter) {
    if (filter >= 0 && filter < static_cast<int>(VideoFilter::Count)) {
        filter_ = filter;
    }
}

void VideoOutput::setSourceScale(int scale) {
    sourceScale_ = std::max(scale, 1);
}

void VideoOutput::setShader(std::shared_ptr<const ShaderConfig> config) {
    std::lock_guard<std::mutex> lock(shaderMutex_);
    pendingShader_ = std::move(config);
    shaderChanged_ = true;
    pendingParameters_.clear();
    shaderError_.clear();
    shaderState_ = 0;
}

void VideoOutput::setShaderParameter(const std::string& name, float value) {
    std::lock_guard<std::mutex> lock(shaderMutex_);
    pendingParameters_.emplace_back(name, value);
}

std::string VideoOutput::shaderError() {
    std::lock_guard<std::mutex> lock(shaderMutex_);
    return shaderError_;
}

void VideoOutput::applyShader() {
    std::lock_guard<std::mutex> lock(shaderMutex_);
    if (shaderChanged_) {
        shaders_.configure(pendingShader_);
        shaderChanged_ = false;
        shaderState_ = pendingShader_ != nullptr ? 1 : 0;
    }
    for (const auto& parameter : pendingParameters_) {
        shaders_.setParameter(parameter.first, parameter.second);
    }
    pendingParameters_.clear();
}

void VideoOutput::present(const void* data, unsigned width, unsigned height, size_t pitch) {
    frameCount_.fetch_add(1);
    if (data == RETRO_HW_FRAME_BUFFER_VALID && vulkan_) {
        if (width != 0 && height != 0) {
            waitVulkanRead(vulkanBridge_.writeSlot());
            if (vulkanBridge_.copyFrame(width, height)) {
                if (makeCurrent() && importVulkanFrame()) {
                    hardwareWidth_ = width;
                    hardwareHeight_ = height;
                    hardwareFrame_ = true;
                } else {
                    int fd = vulkanBridge_.takeFrameFd();
                    if (fd >= 0) {
                        close(fd);
                    }
                }
            }
        }
    } else if (data == RETRO_HW_FRAME_BUFFER_VALID) {
        if (hardware_ && width != 0 && height != 0) {
            hardwareWidth_ = std::min(width, framebufferWidth_);
            hardwareHeight_ = std::min(height, framebufferHeight_);
            hardwareFrame_ = true;
        }
    } else if (data != nullptr && width != 0 && height != 0) {
        convert(data, width, height, pitch);
    }
    bool coreBound = usesSharedContext() && coreContext_ != EGL_NO_CONTEXT && eglGetCurrentContext() == coreContext_;
    syncCoreFrame();
    render();
    if (coreBound) {
        makeCoreCurrent();
    }
}

void VideoOutput::redraw() {
    render();
}

void VideoOutput::convert(const void* data, unsigned width, unsigned height, size_t pitch) {
    std::lock_guard<std::mutex> lock(frameMutex_);
    frame_.resize(static_cast<size_t>(width) * height);
    frameWidth_ = width;
    frameHeight_ = height;
    frameDirty_ = true;

    const auto* src = static_cast<const uint8_t*>(data);
    uint32_t* dst = frame_.data();
    switch (format_) {
        case RETRO_PIXEL_FORMAT_XRGB8888:
            for (unsigned y = 0; y < height; ++y) {
                const auto* s = reinterpret_cast<const uint32_t*>(src + y * pitch);
                uint32_t* d = dst + static_cast<size_t>(y) * width;
                for (unsigned x = 0; x < width; ++x) {
                    uint32_t p = s[x];
                    d[x] = 0xFF000000u | ((p & 0x000000FFu) << 16) | (p & 0x0000FF00u) | ((p & 0x00FF0000u) >> 16);
                }
            }
            break;
        case RETRO_PIXEL_FORMAT_RGB565:
            for (unsigned y = 0; y < height; ++y) {
                const auto* s = reinterpret_cast<const uint16_t*>(src + y * pitch);
                uint32_t* d = dst + static_cast<size_t>(y) * width;
                for (unsigned x = 0; x < width; ++x) {
                    uint32_t p = s[x];
                    uint32_t r = (p >> 11) & 0x1F;
                    uint32_t g = (p >> 5) & 0x3F;
                    uint32_t b = p & 0x1F;
                    r = (r << 3) | (r >> 2);
                    g = (g << 2) | (g >> 4);
                    b = (b << 3) | (b >> 2);
                    d[x] = 0xFF000000u | (b << 16) | (g << 8) | r;
                }
            }
            break;
        default:
            for (unsigned y = 0; y < height; ++y) {
                const auto* s = reinterpret_cast<const uint16_t*>(src + y * pitch);
                uint32_t* d = dst + static_cast<size_t>(y) * width;
                for (unsigned x = 0; x < width; ++x) {
                    uint32_t p = s[x];
                    uint32_t r = (p >> 10) & 0x1F;
                    uint32_t g = (p >> 5) & 0x1F;
                    uint32_t b = p & 0x1F;
                    r = (r << 3) | (r >> 2);
                    g = (g << 3) | (g >> 2);
                    b = (b << 3) | (b >> 2);
                    d[x] = 0xFF000000u | (b << 16) | (g << 8) | r;
                }
            }
            break;
    }
}

bool VideoOutput::captureHardware(std::vector<uint32_t>& pixels, unsigned& width, unsigned& height) {
    if (!hardwareFrame_ || framebuffer_ == 0 || !makeCoreCurrent()) {
        return false;
    }
    width = hardwareWidth_;
    height = hardwareHeight_;
    std::vector<uint32_t> raw(static_cast<size_t>(width) * height);
    glBindFramebuffer(GL_FRAMEBUFFER, framebuffer_);
    glPixelStorei(GL_PACK_ALIGNMENT, 4);
    if (glesMajor_ >= 3) {
        glPixelStorei(GL_PACK_ROW_LENGTH, 0);
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    }
    glReadPixels(0, 0, static_cast<GLsizei>(width), static_cast<GLsizei>(height), GL_RGBA, GL_UNSIGNED_BYTE, raw.data());
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    pixels.resize(raw.size());
    for (unsigned y = 0; y < height; ++y) {
        unsigned sourceRow = hw_.bottom_left_origin ? height - 1 - y : y;
        const uint32_t* s = raw.data() + static_cast<size_t>(sourceRow) * width;
        uint32_t* d = pixels.data() + static_cast<size_t>(y) * width;
        for (unsigned x = 0; x < width; ++x) {
            uint32_t p = s[x];
            d[x] = 0xFF000000u | ((p & 0xFFu) << 16) | (p & 0xFF00u) | ((p >> 16) & 0xFFu);
        }
    }
    return true;
}

bool VideoOutput::capture(std::vector<uint32_t>& pixels, unsigned& width, unsigned& height) {
    if (hardware_) {
        return captureHardware(pixels, width, height);
    }
    std::lock_guard<std::mutex> lock(frameMutex_);
    if (frame_.empty()) {
        return false;
    }
    width = frameWidth_;
    height = frameHeight_;
    pixels.resize(frame_.size());
    for (size_t i = 0; i < frame_.size(); ++i) {
        uint32_t p = frame_[i];
        pixels[i] = 0xFF000000u | ((p & 0xFFu) << 16) | (p & 0xFF00u) | ((p >> 16) & 0xFFu);
    }
    return true;
}

bool VideoOutput::ensureContext() {
    if (context_ != EGL_NO_CONTEXT) {
        return true;
    }
    display_ = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (display_ == EGL_NO_DISPLAY || !eglInitialize(display_, nullptr, nullptr)) {
        LOGE("eglInitialize failed");
        display_ = EGL_NO_DISPLAY;
        return false;
    }
    for (int attempt = 0; attempt < 2; ++attempt) {
        EGLint renderable = glesMajor_ >= 3 ? 0x40 : EGL_OPENGL_ES2_BIT;
        const EGLint surfaceTypes[] = {EGL_WINDOW_BIT | EGL_PBUFFER_BIT, EGL_PBUFFER_BIT};
        EGLint count = 0;
        for (EGLint surfaceType : surfaceTypes) {
            const EGLint configAttributes[] = {
                EGL_RENDERABLE_TYPE, renderable,
                EGL_SURFACE_TYPE, surfaceType,
                EGL_RED_SIZE, 8,
                EGL_GREEN_SIZE, 8,
                EGL_BLUE_SIZE, 8,
                EGL_NONE,
            };
            if (eglChooseConfig(display_, configAttributes, &config_, 1, &count) && count > 0) {
                break;
            }
            count = 0;
        }
        if (count > 0) {
            const EGLint contextAttributes[] = {EGL_CONTEXT_CLIENT_VERSION, glesMajor_ >= 3 ? 3 : 2, EGL_NONE};
            context_ = eglCreateContext(display_, config_, EGL_NO_CONTEXT, contextAttributes);
            if (context_ != EGL_NO_CONTEXT) {
                return true;
            }
        }
        if (hardware_ || glesMajor_ < 3) {
            break;
        }
        LOGI("OpenGL ES 3 context unavailable, falling back to OpenGL ES 2");
        glesMajor_ = 2;
    }
    LOGE("eglCreateContext failed");
    return false;
}

bool VideoOutput::ensureSurface() {
    {
        std::lock_guard<std::mutex> lock(windowMutex_);
        if (windowChanged_) {
            windowChanged_ = false;
            destroySurface();
            if (window_ != nullptr) {
                ANativeWindow_release(window_);
            }
            window_ = pendingWindow_;
            pendingWindow_ = nullptr;
        }
    }
    if (window_ == nullptr) {
        return false;
    }
    if (surface_ != EGL_NO_SURFACE) {
        if (eglGetCurrentSurface(EGL_DRAW) != surface_) {
            eglMakeCurrent(display_, surface_, surface_, context_);
        }
        return true;
    }
    if (!ensureContext()) {
        return false;
    }
    surface_ = eglCreateWindowSurface(display_, config_, reinterpret_cast<EGLNativeWindowType>(window_), nullptr);
    if (surface_ == EGL_NO_SURFACE) {
        LOGE("eglCreateWindowSurface failed: 0x%x", eglGetError());
        return false;
    }
    if (!eglMakeCurrent(display_, surface_, surface_, context_)) {
        LOGE("eglMakeCurrent failed: 0x%x", eglGetError());
        destroySurface();
        return false;
    }
    eglSwapInterval(display_, 0);
    if (texture_ == 0) {
        glGenTextures(1, &texture_);
        glBindTexture(GL_TEXTURE_2D, texture_);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        textureWidth_ = 0;
        textureHeight_ = 0;
    }
    std::lock_guard<std::mutex> lock(frameMutex_);
    frameDirty_ = true;
    return true;
}

void VideoOutput::destroySurface() {
    if (surface_ != EGL_NO_SURFACE) {
        if (pbuffer_ != EGL_NO_SURFACE) {
            eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
        } else {
            eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, context_);
        }
        eglDestroySurface(display_, surface_);
        surface_ = EGL_NO_SURFACE;
    }
}

void VideoOutput::destroyHardwareContext() {
    if (display_ == EGL_NO_DISPLAY || !hardwareReady_) {
        return;
    }
    if (makeCoreCurrent() && hw_.context_destroy != nullptr) {
        hw_.context_destroy();
    }
    if (vulkan_) {
        destroyVulkanImage();
    }
    destroyFramebuffer();
    hardwareReady_ = false;
    hardwareFrame_ = false;
}

void VideoOutput::destroyContext() {
    if (display_ == EGL_NO_DISPLAY) {
        return;
    }
    destroyHardwareContext();
    if (usesSharedContext() && context_ != EGL_NO_CONTEXT) {
        makeCurrent();
    }
    bool current = eglGetCurrentContext() == context_ && context_ != EGL_NO_CONTEXT;
    shaders_.releaseGl(current);
    if (current) {
        if (texture_ != 0) {
            glDeleteTextures(1, &texture_);
        }
        for (GLuint& program : programs_) {
            if (program != 0) {
                glDeleteProgram(program);
            }
        }
    }
    texture_ = 0;
    for (GLuint& program : programs_) {
        program = 0;
    }
    eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    destroyCoreContext();
    if (surface_ != EGL_NO_SURFACE) {
        eglDestroySurface(display_, surface_);
        surface_ = EGL_NO_SURFACE;
    }
    if (secondarySurface_ != EGL_NO_SURFACE) {
        eglDestroySurface(display_, secondarySurface_);
        secondarySurface_ = EGL_NO_SURFACE;
    }
    if (pbuffer_ != EGL_NO_SURFACE) {
        eglDestroySurface(display_, pbuffer_);
        pbuffer_ = EGL_NO_SURFACE;
    }
    if (context_ != EGL_NO_CONTEXT) {
        eglDestroyContext(display_, context_);
        context_ = EGL_NO_CONTEXT;
    }
    eglTerminate(display_);
    display_ = EGL_NO_DISPLAY;
}

void VideoOutput::releaseRenderer() {
    destroyContext();
    std::lock_guard<std::mutex> lock(windowMutex_);
    if (window_ != nullptr) {
        ANativeWindow_release(window_);
        window_ = nullptr;
    }
    if (pendingWindow_ != nullptr) {
        windowChanged_ = true;
    }
    if (secondaryWindow_ != nullptr) {
        ANativeWindow_release(secondaryWindow_);
        secondaryWindow_ = nullptr;
    }
    if (secondaryPending_ != nullptr) {
        secondaryChanged_ = true;
    }
}

GLuint VideoOutput::program(VideoFilter filter) {
    GLuint& slot = programs_[static_cast<int>(filter)];
    if (slot == 0) {
        slot = link(fragmentFor(filter));
    }
    return slot;
}

void VideoOutput::setSecondaryWindow(ANativeWindow* window) {
    std::lock_guard<std::mutex> lock(windowMutex_);
    if (secondaryPending_ != nullptr) {
        ANativeWindow_release(secondaryPending_);
    }
    secondaryPending_ = window;
    secondaryChanged_ = true;
}

void VideoOutput::setCrop(int output, float x0, float y0, float x1, float y1) {
    if (output < 0 || output > 1) {
        return;
    }
    std::lock_guard<std::mutex> lock(cropMutex_);
    crops_[output][0] = x0;
    crops_[output][1] = y0;
    crops_[output][2] = x1;
    crops_[output][3] = y1;
}

void VideoOutput::setPlacement(int piece, float x0, float y0, float x1, float y1) {
    if (piece < 0 || piece > 1) {
        return;
    }
    std::lock_guard<std::mutex> lock(cropMutex_);
    placements_[piece][0] = x0;
    placements_[piece][1] = y0;
    placements_[piece][2] = x1;
    placements_[piece][3] = y1;
}

void VideoOutput::setSplit(bool enabled) {
    std::lock_guard<std::mutex> lock(cropMutex_);
    split_ = enabled;
}

bool VideoOutput::ensureSecondarySurface() {
    {
        std::lock_guard<std::mutex> lock(windowMutex_);
        if (secondaryChanged_) {
            secondaryChanged_ = false;
            destroySecondarySurface();
            if (secondaryWindow_ != nullptr) {
                ANativeWindow_release(secondaryWindow_);
            }
            secondaryWindow_ = secondaryPending_;
            secondaryPending_ = nullptr;
        }
    }
    if (secondaryWindow_ == nullptr || context_ == EGL_NO_CONTEXT) {
        return false;
    }
    if (secondarySurface_ != EGL_NO_SURFACE) {
        return true;
    }
    secondarySurface_ = eglCreateWindowSurface(display_, config_, reinterpret_cast<EGLNativeWindowType>(secondaryWindow_), nullptr);
    if (secondarySurface_ == EGL_NO_SURFACE) {
        LOGE("eglCreateWindowSurface (secondary) failed: 0x%x", eglGetError());
        return false;
    }
    return true;
}

void VideoOutput::destroySecondarySurface() {
    if (secondarySurface_ == EGL_NO_SURFACE) {
        return;
    }
    if (eglGetCurrentSurface(EGL_DRAW) == secondarySurface_) {
        EGLSurface fallback = surface_ != EGL_NO_SURFACE ? surface_ : pbuffer_;
        eglMakeCurrent(display_, fallback, fallback, fallback != EGL_NO_SURFACE ? context_ : EGL_NO_CONTEXT);
    }
    eglDestroySurface(display_, secondarySurface_);
    secondarySurface_ = EGL_NO_SURFACE;
}

void VideoOutput::draw(EGLSurface target, int output, VideoFilter filter, GLuint source, const GLfloat* base, unsigned sourceWidth, unsigned sourceHeight, const float* crop, const float* placement, bool clear) {
    float cw = crop[2] - crop[0];
    float ch = crop[3] - crop[1];
    GLfloat transform[4] = {
        base[0] * cw,
        base[1] * ch,
        base[0] * crop[0] + base[2],
        base[1] * crop[1] + base[3],
    };
    GLfloat croppedWidth = static_cast<GLfloat>(sourceWidth) * cw;
    GLfloat croppedHeight = static_cast<GLfloat>(sourceHeight) * ch;

    EGLint surfaceWidth = 0;
    EGLint surfaceHeight = 0;
    eglQuerySurface(display_, target, EGL_WIDTH, &surfaceWidth);
    eglQuerySurface(display_, target, EGL_HEIGHT, &surfaceHeight);
    GLint viewX = 0;
    GLint viewY = 0;
    GLint viewWidth = surfaceWidth;
    GLint viewHeight = surfaceHeight;
    if (placement != nullptr) {
        auto left = static_cast<GLint>(std::lround(placement[0] * static_cast<float>(surfaceWidth)));
        auto right = static_cast<GLint>(std::lround(placement[2] * static_cast<float>(surfaceWidth)));
        auto top = static_cast<GLint>(std::lround(placement[1] * static_cast<float>(surfaceHeight)));
        auto bottom = static_cast<GLint>(std::lround(placement[3] * static_cast<float>(surfaceHeight)));
        viewX = left;
        viewY = surfaceHeight - bottom;
        viewWidth = std::max<GLint>(1, right - left);
        viewHeight = std::max<GLint>(1, bottom - top);
    }
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glViewport(0, 0, surfaceWidth, surfaceHeight);
    if (clear) {
        glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);
    }
    glViewport(viewX, viewY, viewWidth, viewHeight);

    if (shaders_.active()) {
        ShaderFrame frame{
            source,
            static_cast<unsigned>(std::max(1.0f, croppedWidth + 0.5f)),
            static_cast<unsigned>(std::max(1.0f, croppedHeight + 0.5f)),
            transform,
            static_cast<unsigned>(std::max<GLint>(viewWidth, 1)),
            static_cast<unsigned>(std::max<GLint>(viewHeight, 1)),
            frameCount_.load(),
            viewHeight > 0 ? static_cast<float>(viewWidth) / static_cast<float>(viewHeight) : 1.0f,
            glesMajor_,
            viewX,
            viewY,
        };
        bool drawn = shaders_.draw(output, frame);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, source);
        if (drawn) {
            return;
        }
        if (shaders_.failed()) {
            std::lock_guard<std::mutex> lock(shaderMutex_);
            shaderError_ = shaders_.error();
            shaderState_ = -1;
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, surfaceWidth, surfaceHeight);
        if (clear) {
            glClear(GL_COLOR_BUFFER_BIT);
        }
        glViewport(viewX, viewY, viewWidth, viewHeight);
    }

    GLint sampling = filter == VideoFilter::Nearest || filter == VideoFilter::Lcd ? GL_NEAREST : GL_LINEAR;
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, sampling);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, sampling);

    GLuint shader = program(filter);
    if (shader == 0) {
        shader = program(VideoFilter::Nearest);
        if (shader == 0) {
            return;
        }
    }
    glUseProgram(shader);
    glUniform1i(glGetUniformLocation(shader, "uSource"), 0);
    glUniform4fv(glGetUniformLocation(shader, "uTexTransform"), 1, transform);
    GLint sourceSize = glGetUniformLocation(shader, "uSourceSize");
    if (sourceSize >= 0) {
        glUniform2f(sourceSize, croppedWidth, croppedHeight);
    }
    GLint outputSize = glGetUniformLocation(shader, "uOutputSize");
    if (outputSize >= 0) {
        glUniform2f(outputSize, static_cast<GLfloat>(viewWidth), static_cast<GLfloat>(viewHeight));
    }
    GLint gridSize = glGetUniformLocation(shader, "uGridSize");
    if (gridSize >= 0) {
        GLfloat scale = static_cast<GLfloat>(sourceScale_.load());
        glUniform2f(gridSize, croppedWidth / scale, croppedHeight / scale);
    }

    glEnableVertexAttribArray(0);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), kQuad);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), kQuad + 2);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glDisableVertexAttribArray(0);
    glDisableVertexAttribArray(1);
}

void VideoOutput::render() {
    bool onScreen = ensureSurface();
    if (!onScreen) {
        if (!(hardware_ && offscreenPresent_ && makeCurrent())) {
            if (!(ensureContext() && makeCurrent())) {
                return;
            }
        }
    }

    auto filter = static_cast<VideoFilter>(filter_.load());
    GLuint source = 0;
    unsigned sourceWidth;
    unsigned sourceHeight;
    GLfloat base[4] = {1.0f, 1.0f, 0.0f, 0.0f};
    resetState();
    applyShader();
    if (texture_ == 0) {
        glGenTextures(1, &texture_);
        glBindTexture(GL_TEXTURE_2D, texture_);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        textureWidth_ = 0;
        textureHeight_ = 0;
        std::lock_guard<std::mutex> lock(frameMutex_);
        frameDirty_ = true;
    }
    if (hardware_) {
        if (!hardwareFrame_ || framebufferTexture_ == 0) {
            return;
        }
        sourceWidth = hardwareWidth_;
        sourceHeight = hardwareHeight_;
        GLfloat sx = static_cast<GLfloat>(sourceWidth) / static_cast<GLfloat>(framebufferWidth_);
        GLfloat sy = static_cast<GLfloat>(sourceHeight) / static_cast<GLfloat>(framebufferHeight_);
        base[0] = sx;
        base[1] = hw_.bottom_left_origin ? -sy : sy;
        base[3] = hw_.bottom_left_origin ? sy : 0.0f;
        source = framebufferTexture_;
        glBindTexture(GL_TEXTURE_2D, framebufferTexture_);
    } else {
        std::lock_guard<std::mutex> lock(frameMutex_);
        if (frame_.empty()) {
            return;
        }
        sourceWidth = frameWidth_;
        sourceHeight = frameHeight_;
        source = texture_;
        glBindTexture(GL_TEXTURE_2D, texture_);
        if (frameDirty_) {
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            if (sourceWidth != textureWidth_ || sourceHeight != textureHeight_) {
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, static_cast<GLsizei>(sourceWidth), static_cast<GLsizei>(sourceHeight), 0, GL_RGBA, GL_UNSIGNED_BYTE, frame_.data());
                textureWidth_ = sourceWidth;
                textureHeight_ = sourceHeight;
            } else {
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, static_cast<GLsizei>(sourceWidth), static_cast<GLsizei>(sourceHeight), GL_RGBA, GL_UNSIGNED_BYTE, frame_.data());
            }
            frameDirty_ = false;
        }
    }

    float crops[2][4];
    float placements[2][4];
    bool split;
    {
        std::lock_guard<std::mutex> lock(cropMutex_);
        std::memcpy(crops, crops_, sizeof(crops));
        std::memcpy(placements, placements_, sizeof(placements));
        split = split_;
    }

    bool secondary = ensureSecondarySurface();
    if (onScreen || (hardware_ && offscreenPresent_)) {
        EGLSurface target = onScreen ? surface_ : pbuffer_;
        if (split) {
            draw(target, 0, filter, source, base, sourceWidth, sourceHeight, crops[0], placements[0], true);
            draw(target, 1, filter, source, base, sourceWidth, sourceHeight, crops[1], placements[1], false);
        } else {
            draw(target, 0, filter, source, base, sourceWidth, sourceHeight, crops[0], nullptr, true);
        }
        if (onScreen && !eglSwapBuffers(display_, surface_)) {
            EGLint error = eglGetError();
            if (error == EGL_BAD_SURFACE || error == EGL_BAD_NATIVE_WINDOW || error == EGL_CONTEXT_LOST) {
                destroySurface();
            }
        }
    }
    if (secondary && !split && eglMakeCurrent(display_, secondarySurface_, secondarySurface_, context_)) {
        eglSwapInterval(display_, 0);
        draw(secondarySurface_, 1, filter, source, base, sourceWidth, sourceHeight, crops[1], nullptr, true);
        if (!eglSwapBuffers(display_, secondarySurface_)) {
            EGLint error = eglGetError();
            if (error == EGL_BAD_SURFACE || error == EGL_BAD_NATIVE_WINDOW || error == EGL_CONTEXT_LOST) {
                destroySecondarySurface();
            }
        }
        EGLSurface back = surface_ != EGL_NO_SURFACE ? surface_ : pbuffer_;
        if (back != EGL_NO_SURFACE) {
            eglMakeCurrent(display_, back, back, context_);
        }
    }
    if (vulkan_ && hardware_ && vulkanSlot_ >= 0) {
        markVulkanRead(static_cast<uint32_t>(vulkanSlot_));
    }
    glBindTexture(GL_TEXTURE_2D, 0);
    glUseProgram(0);
}

void VideoOutput::setVulkanNegotiation(const retro_hw_render_context_negotiation_interface_vulkan* negotiation) {
    vulkanBridge_.setNegotiation(negotiation);
}

void VideoOutput::releaseVulkan() {
    vulkanBridge_.destroy();
}

const retro_hw_render_interface_vulkan* VideoOutput::vulkanInterface() const {
    return vulkanBridge_.interface();
}

namespace {

struct EglSync {
    PFNEGLCREATESYNCKHRPROC create;
    PFNEGLDESTROYSYNCKHRPROC destroy;
    PFNEGLCLIENTWAITSYNCKHRPROC clientWait;
    PFNEGLWAITSYNCKHRPROC wait;
};

const EglSync& eglSync() {
    static const EglSync procs{
        reinterpret_cast<PFNEGLCREATESYNCKHRPROC>(eglGetProcAddress("eglCreateSyncKHR")),
        reinterpret_cast<PFNEGLDESTROYSYNCKHRPROC>(eglGetProcAddress("eglDestroySyncKHR")),
        reinterpret_cast<PFNEGLCLIENTWAITSYNCKHRPROC>(eglGetProcAddress("eglClientWaitSyncKHR")),
        reinterpret_cast<PFNEGLWAITSYNCKHRPROC>(eglGetProcAddress("eglWaitSyncKHR")),
    };
    return procs;
}

bool hasExtension(const char* extensions, const char* name) {
    if (extensions == nullptr) {
        return false;
    }
    size_t length = std::strlen(name);
    for (const char* at = std::strstr(extensions, name); at != nullptr; at = std::strstr(at + length, name)) {
        bool start = at == extensions || at[-1] == ' ';
        bool end = at[length] == '\0' || at[length] == ' ';
        if (start && end) {
            return true;
        }
    }
    return false;
}

}

// Makes the OpenGL commands after this wait on the GPU for the Vulkan copy behind fd, instead of the
// CPU. Takes the fd; false when it could not be used (the caller then waits on the CPU).
bool VideoOutput::waitOnGpu(int fd) {
    const EglSync& sync = eglSync();
    if (nativeFenceSync_ < 0) {
        const char* extensions = eglQueryString(display_, EGL_EXTENSIONS);
        nativeFenceSync_ = sync.create != nullptr && sync.destroy != nullptr && sync.wait != nullptr &&
            hasExtension(extensions, "EGL_ANDROID_native_fence_sync") && hasExtension(extensions, "EGL_KHR_wait_sync") ? 1 : 0;
        LOGI("Vulkan frames wait on the %s", nativeFenceSync_ == 1 ? "GPU (native fence sync)" : "CPU");
    }
    if (nativeFenceSync_ != 1) {
        close(fd);
        return false;
    }
    const EGLint attributes[] = {EGL_SYNC_NATIVE_FENCE_FD_ANDROID, fd, EGL_NONE};
    EGLSyncKHR fence = sync.create(display_, EGL_SYNC_NATIVE_FENCE_ANDROID, attributes);
    if (fence == EGL_NO_SYNC_KHR) {
        // EGL takes the fd only when the sync is created.
        close(fd);
        static int logged = 0;
        if (logged++ < 3) {
            LOGE("eglCreateSyncKHR (native fence) failed: 0x%x", eglGetError());
        }
        return false;
    }
    bool waited = sync.wait(display_, fence, 0) == EGL_TRUE;
    sync.destroy(display_, fence);
    return waited;
}

void VideoOutput::markVulkanRead(uint32_t slot) {
    const EglSync& sync = eglSync();
    slot %= VulkanBridge::kSlots;
    if (sync.create == nullptr || sync.destroy == nullptr) {
        glFinish();
        return;
    }
    if (vulkanReads_[slot] != EGL_NO_SYNC_KHR) {
        sync.destroy(display_, vulkanReads_[slot]);
    }
    vulkanReads_[slot] = sync.create(display_, EGL_SYNC_FENCE_KHR, nullptr);
    if (vulkanReads_[slot] == EGL_NO_SYNC_KHR) {
        glFinish();
    }
}

void VideoOutput::waitVulkanRead(uint32_t slot) {
    slot %= VulkanBridge::kSlots;
    if (vulkanReads_[slot] == EGL_NO_SYNC_KHR || display_ == EGL_NO_DISPLAY) {
        return;
    }
    const EglSync& sync = eglSync();
    // Drawn two frames ago, so this is normally already done.
    if (sync.clientWait != nullptr) {
        sync.clientWait(display_, vulkanReads_[slot], EGL_SYNC_FLUSH_COMMANDS_BIT_KHR, 1000000000ull);
    }
    sync.destroy(display_, vulkanReads_[slot]);
    vulkanReads_[slot] = EGL_NO_SYNC_KHR;
}

bool VideoOutput::importVulkanFrame() {
    unsigned width = vulkanBridge_.width();
    unsigned height = vulkanBridge_.height();
    int fd = vulkanBridge_.takeFrameFd();
    if (width == 0 || height == 0) {
        if (fd >= 0) {
            close(fd);
        }
        return false;
    }
    const bool shared = vulkanBridge_.sharedMemory();
    const uint32_t slot = shared ? vulkanBridge_.frameSlot() % VulkanBridge::kSlots : 0;
    GLuint& texture = vulkanTextures_[slot];
    if (texture == 0) {
        glGenTextures(1, &texture);
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }
    glBindTexture(GL_TEXTURE_2D, texture);
    if (shared) {
        static auto clientBuffer = reinterpret_cast<PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC>(eglGetProcAddress("eglGetNativeClientBufferANDROID"));
        static auto createImage = reinterpret_cast<PFNEGLCREATEIMAGEKHRPROC>(eglGetProcAddress("eglCreateImageKHR"));
        static auto destroyImage = reinterpret_cast<PFNEGLDESTROYIMAGEKHRPROC>(eglGetProcAddress("eglDestroyImageKHR"));
        static auto targetTexture = reinterpret_cast<PFNGLEGLIMAGETARGETTEXTURE2DOESPROC>(eglGetProcAddress("glEGLImageTargetTexture2DOES"));
        if (clientBuffer == nullptr || createImage == nullptr || targetTexture == nullptr) {
            LOGE("EGL image functions are missing");
            if (fd >= 0) {
                close(fd);
            }
            return false;
        }
        if (vulkanImages_[slot] == EGL_NO_IMAGE_KHR || vulkanGenerations_[slot] != vulkanBridge_.generation()) {
            if (vulkanImages_[slot] != EGL_NO_IMAGE_KHR && destroyImage != nullptr) {
                destroyImage(display_, vulkanImages_[slot]);
            }
            EGLClientBuffer buffer = clientBuffer(vulkanBridge_.hardwareBuffer(slot));
            const EGLint attributes[] = {EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE};
            vulkanImages_[slot] = createImage(display_, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, buffer, attributes);
            if (vulkanImages_[slot] == EGL_NO_IMAGE_KHR) {
                LOGE("eglCreateImageKHR failed: 0x%x", eglGetError());
                if (fd >= 0) {
                    close(fd);
                }
                return false;
            }
            vulkanGenerations_[slot] = vulkanBridge_.generation();
        }
        if (fd >= 0 && !waitOnGpu(fd)) {
            vulkanBridge_.waitFrame();
        }
        targetTexture(GL_TEXTURE_2D, static_cast<GLeglImageOES>(vulkanImages_[slot]));
        vulkanSlot_ = static_cast<int>(slot);
    } else {
        if (fd >= 0) {
            close(fd);
        }
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        if (vulkanTextureWidth_ != width || vulkanTextureHeight_ != height || vulkanGenerations_[0] != vulkanBridge_.generation()) {
            // Also when the texture was backed by a hardware buffer before the bridge fell back to this path.
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, static_cast<GLsizei>(width), static_cast<GLsizei>(height), 0, GL_RGBA, GL_UNSIGNED_BYTE, vulkanBridge_.pixels().data());
            vulkanTextureWidth_ = width;
            vulkanTextureHeight_ = height;
            vulkanGenerations_[0] = vulkanBridge_.generation();
        } else {
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, static_cast<GLsizei>(width), static_cast<GLsizei>(height), GL_RGBA, GL_UNSIGNED_BYTE, vulkanBridge_.pixels().data());
        }
        vulkanSlot_ = -1;
    }
    framebufferTexture_ = texture;
    if (framebuffer_ == 0) {
        glGenFramebuffers(1, &framebuffer_);
    }
    glBindFramebuffer(GL_FRAMEBUFFER, framebuffer_);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, framebufferTexture_, 0);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    framebufferWidth_ = width;
    framebufferHeight_ = height;
    return true;
}

void VideoOutput::destroyVulkanImage() {
    if (display_ != EGL_NO_DISPLAY) {
        static auto destroyImage = reinterpret_cast<PFNEGLDESTROYIMAGEKHRPROC>(eglGetProcAddress("eglDestroyImageKHR"));
        const EglSync& sync = eglSync();
        for (uint32_t i = 0; i < VulkanBridge::kSlots; ++i) {
            if (vulkanImages_[i] != EGL_NO_IMAGE_KHR && destroyImage != nullptr) {
                destroyImage(display_, vulkanImages_[i]);
            }
            if (vulkanReads_[i] != EGL_NO_SYNC_KHR && sync.destroy != nullptr) {
                sync.destroy(display_, vulkanReads_[i]);
            }
        }
    }
    bool current = context_ != EGL_NO_CONTEXT && eglGetCurrentContext() == context_;
    for (uint32_t i = 0; i < VulkanBridge::kSlots; ++i) {
        if (vulkanTextures_[i] != 0) {
            if (framebufferTexture_ == vulkanTextures_[i]) {
                // destroyFramebuffer deletes framebufferTexture_: it is one of these.
                framebufferTexture_ = 0;
            }
            if (current) {
                glDeleteTextures(1, &vulkanTextures_[i]);
            }
        }
        vulkanTextures_[i] = 0;
        vulkanImages_[i] = EGL_NO_IMAGE_KHR;
        vulkanGenerations_[i] = 0;
        vulkanReads_[i] = EGL_NO_SYNC_KHR;
    }
    vulkanSlot_ = -1;
    vulkanTextureWidth_ = 0;
    vulkanTextureHeight_ = 0;
}
