#include "omega_melonds.h"

#include <NDS.h>
#include <NDSCart.h>
#include <Savestate.h>
#include <GPU.h>
#include <SPU.h>
#include <Args.h>

#include <algorithm>
#include <array>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <memory>
#include <string>
#include <vector>

#include "libretro.h"

using namespace melonDS;

namespace {

constexpr int kScreenWidth = 256;
constexpr int kScreenHeight = 192;
constexpr double kFrameRate = 33513982.0 / 560190.0;
constexpr double kSampleRate = 48000.0;
constexpr const char* kLayoutKey = "melonds_screen_layout1";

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

const retro_variable kVariables[] = {
    {kLayoutKey, "Screen layout; top-bottom|left-right|hybrid-top|top|bottom"},
    {nullptr, nullptr},
};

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
    if (changed && notifyGeometry) {
        LayoutGeometry geometry = geometryFor(g_layout);
        retro_game_geometry info{};
        info.base_width = static_cast<unsigned>(geometry.width);
        info.base_height = static_cast<unsigned>(geometry.height);
        info.max_width = kScreenWidth * 3;
        info.max_height = kScreenHeight * 2;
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
            dst[x] = ((p & 0xFFu) << 16) | (p & 0xFF00u) | ((p >> 16) & 0xFFu);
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
    info->geometry.base_width = static_cast<unsigned>(geometry.width);
    info->geometry.base_height = static_cast<unsigned>(geometry.height);
    info->geometry.max_width = kScreenWidth * 3;
    info->geometry.max_height = kScreenHeight * 2;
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

    std::vector<uint8_t> rom = readFile(game->path);
    if (rom.empty()) {
        return false;
    }
    g_saveData = readFile(g_savePath);

    NDSArgs args;
    args.OutputSampleRate = kSampleRate;
    g_nds = std::make_unique<NDS>(std::move(args), nullptr);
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
    g_nds.reset();
    g_frame.clear();
}

RETRO_API unsigned retro_get_region(void) { return RETRO_REGION_NTSC; }
RETRO_API void* retro_get_memory_data(unsigned) { return nullptr; }
RETRO_API size_t retro_get_memory_size(unsigned) { return 0; }

}
