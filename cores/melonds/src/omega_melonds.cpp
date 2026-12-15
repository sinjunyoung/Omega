#include "omega_melonds.h"

#include <NDS.h>
#include <NDSCart.h>
#include <Savestate.h>
#include <GPU.h>
#include <SPU.h>
#include <Args.h>
#ifdef OGLRENDERER_ENABLED
#include <GPU3D_OpenGL.h>
#include <OpenGLSupport.h>
#endif

#include <algorithm>
#include <array>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <memory>
#include <string>
#include <vector>

#include "half_rate_renderer.h"
#include "libretro.h"

using namespace melonDS;

namespace {

constexpr int kScreenWidth = 256;
constexpr int kScreenHeight = 192;
constexpr double kFrameRate = 33513982.0 / 560190.0;
constexpr double kSampleRate = 48000.0;
constexpr const char* kLayoutKey = "melonds_screen_layout1";
constexpr const char* kRendererKey = "omega_melonds_renderer";
constexpr const char* kScaleKey = "omega_melonds_scale";
constexpr const char* kPotatoKey = "omega_melonds_potato";
constexpr int kMaxScale = 4;

enum class Layout { TopBottom, LeftRight, Hybrid, TopOnly, BottomOnly };

struct Rect {
    int x;
    int y;
    int width;
    int height;
};

struct LayoutGeometry {
    int width;
    int height;
    Rect top;
    Rect bottom;
    Rect extra;
    bool hasTop;
    bool hasBottom;
    bool hasExtra;
};

retro_environment_t environ_cb;
retro_video_refresh_t video_cb;
retro_audio_sample_batch_t audio_batch_cb;
retro_input_poll_t input_poll_cb;
retro_input_state_t input_state_cb;
retro_log_printf_t log_cb;

std::string g_systemDirectory = ".";
std::string g_savePath;
std::vector<uint8_t> g_saveData;
std::unique_ptr<NDS> g_nds;
Layout g_layout = Layout::TopBottom;
std::vector<uint32_t> g_frame;
std::array<int16_t, 4096 * 2> g_audio{};
size_t g_stateSize = 0;
bool g_wantOpenGl = false;
int g_scale = 1;
retro_hw_render_callback g_hw{};
bool g_glReady = false;
bool g_potato = false;
HalfRateRenderer* g_halfRate = nullptr;

#ifdef OGLRENDERER_ENABLED
GLuint g_outputTextures[2] = {0, 0};
GLuint g_blitProgram = 0;
GLuint g_blitVao = 0;
GLuint g_blitBuffer = 0;
GLuint g_softTexture = 0;
bool g_blitReady = false;
#endif

const retro_variable kVariables[] = {
    {kLayoutKey, "Screen layout; top-bottom|left-right|hybrid-top|top|bottom"},
    {kRendererKey, "Renderer; opengl|software"},
    {kScaleKey, "Internal resolution; 2|1|3|4"},
    {kPotatoKey, "Render 3D every other frame; disabled|enabled"},
    {nullptr, nullptr},
};

void installRenderer(std::unique_ptr<Renderer3D> renderer) {
    auto wrapped = std::make_unique<HalfRateRenderer>(std::move(renderer), g_potato);
    g_halfRate = wrapped.get();
    g_nds->GPU.SetRenderer3D(std::move(wrapped));
}

std::string optionValue(const char* key) {
    retro_variable variable{key, nullptr};
    if (environ_cb(RETRO_ENVIRONMENT_GET_VARIABLE, &variable) && variable.value != nullptr) {
        return variable.value;
    }
    return {};
}

Layout parseLayout(const char* value) {
    std::string text = value != nullptr ? value : "";
    if (text == "left-right") return Layout::LeftRight;
    if (text == "hybrid-top") return Layout::Hybrid;
    if (text == "top") return Layout::TopOnly;
    if (text == "bottom") return Layout::BottomOnly;
    return Layout::TopBottom;
}

LayoutGeometry geometryFor(Layout layout) {
    switch (layout) {
        case Layout::LeftRight:
            return {kScreenWidth * 2, kScreenHeight, {0, 0, kScreenWidth, kScreenHeight}, {kScreenWidth, 0, kScreenWidth, kScreenHeight}, {}, true, true, false};
        case Layout::Hybrid:
            return {kScreenWidth * 3, kScreenHeight * 2, {0, 0, kScreenWidth * 2, kScreenHeight * 2}, {kScreenWidth * 2, kScreenHeight, kScreenWidth, kScreenHeight}, {kScreenWidth * 2, 0, kScreenWidth, kScreenHeight}, true, true, true};
        case Layout::TopOnly:
            return {kScreenWidth, kScreenHeight, {0, 0, kScreenWidth, kScreenHeight}, {}, {}, true, false, false};
        case Layout::BottomOnly:
            return {kScreenWidth, kScreenHeight, {}, {0, 0, kScreenWidth, kScreenHeight}, {}, false, true, false};
        case Layout::TopBottom:
        default:
            return {kScreenWidth, kScreenHeight * 2, {0, 0, kScreenWidth, kScreenHeight}, {0, kScreenHeight, kScreenWidth, kScreenHeight}, {}, true, true, false};
    }
}

void readOptions(bool notifyGeometry) {
    retro_variable variable{kLayoutKey, nullptr};
    Layout layout = Layout::TopBottom;
    if (environ_cb(RETRO_ENVIRONMENT_GET_VARIABLE, &variable) && variable.value != nullptr) {
        layout = parseLayout(variable.value);
    }
    bool changed = layout != g_layout;
    g_layout = layout;
    g_potato = optionValue(kPotatoKey) == "enabled";
    if (g_halfRate != nullptr) {
        g_halfRate->setEnabled(g_potato);
    }
    if (changed && notifyGeometry) {
        LayoutGeometry geometry = geometryFor(g_layout);
        retro_game_geometry info{};
        int scale = g_glReady ? g_scale : 1;
        info.base_width = static_cast<unsigned>(geometry.width * scale);
        info.base_height = static_cast<unsigned>(geometry.height * scale);
        info.max_width = static_cast<unsigned>(kScreenWidth * 3 * kMaxScale);
        info.max_height = static_cast<unsigned>(kScreenHeight * 2 * kMaxScale);
        info.aspect_ratio = static_cast<float>(geometry.width) / static_cast<float>(geometry.height);
        environ_cb(RETRO_ENVIRONMENT_SET_GEOMETRY, &info);
    }
}

void blit(const uint32_t* source, const Rect& rect, int stride) {
    if (source == nullptr || rect.width <= 0) {
        return;
    }
    for (int y = 0; y < rect.height; ++y) {
        int sy = y * kScreenHeight / rect.height;
        uint32_t* dst = g_frame.data() + static_cast<size_t>(rect.y + y) * stride + rect.x;
        const uint32_t* src = source + static_cast<size_t>(sy) * kScreenWidth;
        for (int x = 0; x < rect.width; ++x) {
            uint32_t p = src[x * kScreenWidth / rect.width];
            dst[x] = p;
        }
    }
}

void presentSoftware() {
    LayoutGeometry geometry = geometryFor(g_layout);
    g_frame.assign(static_cast<size_t>(geometry.width) * geometry.height, 0);
    int front = g_nds->GPU.FrontBuffer;
    const uint32_t* top = g_nds->GPU.Framebuffer[front][0].get();
    const uint32_t* bottom = g_nds->GPU.Framebuffer[front][1].get();
    if (geometry.hasTop) blit(top, geometry.top, geometry.width);
    if (geometry.hasBottom) blit(bottom, geometry.bottom, geometry.width);
    if (geometry.hasExtra) blit(top, geometry.extra, geometry.width);
    video_cb(g_frame.data(), static_cast<unsigned>(geometry.width), static_cast<unsigned>(geometry.height), static_cast<size_t>(geometry.width) * sizeof(uint32_t));
}

void updateInput() {
    input_poll_cb();
    static const struct { unsigned id; int bit; } kKeys[] = {
        {RETRO_DEVICE_ID_JOYPAD_A, 0}, {RETRO_DEVICE_ID_JOYPAD_B, 1}, {RETRO_DEVICE_ID_JOYPAD_SELECT, 2},
        {RETRO_DEVICE_ID_JOYPAD_START, 3}, {RETRO_DEVICE_ID_JOYPAD_RIGHT, 4}, {RETRO_DEVICE_ID_JOYPAD_LEFT, 5},
        {RETRO_DEVICE_ID_JOYPAD_UP, 6}, {RETRO_DEVICE_ID_JOYPAD_DOWN, 7}, {RETRO_DEVICE_ID_JOYPAD_R, 8},
        {RETRO_DEVICE_ID_JOYPAD_L, 9}, {RETRO_DEVICE_ID_JOYPAD_X, 10}, {RETRO_DEVICE_ID_JOYPAD_Y, 11},
    };
    uint32_t mask = 0xFFF;
    for (const auto& key : kKeys) {
        if (input_state_cb(0, RETRO_DEVICE_JOYPAD, 0, key.id)) {
            mask &= ~(1u << key.bit);
        }
    }
    g_nds->SetKeyMask(mask);

    bool pressed = input_state_cb(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED) != 0;
    LayoutGeometry geometry = geometryFor(g_layout);
    if (pressed && geometry.hasBottom) {
        int px = (input_state_cb(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_X) + 0x7FFF) * geometry.width / 0xFFFE;
        int py = (input_state_cb(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_Y) + 0x7FFF) * geometry.height / 0xFFFE;
        const Rect& b = geometry.bottom;
        if (px >= b.x && px < b.x + b.width && py >= b.y && py < b.y + b.height) {
            int dx = std::clamp((px - b.x) * kScreenWidth / b.width, 0, kScreenWidth - 1);
            int dy = std::clamp((py - b.y) * kScreenHeight / b.height, 0, kScreenHeight - 1);
            g_nds->TouchScreen(static_cast<u16>(dx), static_cast<u16>(dy));
            return;
        }
    }
    g_nds->ReleaseScreen();
}

void drainAudio() {
    while (true) {
        int frames = g_nds->SPU.ReadOutput(g_audio.data(), static_cast<int>(g_audio.size() / 2));
        if (frames <= 0) {
            break;
        }
        audio_batch_cb(g_audio.data(), static_cast<size_t>(frames));
    }
}

#ifdef OGLRENDERER_ENABLED
const char* kBlitVertex = R"(#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;
out vec2 vTexCoord;
void main() {
    vTexCoord = aTexCoord;
    gl_Position = vec4(aPosition, 0.0, 1.0);
}
)";

