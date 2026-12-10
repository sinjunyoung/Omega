#include "video_output.h"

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

const char* kPlainShader = R"(
precision mediump float;
uniform sampler2D uSource;
varying vec2 vTexCoord;
void main() {
    gl_FragColor = vec4(texture2D(uSource, vTexCoord).rgb, 1.0);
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
    gl_FragColor = vec4(texture2D(uSource, sharpCoord(texel, scale)).rgb, 1.0);
}
)";

const char* kCrtShader = R"(
precision highp float;
uniform sampler2D uSource;
uniform vec2 uSourceSize;
uniform vec2 uOutputSize;
varying vec2 vTexCoord;
void main() {
    vec2 scale = max(uOutputSize / uSourceSize, vec2(1.0));
    vec2 texel = vTexCoord * uSourceSize;
    float sx = max(floor(scale.x), 1.0);
    float region = 0.5 - 0.5 / sx;
    float fromCenter = fract(texel.x) - 0.5;
    float x = floor(texel.x) + (fromCenter - clamp(fromCenter, -region, region)) * sx + 0.5;
    vec2 coord = vec2(x, floor(texel.y) + 0.5) / uSourceSize;
    vec3 color = texture2D(uSource, coord).rgb;
    color = pow(color, vec3(2.2));
    float distance = abs(fract(texel.y) - 0.5) * 2.0;
    float strength = clamp((scale.y - 1.0) / 2.0, 0.0, 1.0);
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
varying vec2 vTexCoord;
void main() {
    vec2 scale = max(uOutputSize / uSourceSize, vec2(1.0));
    vec2 texel = vTexCoord * uSourceSize;
    vec3 color = texture2D(uSource, (floor(texel) + 0.5) / uSourceSize).rgb;
    vec2 edge = abs(fract(texel) - 0.5) * 2.0;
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
    glShaderSource(shader, 1, &source, nullptr);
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

}

VideoOutput::~VideoOutput() {
    std::lock_guard<std::mutex> lock(windowMutex_);
    if (pendingWindow_ != nullptr) {
        ANativeWindow_release(pendingWindow_);
        pendingWindow_ = nullptr;
    }
    if (window_ != nullptr) {
        ANativeWindow_release(window_);
        window_ = nullptr;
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

void VideoOutput::setPixelFormat(retro_pixel_format format) {
    std::lock_guard<std::mutex> lock(frameMutex_);
    format_ = format;
}

void VideoOutput::setFilter(int filter) {
    if (filter >= 0 && filter < static_cast<int>(VideoFilter::Count)) {
        filter_ = filter;
    }
}

void VideoOutput::present(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (data != nullptr && width != 0 && height != 0) {
        convert(data, width, height, pitch);
    }
    render();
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

bool VideoOutput::capture(std::vector<uint32_t>& pixels, unsigned& width, unsigned& height) {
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
    const EGLint configAttributes[] = {
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_NONE,
    };
    EGLint count = 0;
    if (!eglChooseConfig(display_, configAttributes, &config_, 1, &count) || count == 0) {
        LOGE("eglChooseConfig failed");
        return false;
    }
    const EGLint contextAttributes[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
    context_ = eglCreateContext(display_, config_, EGL_NO_CONTEXT, contextAttributes);
    if (context_ == EGL_NO_CONTEXT) {
        LOGE("eglCreateContext failed");
        return false;
    }
    return true;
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
        eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, context_);
        eglDestroySurface(display_, surface_);
        surface_ = EGL_NO_SURFACE;
    }
}

void VideoOutput::destroyContext() {
    if (display_ == EGL_NO_DISPLAY) {
        return;
    }
    if (context_ != EGL_NO_CONTEXT && surface_ != EGL_NO_SURFACE) {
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
    destroySurface();
    eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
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
}

GLuint VideoOutput::program(VideoFilter filter) {
    GLuint& slot = programs_[static_cast<int>(filter)];
    if (slot == 0) {
        slot = link(fragmentFor(filter));
    }
    return slot;
}

void VideoOutput::render() {
    if (!ensureSurface()) {
        return;
    }

    auto filter = static_cast<VideoFilter>(filter_.load());
    unsigned sourceWidth;
    unsigned sourceHeight;
    {
        std::lock_guard<std::mutex> lock(frameMutex_);
        if (frame_.empty()) {
            return;
        }
        sourceWidth = frameWidth_;
        sourceHeight = frameHeight_;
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

    GLint sampling = filter == VideoFilter::Nearest || filter == VideoFilter::Lcd ? GL_NEAREST : GL_LINEAR;
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, sampling);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, sampling);

    EGLint surfaceWidth = 0;
    EGLint surfaceHeight = 0;
    eglQuerySurface(display_, surface_, EGL_WIDTH, &surfaceWidth);
    eglQuerySurface(display_, surface_, EGL_HEIGHT, &surfaceHeight);
    glViewport(0, 0, surfaceWidth, surfaceHeight);
    glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
    glClear(GL_COLOR_BUFFER_BIT);

    GLuint shader = program(filter);
    if (shader == 0) {
        shader = program(VideoFilter::Nearest);
        if (shader == 0) {
            return;
        }
    }
    glUseProgram(shader);
    glUniform1i(glGetUniformLocation(shader, "uSource"), 0);
    GLint sourceSize = glGetUniformLocation(shader, "uSourceSize");
    if (sourceSize >= 0) {
        glUniform2f(sourceSize, static_cast<GLfloat>(sourceWidth), static_cast<GLfloat>(sourceHeight));
    }
    GLint outputSize = glGetUniformLocation(shader, "uOutputSize");
    if (outputSize >= 0) {
        glUniform2f(outputSize, static_cast<GLfloat>(surfaceWidth), static_cast<GLfloat>(surfaceHeight));
    }

    glBindBuffer(GL_ARRAY_BUFFER, 0);
    glEnableVertexAttribArray(0);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), kQuad);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), kQuad + 2);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);

    if (!eglSwapBuffers(display_, surface_)) {
        EGLint error = eglGetError();
        if (error == EGL_BAD_SURFACE || error == EGL_BAD_NATIVE_WINDOW || error == EGL_CONTEXT_LOST) {
            destroySurface();
        }
    }
}