const char* kBlitFragment = R"(#version 300 es
precision mediump float;
uniform sampler2D uSource;
in vec2 vTexCoord;
out vec4 fragColor;
void main() {
    fragColor = vec4(texture(uSource, vTexCoord).rgb, 1.0);
}
)";

GLuint compileShader(GLenum type, const char* source) {
    GLuint shader = glCreateShader(type);
    glShaderSource(shader, 1, &source, nullptr);
    glCompileShader(shader);
    GLint ok = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char text[512];
        glGetShaderInfoLog(shader, sizeof(text), nullptr, text);
        OmegaMelonDS::log(3, text);
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

bool createBlitter() {
    GLuint vs = compileShader(GL_VERTEX_SHADER, kBlitVertex);
    GLuint fs = compileShader(GL_FRAGMENT_SHADER, kBlitFragment);
    if (vs == 0 || fs == 0) {
        return false;
    }
    g_blitProgram = glCreateProgram();
    glAttachShader(g_blitProgram, vs);
    glAttachShader(g_blitProgram, fs);
    glLinkProgram(g_blitProgram);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(g_blitProgram, GL_LINK_STATUS, &ok);
    if (!ok) {
        return false;
    }
    glGenVertexArrays(1, &g_blitVao);
    glGenBuffers(1, &g_blitBuffer);
    int width = kScreenWidth * g_scale;
    int height = (kScreenHeight * 2 + 2) * g_scale;
    glGenTextures(2, g_outputTextures);
    for (GLuint texture : g_outputTextures) {
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    }
    glGenTextures(1, &g_softTexture);
    glBindTexture(GL_TEXTURE_2D, g_softTexture);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_R, GL_BLUE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_B, GL_RED);
    std::vector<uint32_t> blank(static_cast<size_t>(kScreenWidth) * (kScreenHeight * 2 + 2), 0xFF000000u);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, kScreenWidth, kScreenHeight * 2 + 2, 0, GL_RGBA, GL_UNSIGNED_BYTE, blank.data());
    glBindTexture(GL_TEXTURE_2D, 0);
    return true;
}

void uploadSoftware() {
    int front = g_nds->GPU.FrontBuffer;
    const uint32_t* top = g_nds->GPU.Framebuffer[front][0].get();
    const uint32_t* bottom = g_nds->GPU.Framebuffer[front][1].get();
    glBindTexture(GL_TEXTURE_2D, g_softTexture);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
    if (top != nullptr) {
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, kScreenWidth, kScreenHeight, GL_RGBA, GL_UNSIGNED_BYTE, top);
    }
    if (bottom != nullptr) {
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, kScreenHeight + 2, kScreenWidth, kScreenHeight, GL_RGBA, GL_UNSIGNED_BYTE, bottom);
    }
    glBindTexture(GL_TEXTURE_2D, 0);
}

void destroyBlitter() {
    if (g_softTexture != 0) glDeleteTextures(1, &g_softTexture);
    g_softTexture = 0;
    g_blitReady = false;
    if (g_blitProgram != 0) glDeleteProgram(g_blitProgram);
    if (g_blitVao != 0) glDeleteVertexArrays(1, &g_blitVao);
    if (g_blitBuffer != 0) glDeleteBuffers(1, &g_blitBuffer);
    if (g_outputTextures[0] != 0) glDeleteTextures(2, g_outputTextures);
    g_blitProgram = 0;
    g_blitVao = 0;
    g_blitBuffer = 0;
    g_outputTextures[0] = g_outputTextures[1] = 0;
}

void appendQuad(std::vector<float>& vertices, const Rect& rect, int width, int height, float v0, float v1) {
    float x0 = static_cast<float>(rect.x) / width * 2.0f - 1.0f;
    float x1 = static_cast<float>(rect.x + rect.width) / width * 2.0f - 1.0f;
    float yTop = 1.0f - static_cast<float>(rect.y) / height * 2.0f;
    float yBottom = 1.0f - static_cast<float>(rect.y + rect.height) / height * 2.0f;
    const float quad[] = {
        x0, yBottom, 0.0f, v0,
        x1, yBottom, 1.0f, v0,
        x0, yTop, 0.0f, v1,
        x1, yBottom, 1.0f, v0,
        x1, yTop, 1.0f, v1,
        x0, yTop, 0.0f, v1,
    };
    vertices.insert(vertices.end(), std::begin(quad), std::end(quad));
}

void presentHardware(GLuint texture, int scale) {
    LayoutGeometry geometry = geometryFor(g_layout);
    int width = geometry.width * scale;
    int height = geometry.height * scale;
    const float total = static_cast<float>(kScreenHeight * 2 + 2);
    const float topLow = static_cast<float>(kScreenHeight + 2) / total;
    const float bottomHigh = static_cast<float>(kScreenHeight) / total;
    std::vector<float> vertices;
    if (geometry.hasTop) appendQuad(vertices, geometry.top, geometry.width, geometry.height, bottomHigh, 0.0f);
    if (geometry.hasBottom) appendQuad(vertices, geometry.bottom, geometry.width, geometry.height, 1.0f, topLow);
    if (geometry.hasExtra) appendQuad(vertices, geometry.extra, geometry.width, geometry.height, bottomHigh, 0.0f);

    glBindFramebuffer(GL_FRAMEBUFFER, static_cast<GLuint>(g_hw.get_current_framebuffer()));
    glViewport(0, 0, width, height);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_STENCIL_TEST);
    glDisable(GL_SCISSOR_TEST);
    glDisable(GL_BLEND);
    glDisable(GL_CULL_FACE);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
    glClear(GL_COLOR_BUFFER_BIT);
    glUseProgram(g_blitProgram);
    glUniform1i(glGetUniformLocation(g_blitProgram, "uSource"), 0);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, texture);
    glBindSampler(0, 0);
    glBindVertexArray(g_blitVao);
    glBindBuffer(GL_ARRAY_BUFFER, g_blitBuffer);
    glBufferData(GL_ARRAY_BUFFER, static_cast<GLsizeiptr>(vertices.size() * sizeof(float)), vertices.data(), GL_STREAM_DRAW);
    glEnableVertexAttribArray(0);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(float), nullptr);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(float), reinterpret_cast<void*>(2 * sizeof(float)));
    glDrawArrays(GL_TRIANGLES, 0, static_cast<GLsizei>(vertices.size() / 4));
    glBindVertexArray(0);
    glBindBuffer(GL_ARRAY_BUFFER, 0);
    glBindTexture(GL_TEXTURE_2D, 0);
    glUseProgram(0);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    video_cb(RETRO_HW_FRAME_BUFFER_VALID, static_cast<unsigned>(width), static_cast<unsigned>(height), 0);
}

int g_probeFrame = 0;

void logf(const char* format, ...) {
    char text[1024];
    va_list args;
    va_start(args, format);
    vsnprintf(text, sizeof(text), format, args);
    va_end(args);
    OmegaMelonDS::log(1, text);
    std::ofstream file(g_systemDirectory + "/omega_melonds_diag.txt", std::ios::app);
    file << text << '\n';
}

const char* glText(GLenum name) {
    const GLubyte* value = glGetString(name);
    return value != nullptr ? reinterpret_cast<const char*>(value) : "?";
}

const int kProbePoints[][2] = {{210, 121}, {128, 14}, {53, 89}, {128, 96}};

std::string readTexture(GLuint texture, int scale) {
    GLint packBuffer = 0;
    glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING, &packBuffer);
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    glPixelStorei(GL_PACK_ALIGNMENT, 1);
    GLuint fbo = 0;
    glGenFramebuffers(1, &fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
    std::string out;
    if (packBuffer != 0) {
        out = " pbo";
    }
    if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
        out = " incomplete";
    } else {
        for (const auto& point : kProbePoints) {
            uint8_t px[4] = {0, 0, 0, 0};
            glReadPixels(point[0] * scale, point[1] * scale, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
            char text[48];
            snprintf(text, sizeof(text), " (%d,%d)=%02X%02X%02X%02X", point[0], point[1], px[0], px[1], px[2], px[3]);
            out += text;
        }
    }
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glDeleteFramebuffers(1, &fbo);
    glBindBuffer(GL_PIXEL_PACK_BUFFER, static_cast<GLuint>(packBuffer));
    return out;
}

std::string readCpuFramebuffer() {
    int front = g_nds->GPU.FrontBuffer;
    const uint32_t* top = g_nds->GPU.Framebuffer[front][0].get();
    const uint32_t* bottom = g_nds->GPU.Framebuffer[front][1].get();
    std::string out;
    for (const auto& point : kProbePoints) {
        int y = point[1];
        const uint32_t* screen = top;
        if (y >= kScreenHeight) {
            y -= kScreenHeight + 2;
            screen = bottom;
        }
        char text[48];
        snprintf(text, sizeof(text), " (%d,%d)=%08X", point[0], point[1], screen != nullptr ? screen[y * kScreenWidth + point[0]] : 0u);
        out += text;
    }
    return out;
}

void probeBlitter() {
    const uint8_t input[16] = {0xFF, 0x00, 0x00, 0xFF, 0x00, 0xFF, 0x00, 0xFF, 0x00, 0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF};
    GLuint source = 0;
    GLuint target = 0;
    GLuint fbo = 0;
    glGenTextures(1, &source);
    glBindTexture(GL_TEXTURE_2D, source);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 2, 2, 0, GL_RGBA, GL_UNSIGNED_BYTE, input);
    glGenTextures(1, &target);
    glBindTexture(GL_TEXTURE_2D, target);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 2, 2, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    glGenFramebuffers(1, &fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target, 0);
    const float quad[] = {
        -1.0f, -1.0f, 0.0f, 0.0f,
        1.0f, -1.0f, 1.0f, 0.0f,
        -1.0f, 1.0f, 0.0f, 1.0f,
        1.0f, -1.0f, 1.0f, 0.0f,
        1.0f, 1.0f, 1.0f, 1.0f,
        -1.0f, 1.0f, 0.0f, 1.0f,
    };
    glViewport(0, 0, 2, 2);
    glDisable(GL_BLEND);
    glDisable(GL_SCISSOR_TEST);
    glUseProgram(g_blitProgram);
    glUniform1i(glGetUniformLocation(g_blitProgram, "uSource"), 0);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, source);
    glBindVertexArray(g_blitVao);
    glBindBuffer(GL_ARRAY_BUFFER, g_blitBuffer);
    glBufferData(GL_ARRAY_BUFFER, sizeof(quad), quad, GL_STREAM_DRAW);
    glEnableVertexAttribArray(0);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(float), nullptr);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(float), reinterpret_cast<void*>(2 * sizeof(float)));
    glDrawArrays(GL_TRIANGLES, 0, 6);
    uint8_t output[16] = {};
    glReadPixels(0, 0, 2, 2, GL_RGBA, GL_UNSIGNED_BYTE, output);
    glBindVertexArray(0);
    glBindBuffer(GL_ARRAY_BUFFER, 0);
    glUseProgram(0);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindTexture(GL_TEXTURE_2D, 0);
    glDeleteFramebuffers(1, &fbo);
    glDeleteTextures(1, &target);
    glDeleteTextures(1, &source);
    logf("diag blit in=FF0000FF 00FF00FF 0000FFFF FFFFFFFF out=%02X%02X%02X%02X %02X%02X%02X%02X %02X%02X%02X%02X %02X%02X%02X%02X",
         output[0], output[1], output[2], output[3], output[4], output[5], output[6], output[7],
         output[8], output[9], output[10], output[11], output[12], output[13], output[14], output[15]);
}

std::string probeShader(const char* fragment, GLenum internalFormat, GLenum format, const uint8_t* texel) {
    GLuint vs = compileShader(GL_VERTEX_SHADER, kBlitVertex);
    GLuint fs = compileShader(GL_FRAGMENT_SHADER, fragment);
    if (vs == 0 || fs == 0) {
        return "compile-failed";
    }
    GLuint program = glCreateProgram();
    glAttachShader(program, vs);
    glAttachShader(program, fs);
    glLinkProgram(program);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLuint source = 0;
    GLuint target = 0;
    GLuint fbo = 0;
    glGenTextures(1, &source);
    glBindTexture(GL_TEXTURE_2D, source);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    glTexImage2D(GL_TEXTURE_2D, 0, internalFormat, 1, 1, 0, format, GL_UNSIGNED_BYTE, texel);
    glGenTextures(1, &target);
    glBindTexture(GL_TEXTURE_2D, target);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    glGenFramebuffers(1, &fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target, 0);
    const float quad[] = {
        -1.0f, -1.0f, 0.0f, 0.0f, 1.0f, -1.0f, 1.0f, 0.0f, -1.0f, 1.0f, 0.0f, 1.0f,
        1.0f, -1.0f, 1.0f, 0.0f, 1.0f, 1.0f, 1.0f, 1.0f, -1.0f, 1.0f, 0.0f, 1.0f,
    };
    glViewport(0, 0, 1, 1);
    glUseProgram(program);
    glUniform1i(glGetUniformLocation(program, "uSource"), 0);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, source);
    glBindVertexArray(g_blitVao);
    glBindBuffer(GL_ARRAY_BUFFER, g_blitBuffer);
    glBufferData(GL_ARRAY_BUFFER, sizeof(quad), quad, GL_STREAM_DRAW);
    glEnableVertexAttribArray(0);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(float), nullptr);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(float), reinterpret_cast<void*>(2 * sizeof(float)));
    glDrawArrays(GL_TRIANGLES, 0, 6);
    uint8_t px[4] = {0, 0, 0, 0};
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    glReadPixels(0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
    glBindVertexArray(0);
    glBindBuffer(GL_ARRAY_BUFFER, 0);
    glUseProgram(0);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindTexture(GL_TEXTURE_2D, 0);
    glDeleteFramebuffers(1, &fbo);
    glDeleteTextures(1, &target);
    glDeleteTextures(1, &source);
    glDeleteProgram(program);
    char text[16];
    snprintf(text, sizeof(text), "%02X%02X%02X%02X", px[0], px[1], px[2], px[3]);
    return text;
}

void probeShaders() {
    const uint8_t texel[4] = {0xC0, 0x40, 0x10, 0x80};
    const char* integerFragment = R"(#version 300 es
precision highp float;
precision highp int;
precision highp usampler2D;
uniform usampler2D uSource;
out vec4 fragColor;
void main() {
    ivec4 p = ivec4(texelFetch(uSource, ivec2(0, 0), 0));
    fragColor = vec4(p) / 255.0;
}
)";
    const char* integerSwizzleFragment = R"(#version 300 es
precision highp float;
precision highp int;
precision highp usampler2D;
uniform usampler2D uSource;
out vec4 fragColor;
void main() {
    ivec4 p = ivec4(texelFetch(uSource, ivec2(0, 0), 0));
    fragColor = vec4(vec3(p.bgr) / 255.0, 1.0);
}
)";
    const char* floatSwizzleFragment = R"(#version 300 es
precision highp float;
uniform sampler2D uSource;
out vec4 fragColor;
void main() {
    ivec4 p = ivec4(texelFetch(uSource, ivec2(0, 0), 0).bgra * vec4(255.0, 255.0, 255.0, 255.0));
    fragColor = vec4(p) / 255.0;
}
)";
    std::string a = probeShader(integerFragment, GL_RGBA8UI, GL_RGBA_INTEGER, texel);
    std::string b = probeShader(integerSwizzleFragment, GL_RGBA8UI, GL_RGBA_INTEGER, texel);
    std::string c = probeShader(floatSwizzleFragment, GL_RGBA, GL_RGBA, texel);
    logf("diag shader in=C0401080 uint=%s (expect C0401080) uint.bgr=%s (expect 1040C0FF) float.bgra=%s (expect 1040C080)", a.c_str(), b.c_str(), c.c_str());
}

void probeFrame(const char* path, GLuint texture, int scale) {
    ++g_probeFrame;
    if (g_probeFrame % 600 != 300 || g_probeFrame > 3300) {
        return;
    }
    std::string gpu = texture != 0 ? readTexture(texture, scale) : std::string(" -");
    std::string cpu = readCpuFramebuffer();
    logf("diag frame=%d path=%s scale=%d texture:%s cpu:%s", g_probeFrame, path, scale, gpu.c_str(), cpu.c_str());
}

void contextReset() {
    if (!g_nds) {
        return;
    }
    g_probeFrame = 0;
    logf("diag gl vendor=%s renderer=%s version=%s", glText(GL_VENDOR), glText(GL_RENDERER), glText(GL_VERSION));
    g_blitReady = createBlitter();
    if (g_blitReady) {
        probeBlitter();
        probeShaders();
    }
    if (!g_blitReady) {
        OmegaMelonDS::log(3, "OpenGL presentation unavailable");
        destroyBlitter();
        g_glReady = false;
        return;
    }
    auto renderer = GLRenderer::New();
    if (!renderer) {
        OmegaMelonDS::log(2, "OpenGL renderer unavailable, using software rendering");
        g_glReady = false;
        return;
    }
    renderer->SetRenderSettings(true, g_scale);
    installRenderer(std::move(renderer));
    g_glReady = true;
    OmegaMelonDS::log(1, "OpenGL renderer ready");
    LayoutGeometry geometry = geometryFor(g_layout);
    retro_game_geometry info{};
    info.base_width = static_cast<unsigned>(geometry.width * g_scale);
    info.base_height = static_cast<unsigned>(geometry.height * g_scale);
    info.max_width = static_cast<unsigned>(kScreenWidth * 3 * kMaxScale);
    info.max_height = static_cast<unsigned>(kScreenHeight * 2 * kMaxScale);
    info.aspect_ratio = static_cast<float>(geometry.width) / static_cast<float>(geometry.height);
    environ_cb(RETRO_ENVIRONMENT_SET_GEOMETRY, &info);
}

void contextDestroy() {
    if (g_glReady && g_nds) {
        installRenderer(std::make_unique<SoftRenderer>());
    }
    destroyBlitter();
    g_glReady = false;
}
#endif

std::string baseName(const std::string& path) {
    size_t slash = path.find_last_of("/\\");
    std::string name = slash == std::string::npos ? path : path.substr(slash + 1);
    size_t dot = name.find_last_of('.');
    return dot == std::string::npos ? name : name.substr(0, dot);
}

std::vector<uint8_t> readFile(const std::string& path) {
    std::ifstream input(path, std::ios::binary);
    if (!input) {
        return {};
    }
    return std::vector<uint8_t>(std::istreambuf_iterator<char>(input), std::istreambuf_iterator<char>());
}

}

namespace OmegaMelonDS {

const std::string& systemDirectory() {
    return g_systemDirectory;
}

void log(int level, const char* message) {
    if (log_cb != nullptr) {
        static const retro_log_level levels[] = {RETRO_LOG_DEBUG, RETRO_LOG_INFO, RETRO_LOG_WARN, RETRO_LOG_ERROR};
        log_cb(levels[std::clamp(level, 0, 3)], "%s", message);
    }
}

void writeSave(const uint8_t* data, uint32_t length, uint32_t offset, uint32_t count) {
    if (g_savePath.empty() || data == nullptr) {
        return;
    }
    if (g_saveData.size() != length) {
        g_saveData.assign(data, data + length);
    } else {
        std::memcpy(g_saveData.data() + offset, data + offset, std::min<uint32_t>(count, length - offset));
    }
    std::ofstream output(g_savePath, std::ios::binary | std::ios::trunc);
    output.write(reinterpret_cast<const char*>(g_saveData.data()), static_cast<std::streamsize>(g_saveData.size()));
}

}

extern "C" {

RETRO_API void retro_set_environment(retro_environment_t cb) {
    environ_cb = cb;
    retro_log_callback logging{};
    if (environ_cb(RETRO_ENVIRONMENT_GET_LOG_INTERFACE, &logging)) {
        log_cb = logging.log;
    }
    environ_cb(RETRO_ENVIRONMENT_SET_VARIABLES, const_cast<retro_variable*>(kVariables));
}

RETRO_API void retro_set_video_refresh(retro_video_refresh_t cb) { video_cb = cb; }
RETRO_API void retro_set_audio_sample(retro_audio_sample_t) {}
RETRO_API void retro_set_audio_sample_batch(retro_audio_sample_batch_t cb) { audio_batch_cb = cb; }
RETRO_API void retro_set_input_poll(retro_input_poll_t cb) { input_poll_cb = cb; }
RETRO_API void retro_set_input_state(retro_input_state_t cb) { input_state_cb = cb; }

RETRO_API void retro_init(void) {}

RETRO_API void retro_deinit(void) {
    g_halfRate = nullptr;
    g_nds.reset();
}

RETRO_API unsigned retro_api_version(void) { return RETRO_API_VERSION; }

RETRO_API void retro_get_system_info(retro_system_info* info) {
    std::memset(info, 0, sizeof(*info));
    info->library_name = "melonDS (Omega)";
    info->library_version = "1.1";
    info->valid_extensions = "nds";
    info->need_fullpath = true;
    info->block_extract = true;
}

RETRO_API void retro_get_system_av_info(retro_system_av_info* info) {
    LayoutGeometry geometry = geometryFor(g_layout);
    std::memset(info, 0, sizeof(*info));
    int scale = g_wantOpenGl ? g_scale : 1;
    info->geometry.base_width = static_cast<unsigned>(geometry.width * scale);
    info->geometry.base_height = static_cast<unsigned>(geometry.height * scale);
    info->geometry.max_width = static_cast<unsigned>(kScreenWidth * 3 * kMaxScale);
    info->geometry.max_height = static_cast<unsigned>(kScreenHeight * 2 * kMaxScale);
    info->geometry.aspect_ratio = static_cast<float>(geometry.width) / static_cast<float>(geometry.height);
    info->timing.fps = kFrameRate;
    info->timing.sample_rate = kSampleRate;
}

RETRO_API void retro_set_controller_port_device(unsigned, unsigned) {}

RETRO_API void retro_reset(void) {
    if (g_nds) {
        g_nds->Reset();
        if (g_nds->NeedsDirectBoot()) {
            std::string name;
            g_nds->SetupDirectBoot(name);
        }
        g_nds->Start();
    }
}

RETRO_API void retro_run(void) {
    if (!g_nds) {
        return;
    }
    bool updated = false;
    if (environ_cb(RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE, &updated) && updated) {
        readOptions(true);
    }
    updateInput();
#ifdef OGLRENDERER_ENABLED
    if (g_glReady) {
        auto& renderer = g_nds->GPU.GetRenderer3D();
        while (renderer.NeedsShaderCompile()) {
            int current = 0;
            int count = 0;
            renderer.ShaderCompileStep(current, count);
        }
        int back = g_nds->GPU.FrontBuffer ? 0 : 1;
        renderer.SetOutputTexture(back, g_outputTextures[back]);
        g_nds->RunFrame();
        probeFrame("gpu", g_outputTextures[back], g_scale);
        presentHardware(g_outputTextures[back], g_scale);
        drainAudio();
        return;
    }
    if (g_wantOpenGl) {
        g_nds->RunFrame();
        if (g_blitReady) {
            uploadSoftware();
            probeFrame("soft-upload", g_softTexture, 1);
            presentHardware(g_softTexture, 1);
        }
        drainAudio();
        return;
    }
#endif
    g_nds->RunFrame();
    presentSoftware();
    drainAudio();
}

RETRO_API size_t retro_serialize_size(void) {
    if (!g_nds) {
        return 0;
    }
    if (g_stateSize == 0) {
        Savestate state;
        g_nds->DoSavestate(&state);
        state.Finish();
        g_stateSize = state.Length() + 1024 * 1024;
    }
    return g_stateSize;
}

RETRO_API bool retro_serialize(void* data, size_t size) {
    if (!g_nds) {
        return false;
    }
    Savestate state;
    if (!g_nds->DoSavestate(&state) || state.Error) {
        return false;
    }
    state.Finish();
    if (state.Length() > size) {
        return false;
    }
    std::memset(data, 0, size);
    std::memcpy(data, state.Buffer(), state.Length());
    return true;
}

RETRO_API bool retro_unserialize(const void* data, size_t size) {
    if (!g_nds) {
        return false;
    }
    if (size < 12) {
        return false;
    }
    u32 length = 0;
    std::memcpy(&length, static_cast<const uint8_t*>(data) + 8, sizeof(length));
    if (length == 0 || length > size) {
        return false;
    }
    std::vector<uint8_t> copy(static_cast<const uint8_t*>(data), static_cast<const uint8_t*>(data) + length);
    Savestate state(copy.data(), length, false);
    if (state.Error) {
        return false;
    }
    return g_nds->DoSavestate(&state) && !state.Error;
}

RETRO_API void retro_cheat_reset(void) {}
RETRO_API void retro_cheat_set(unsigned, bool, const char*) {}

RETRO_API bool retro_load_game(const retro_game_info* game) {
    if (game == nullptr || game->path == nullptr) {
        return false;
    }
    const char* directory = nullptr;
    if (environ_cb(RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY, &directory) && directory != nullptr) {
        g_systemDirectory = directory;
    }
    const char* saveDirectory = nullptr;
    environ_cb(RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY, &saveDirectory);
    std::string saveRoot = saveDirectory != nullptr ? saveDirectory : g_systemDirectory;
    g_savePath = saveRoot + "/" + baseName(game->path) + ".sav";

    retro_pixel_format format = RETRO_PIXEL_FORMAT_XRGB8888;
    if (!environ_cb(RETRO_ENVIRONMENT_SET_PIXEL_FORMAT, &format)) {
        return false;
    }
    readOptions(false);
    g_scale = std::clamp(std::atoi(optionValue(kScaleKey).c_str()), 1, kMaxScale);
    g_wantOpenGl = false;
#ifdef OGLRENDERER_ENABLED
    if (optionValue(kRendererKey) != "software") {
        g_hw = retro_hw_render_callback{};
        g_hw.context_type = RETRO_HW_CONTEXT_OPENGLES_VERSION;
        g_hw.version_major = 3;
        g_hw.version_minor = 2;
        g_hw.context_reset = contextReset;
        g_hw.context_destroy = contextDestroy;
        g_hw.depth = false;
        g_hw.stencil = false;
        g_hw.bottom_left_origin = true;
        g_wantOpenGl = environ_cb(RETRO_ENVIRONMENT_SET_HW_RENDER, &g_hw);
    }
#endif

    std::vector<uint8_t> rom = readFile(game->path);
    if (rom.empty()) {
        return false;
    }
    g_saveData = readFile(g_savePath);

    NDSArgs args;
    args.OutputSampleRate = kSampleRate;
    g_halfRate = nullptr;
    g_nds = std::make_unique<NDS>(std::move(args), nullptr);
    installRenderer(std::make_unique<SoftRenderer>());
    g_nds->Reset();

    NDSCart::NDSCartArgs cartArgs{};
    if (!g_saveData.empty()) {
        cartArgs.SRAM = std::make_unique<u8[]>(g_saveData.size());
        std::memcpy(cartArgs.SRAM.get(), g_saveData.data(), g_saveData.size());
        cartArgs.SRAMLength = static_cast<u32>(g_saveData.size());
    }
    auto cart = NDSCart::ParseROM(rom.data(), static_cast<u32>(rom.size()), nullptr, std::move(cartArgs));
    if (!cart) {
        g_nds.reset();
        return false;
    }
    g_nds->SetNDSCart(std::move(cart));
    std::string name;
    g_nds->SetupDirectBoot(name);
    g_nds->Start();
    g_stateSize = 0;
    return true;
}

RETRO_API bool retro_load_game_special(unsigned, const retro_game_info*, size_t) { return false; }

RETRO_API void retro_unload_game(void) {
    g_halfRate = nullptr;
    g_nds.reset();
    g_frame.clear();
}

RETRO_API unsigned retro_get_region(void) { return RETRO_REGION_NTSC; }
RETRO_API void* retro_get_memory_data(unsigned) { return nullptr; }
RETRO_API size_t retro_get_memory_size(unsigned) { return 0; }

}
