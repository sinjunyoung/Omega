#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <jni.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <map>
#include <mutex>
#include <thread>
#include <string>
#include <vector>

#include "audio_output.h"
#include "libretro.h"
#include "state_file.h"
#include "log.h"
#include "time_stretch.h"
#include "video_output.h"

namespace {

struct CoreApi {
    void* handle = nullptr;
    void (*init)() = nullptr;
    void (*deinit)() = nullptr;
    unsigned (*apiVersion)() = nullptr;
    void (*getSystemInfo)(retro_system_info*) = nullptr;
    void (*getSystemAvInfo)(retro_system_av_info*) = nullptr;
    void (*setEnvironment)(retro_environment_t) = nullptr;
    void (*setVideoRefresh)(retro_video_refresh_t) = nullptr;
    void (*setAudioSample)(retro_audio_sample_t) = nullptr;
    void (*setAudioSampleBatch)(retro_audio_sample_batch_t) = nullptr;
    void (*setInputPoll)(retro_input_poll_t) = nullptr;
    void (*setInputState)(retro_input_state_t) = nullptr;
    void (*setControllerPortDevice)(unsigned, unsigned) = nullptr;
    void (*reset)() = nullptr;
    void (*run)() = nullptr;
    size_t (*serializeSize)() = nullptr;
    bool (*serialize)(void*, size_t) = nullptr;
    bool (*unserialize)(const void*, size_t) = nullptr;
    bool (*loadGame)(const retro_game_info*) = nullptr;
    void (*unloadGame)() = nullptr;
    void* (*getMemoryData)(unsigned) = nullptr;
    size_t (*getMemorySize)(unsigned) = nullptr;
    uint64_t (*gameFrames)() = nullptr;
};

constexpr int kMaxPorts = 4;
constexpr int kMaxStretchTempo = 4;
constexpr double kMinStretchTempo = 0.5;
constexpr double kSlowStretchStart = 0.98;
constexpr int kButtonCount = 16;

struct HostState {
    CoreApi api;
    std::thread::id runThread;
    std::mutex pendingMutex;
    bool pendingHardwareFrame = false;
    unsigned pendingWidth = 0;
    unsigned pendingHeight = 0;
    bool coreInitialized = false;
    bool gameLoaded = false;
    std::string systemDirectory;
    std::string saveDirectory;
    std::string sramPath;
    std::vector<uint8_t> romData;
    retro_system_av_info avInfo{};
    VideoOutput video;
    AudioOutput audio;
    // Written on the UI thread (touch, gamepad), read on the core thread in inputState
    std::atomic<int16_t> buttons[kMaxPorts][kButtonCount]{};
    std::atomic<int16_t> analog[kMaxPorts][2][2]{};
    std::atomic<int16_t> pointerX{0};
    std::atomic<int16_t> pointerY{0};
    std::atomic<int16_t> pointerPressed{0};
    bool muteAudio = false;
    bool stretchAudio = false;
    // Whether the last audio written went through the stretcher: writeAudio hands over between the
    // two paths without losing or repeating sound
    bool stretchActive = false;
    double audioTempo = 1.0;
    int fastForward = 1;
    TimeStretch stretch;
    std::vector<int16_t> stretched;
    retro_disk_control_ext_callback disk{};
    bool hasDisk = false;
    retro_audio_callback audioCallback{};
    retro_frame_time_callback frameTime{};
    retro_keyboard_event_t keyboardEvent = nullptr;
    std::atomic<bool> textInputRequested{false};
    // Errors the core asked the frontend to show (mkxp-z's Ruby exception is one): the game screen
    // takes them in turn
    std::mutex messageLock;
    std::string errorMessage;
    uint64_t audioFramesWritten = 0;
    std::atomic<uint64_t> shownFrames{0};
    std::atomic<uint64_t> gameFrames{0};
    double audioFramesOwed = 0.0;
    std::map<std::string, std::string> options;
    std::map<std::string, std::string> overrides;
    bool optionsChanged = false;
};

constexpr unsigned kEnvironmentSetTextInput = RETRO_ENVIRONMENT_PRIVATE | 0x4F01;
constexpr const char* kHardwareApiKey = "omega_hw_api";
constexpr const char* kPortDeviceKey = "omega_port_device";

HostState* g_host = nullptr;
std::map<std::string, std::string> g_pendingOverrides;

void coreLog(retro_log_level level, const char* fmt, ...) {
    char message[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(message, sizeof(message), fmt, args);
    va_end(args);
    int priority = ANDROID_LOG_DEBUG;
    switch (level) {
        case RETRO_LOG_INFO: priority = ANDROID_LOG_INFO; break;
        case RETRO_LOG_WARN: priority = ANDROID_LOG_WARN; break;
        case RETRO_LOG_ERROR: priority = ANDROID_LOG_ERROR; break;
        default: break;
    }
    __android_log_print(priority, "OmegaCore", "%s", message);
}

const std::map<std::string, std::string>& hostDefaults() {
    static const std::map<std::string, std::string> defaults = {
        {"citra_graphics_api", "OpenGL"},
        {"mkxp-z_saveStateSize", "1024"},
        {"swanstation_GPU_Renderer", "Software"},
    };
    return defaults;
}

void defineOption(const char* key, const char* fallback) {
    if (key == nullptr) {
        return;
    }
    auto preferred = hostDefaults().find(key);
    if (preferred != hostDefaults().end()) {
        fallback = preferred->second.c_str();
    }
    auto overridden = g_host->overrides.find(key);
    g_host->options[key] = overridden != g_host->overrides.end() ? overridden->second : (fallback != nullptr ? fallback : "");
}

void defineOptions(const retro_core_option_definition* definitions) {
    for (const auto* d = definitions; d != nullptr && d->key != nullptr; ++d) {
        defineOption(d->key, d->default_value != nullptr ? d->default_value : d->values[0].value);
    }
}

void defineOptionsV2(const retro_core_options_v2* options) {
    if (options == nullptr) {
        return;
    }
    for (const auto* d = options->definitions; d != nullptr && d->key != nullptr; ++d) {
        defineOption(d->key, d->default_value != nullptr ? d->default_value : d->values[0].value);
    }
}

void defineVariables(const retro_variable* variables) {
    for (const auto* v = variables; v != nullptr && v->key != nullptr; ++v) {
        std::string spec = v->value != nullptr ? v->value : "";
        auto start = spec.find("; ");
        std::string values = start == std::string::npos ? spec : spec.substr(start + 2);
        defineOption(v->key, values.substr(0, values.find('|')).c_str());
    }
}

bool environment(unsigned cmd, void* data) {
    switch (cmd) {
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            *static_cast<bool*>(data) = true;
            return true;
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
            *static_cast<const char**>(data) = g_host->systemDirectory.c_str();
            return true;
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            *static_cast<const char**>(data) = g_host->saveDirectory.c_str();
            return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
            auto format = *static_cast<const retro_pixel_format*>(data);
            if (format != RETRO_PIXEL_FORMAT_0RGB1555 && format != RETRO_PIXEL_FORMAT_RGB565 && format != RETRO_PIXEL_FORMAT_XRGB8888) {
                return false;
            }
            g_host->video.setPixelFormat(format);
            return true;
        }
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            static_cast<retro_log_callback*>(data)->log = coreLog;
            return true;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            *static_cast<bool*>(data) = g_host->optionsChanged;
            g_host->optionsChanged = false;
            return true;
        case RETRO_ENVIRONMENT_SET_GEOMETRY: {
            const auto* geometry = static_cast<const retro_game_geometry*>(data);
            g_host->avInfo.geometry = *geometry;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
            *static_cast<unsigned*>(data) = 2;
            return true;
        case RETRO_ENVIRONMENT_SET_VARIABLES:
            defineVariables(static_cast<const retro_variable*>(data));
            return true;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS:
            defineOptions(static_cast<const retro_core_option_definition*>(data));
            return true;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL:
            if (data != nullptr) {
                defineOptions(static_cast<const retro_core_options_intl*>(data)->us);
            }
            return true;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2:
            defineOptionsV2(static_cast<const retro_core_options_v2*>(data));
            return true;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL:
            if (data != nullptr) {
                defineOptionsV2(static_cast<const retro_core_options_v2_intl*>(data)->us);
            }
            return true;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
            return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            auto* variable = static_cast<retro_variable*>(data);
            if (variable == nullptr || variable->key == nullptr) {
                return false;
            }
            auto found = g_host->options.find(variable->key);
            if (found == g_host->options.end()) {
                variable->value = nullptr;
                return false;
            }
            variable->value = found->second.c_str();
            return true;
        }
        case RETRO_ENVIRONMENT_SET_HW_RENDER:
            return data != nullptr && g_host->video.setHardware(static_cast<retro_hw_render_callback*>(data));
        case RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT:
            g_host->video.requestSharedContext();
            return true;
        case RETRO_ENVIRONMENT_GET_PREFERRED_HW_RENDER: {
            auto api = g_host->overrides.find(kHardwareApiKey);
            bool vulkan = api != g_host->overrides.end() && api->second == "vulkan";
            *static_cast<unsigned*>(data) = vulkan ? RETRO_HW_CONTEXT_VULKAN : RETRO_HW_CONTEXT_OPENGLES3;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_SUPPORT: {
            auto* support = static_cast<retro_hw_render_context_negotiation_interface*>(data);
            if (support == nullptr) {
                return false;
            }
            support->interface_version = support->interface_type == RETRO_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_VULKAN ? RETRO_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_VULKAN_VERSION : 0;
            return true;
        }
        case RETRO_ENVIRONMENT_SET_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE: {
            const auto* negotiation = static_cast<const retro_hw_render_context_negotiation_interface*>(data);
            if (negotiation == nullptr || negotiation->interface_type != RETRO_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_VULKAN) {
                return false;
            }
            g_host->video.setVulkanNegotiation(reinterpret_cast<const retro_hw_render_context_negotiation_interface_vulkan*>(negotiation));
            return true;
        }
        case RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE: {
            const auto* vulkanInterface = g_host->video.vulkanInterface();
            if (vulkanInterface == nullptr || data == nullptr) {
                return false;
            }
            *static_cast<const retro_hw_render_interface**>(data) = reinterpret_cast<const retro_hw_render_interface*>(vulkanInterface);
            return true;
        }
        case RETRO_ENVIRONMENT_GET_DISK_CONTROL_INTERFACE_VERSION:
            *static_cast<unsigned*>(data) = 1;
            return true;
        case RETRO_ENVIRONMENT_SET_DISK_CONTROL_INTERFACE: {
            const auto* basic = static_cast<const retro_disk_control_callback*>(data);
            g_host->disk = retro_disk_control_ext_callback{};
            g_host->hasDisk = false;
            if (basic == nullptr) {
                return true;
            }
            g_host->disk.set_eject_state = basic->set_eject_state;
            g_host->disk.get_eject_state = basic->get_eject_state;
            g_host->disk.get_image_index = basic->get_image_index;
            g_host->disk.set_image_index = basic->set_image_index;
            g_host->disk.get_num_images = basic->get_num_images;
            g_host->disk.replace_image_index = basic->replace_image_index;
            g_host->disk.add_image_index = basic->add_image_index;
            g_host->hasDisk = true;
            return true;
        }
        case RETRO_ENVIRONMENT_SET_DISK_CONTROL_EXT_INTERFACE:
            if (data == nullptr) {
                g_host->disk = retro_disk_control_ext_callback{};
                g_host->hasDisk = false;
                return true;
            }
            g_host->disk = *static_cast<const retro_disk_control_ext_callback*>(data);
            g_host->hasDisk = true;
            return true;
        case RETRO_ENVIRONMENT_SET_KEYBOARD_CALLBACK:
            g_host->keyboardEvent = data != nullptr ? static_cast<const retro_keyboard_callback*>(data)->callback : nullptr;
            return true;
        case kEnvironmentSetTextInput:
            if (data == nullptr) {
                return false;
            }
            g_host->textInputRequested.store(*static_cast<const bool*>(data));
            return true;
        case RETRO_ENVIRONMENT_GET_MESSAGE_INTERFACE_VERSION:
            if (data == nullptr) {
                return false;
            }
            *static_cast<unsigned*>(data) = 1;
            return true;
        case RETRO_ENVIRONMENT_SET_MESSAGE: {
            const auto* message = static_cast<const retro_message*>(data);
            if (message != nullptr && message->msg != nullptr) {
                LOGI("Core message: %s", message->msg);
            }
            return true;
        }
        case RETRO_ENVIRONMENT_SET_MESSAGE_EXT: {
            const auto* message = static_cast<const retro_message_ext*>(data);
            if (message == nullptr || message->msg == nullptr) {
                return false;
            }
            // Only errors reach the screen: notices and progress, which many cores send often, are
            // logged
            if (message->level == RETRO_LOG_ERROR && message->target != RETRO_MESSAGE_TARGET_LOG) {
                LOGE("Core error message: %s", message->msg);
                std::lock_guard<std::mutex> lock(g_host->messageLock);
                if (!g_host->errorMessage.empty()) {
                    g_host->errorMessage += '\n';
                }
                g_host->errorMessage += message->msg;
            } else if (message->level >= RETRO_LOG_WARN) {
                LOGW("Core message: %s", message->msg);
            }
            return true;
        }
        case RETRO_ENVIRONMENT_SET_AUDIO_CALLBACK:
            g_host->audioCallback = data != nullptr ? *static_cast<const retro_audio_callback*>(data) : retro_audio_callback{};
            return true;
        case RETRO_ENVIRONMENT_GET_FASTFORWARDING:
            if (data == nullptr) {
                return false;
            }
            *static_cast<bool*>(data) = g_host->fastForward > 1;
            return true;
        case RETRO_ENVIRONMENT_GET_THROTTLE_STATE: {
            if (data == nullptr) {
                return false;
            }
            auto* throttle = static_cast<retro_throttle_state*>(data);
            const double fps = g_host->avInfo.timing.fps > 1.0 ? g_host->avInfo.timing.fps : 60.0;
            throttle->mode = g_host->fastForward > 1 ? RETRO_THROTTLE_FAST_FORWARD : RETRO_THROTTLE_VSYNC;
            throttle->rate = static_cast<float>(fps * g_host->fastForward);
            return true;
        }
        case RETRO_ENVIRONMENT_SET_FRAME_TIME_CALLBACK:
            g_host->frameTime = data != nullptr ? *static_cast<const retro_frame_time_callback*>(data) : retro_frame_time_callback{};
            return true;
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO: {
            const auto* info = static_cast<const retro_system_av_info*>(data);
            const retro_system_timing previous = g_host->avInfo.timing;
            g_host->avInfo = *info;
            if (info->timing.fps != previous.fps || info->timing.sample_rate != previous.sample_rate) {
                LOGI("AV info: %.3f fps %.1f Hz -> %.3f fps %.1f Hz", previous.fps, previous.sample_rate, info->timing.fps, info->timing.sample_rate);
            }
            g_host->stretch.configure(info->timing.sample_rate);
            // Played at the new rate: resampled at the old one, the sound was off pitch. Before the
            // game has loaded, the stream is not open yet and starts at the rate read after the load
            if (g_host->gameLoaded) {
                g_host->audio.setSourceRate(info->timing.sample_rate);
            }
            return true;
        }
        default:
            return false;
    }
}

void videoRefresh(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (data != nullptr) {
        g_host->shownFrames.fetch_add(1, std::memory_order_relaxed);
    }
    static int logged = 0;
    if (data == RETRO_HW_FRAME_BUFFER_VALID && logged++ < 3) {
        LOGI("Hardware frame %ux%u on %s thread", width, height, std::this_thread::get_id() == g_host->runThread ? "run" : "other");
    }
    if (data == RETRO_HW_FRAME_BUFFER_VALID && g_host->runThread != std::thread::id() &&
        std::this_thread::get_id() != g_host->runThread) {
        std::lock_guard<std::mutex> lock(g_host->pendingMutex);
        g_host->pendingHardwareFrame = true;
        g_host->pendingWidth = width;
        g_host->pendingHeight = height;
        return;
    }
    g_host->video.present(data, width, height, pitch);
}

void bindCoreContext() {
    if (g_host->video.usesSharedContext()) {
        g_host->video.makeCoreCurrent();
    }
}

void presentPendingFrame() {
    unsigned width = 0;
    unsigned height = 0;
    {
        std::lock_guard<std::mutex> lock(g_host->pendingMutex);
        if (!g_host->pendingHardwareFrame) {
            return;
        }
        g_host->pendingHardwareFrame = false;
        width = g_host->pendingWidth;
        height = g_host->pendingHeight;
    }
    g_host->video.present(RETRO_HW_FRAME_BUFFER_VALID, width, height, 0);
}

void writeAudio(const int16_t* data, size_t frames) {
    g_host->audioFramesWritten += frames;
    if (g_host->muteAudio) {
        return;
    }
    const bool stretching = g_host->stretchAudio;
    if (stretching != g_host->stretchActive) {
        g_host->stretchActive = stretching;
        if (stretching) {
            // Nothing left from an earlier stretch may be played again now
            g_host->stretch.reset();
        } else {
            // What the stretcher still holds comes first, faded in from where its output stopped
            g_host->stretch.flush(g_host->stretched);
            if (!g_host->stretched.empty()) {
                g_host->audio.write(g_host->stretched.data(), g_host->stretched.size() / 2);
            }
        }
    }
    if (stretching) {
        g_host->stretch.process(data, frames, g_host->stretched);
        if (!g_host->stretched.empty()) {
            g_host->audio.write(g_host->stretched.data(), g_host->stretched.size() / 2);
        }
        return;
    }
    g_host->audio.write(data, frames);
}

void audioSample(int16_t left, int16_t right) {
    int16_t frame[2] = {left, right};
    writeAudio(frame, 1);
}

size_t audioSampleBatch(const int16_t* data, size_t frames) {
    writeAudio(data, frames);
    return frames;
}

double hostFrameRate() {
    double fps = g_host->avInfo.timing.fps;
    return fps > 1.0 ? fps : 60.0;
}

void pullCallbackAudio() {
    double sampleRate = g_host->avInfo.timing.sample_rate;
    if (sampleRate <= 0.0) {
        return;
    }
    g_host->audioFramesOwed += sampleRate / hostFrameRate();
    for (int calls = 0; calls < 64 && g_host->audioFramesOwed > 0.0; ++calls) {
        uint64_t before = g_host->audioFramesWritten;
        g_host->audioCallback.callback();
        uint64_t produced = g_host->audioFramesWritten - before;
        if (produced == 0) {
            break;
        }
        g_host->audioFramesOwed -= static_cast<double>(produced);
    }
    if (g_host->audioFramesOwed > sampleRate) {
        g_host->audioFramesOwed = 0.0;
    }
}

void inputPoll() {}

int16_t inputState(unsigned port, unsigned device, unsigned index, unsigned id) {
    if (port >= kMaxPorts) {
        return 0;
    }
    switch (device & RETRO_DEVICE_MASK) {
        case RETRO_DEVICE_JOYPAD: {
            if (id == RETRO_DEVICE_ID_JOYPAD_MASK) {
                int16_t mask = 0;
                for (int i = 0; i < kButtonCount; ++i) {
                    if (g_host->buttons[port][i].load(std::memory_order_relaxed) != 0) {
                        mask = static_cast<int16_t>(mask | (1 << i));
                    }
                }
                return mask;
            }
            return id < kButtonCount ? g_host->buttons[port][id].load(std::memory_order_relaxed) : int16_t{0};
        }
        case RETRO_DEVICE_ANALOG:
            if (index < 2 && id < 2) {
                return g_host->analog[port][index][id].load(std::memory_order_relaxed);
            }
            return 0;
        case RETRO_DEVICE_POINTER:
            if (port != 0) {
                return 0;
            }
            switch (id) {
                case RETRO_DEVICE_ID_POINTER_X: return g_host->pointerX.load(std::memory_order_relaxed);
                case RETRO_DEVICE_ID_POINTER_Y: return g_host->pointerY.load(std::memory_order_relaxed);
                case RETRO_DEVICE_ID_POINTER_PRESSED: return g_host->pointerPressed.load(std::memory_order_relaxed);
                default: return 0;
            }
        default:
            return 0;
    }
}

template <typename T>
bool bind(void* handle, T& target, const char* name) {
    target = reinterpret_cast<T>(dlsym(handle, name));
    if (target == nullptr) {
        LOGE("Missing symbol %s", name);
        return false;
    }
    return true;
}

bool bindApi(CoreApi& api) {
    void* h = api.handle;
    return bind(h, api.init, "retro_init")
        && bind(h, api.deinit, "retro_deinit")
        && bind(h, api.apiVersion, "retro_api_version")
        && bind(h, api.getSystemInfo, "retro_get_system_info")
        && bind(h, api.getSystemAvInfo, "retro_get_system_av_info")
        && bind(h, api.setEnvironment, "retro_set_environment")
        && bind(h, api.setVideoRefresh, "retro_set_video_refresh")
        && bind(h, api.setAudioSample, "retro_set_audio_sample")
        && bind(h, api.setAudioSampleBatch, "retro_set_audio_sample_batch")
        && bind(h, api.setInputPoll, "retro_set_input_poll")
        && bind(h, api.setInputState, "retro_set_input_state")
        && bind(h, api.setControllerPortDevice, "retro_set_controller_port_device")
        && bind(h, api.reset, "retro_reset")
        && bind(h, api.run, "retro_run")
        && bind(h, api.serializeSize, "retro_serialize_size")
        && bind(h, api.serialize, "retro_serialize")
        && bind(h, api.unserialize, "retro_unserialize")
        && bind(h, api.loadGame, "retro_load_game")
        && bind(h, api.unloadGame, "retro_unload_game")
        && bind(h, api.getMemoryData, "retro_get_memory_data")
        && bind(h, api.getMemorySize, "retro_get_memory_size");
}

// From libomega_netfs.so: an fd reading a /omega-net/ path (this library is loaded before it, so
// its own file calls do not go through the shim).
static int (*g_netOpen)(const char*) = nullptr;

static bool readNetFile(const std::string& path, std::vector<uint8_t>& out) {
    int fd = g_netOpen(path.c_str());
    if (fd < 0) {
        LOGE("network open %s: %s", path.c_str(), strerror(errno));
        return false;
    }
    struct stat info{};
    if (fstat(fd, &info) != 0) {
        close(fd);
        return false;
    }
    out.resize(static_cast<size_t>(info.st_size));
    size_t done = 0;
    while (done < out.size()) {
        ssize_t count = read(fd, out.data() + done, out.size() - done);
        if (count < 0 && errno == EINTR) {
            continue;
        }
        if (count <= 0) {
            break;
        }
        done += static_cast<size_t>(count);
    }
    close(fd);
    return done == out.size();
}

bool readFile(const std::string& path, std::vector<uint8_t>& out) {
    if (g_netOpen != nullptr && path.rfind("/omega-net/", 0) == 0) {
        return readNetFile(path, out);
    }
    std::ifstream file(path, std::ios::binary | std::ios::ate);
    if (!file) {
        return false;
    }
    std::streamsize size = file.tellg();
    file.seekg(0, std::ios::beg);
    out.resize(static_cast<size_t>(size));
    return size == 0 || static_cast<bool>(file.read(reinterpret_cast<char*>(out.data()), size));
}

void loadSram() {
    size_t size = g_host->api.getMemorySize(RETRO_MEMORY_SAVE_RAM);
    void* memory = g_host->api.getMemoryData(RETRO_MEMORY_SAVE_RAM);
    if (size == 0 || memory == nullptr) {
        return;
    }
    std::vector<uint8_t> data;
    if (readFile(g_host->sramPath, data)) {
        std::memcpy(memory, data.data(), data.size() < size ? data.size() : size);
    }
}

void saveSram() {
    size_t size = g_host->api.getMemorySize(RETRO_MEMORY_SAVE_RAM);
    void* memory = g_host->api.getMemoryData(RETRO_MEMORY_SAVE_RAM);
    if (size == 0 || memory == nullptr || g_host->sramPath.empty()) {
        return;
    }
    // Written beside it and renamed over it: a save cut short (the app killed, the storage full)
    // leaves the last good save in place instead of an empty or half-written one
    const std::string temporary = g_host->sramPath + ".tmp";
    {
        std::ofstream file(temporary, std::ios::binary | std::ios::trunc);
        file.write(static_cast<const char*>(memory), static_cast<std::streamsize>(size));
        file.flush();
        if (!file) {
            LOGE("Writing save RAM to %s failed", temporary.c_str());
            file.close();
            unlink(temporary.c_str());
            return;
        }
    }
    if (rename(temporary.c_str(), g_host->sramPath.c_str()) != 0) {
        LOGE("Replacing %s failed: %s", g_host->sramPath.c_str(), strerror(errno));
        unlink(temporary.c_str());
    }
}

std::string toString(JNIEnv* env, jstring value) {
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void releaseCore() {
    if (g_host == nullptr) {
        return;
    }
    if (g_host->gameLoaded) {
        saveSram();
        g_host->video.destroyHardwareContext();
        g_host->api.unloadGame();
        g_host->gameLoaded = false;
    }
    if (g_host->coreInitialized) {
        g_host->api.deinit();
        g_host->coreInitialized = false;
    }
    g_host->video.releaseRenderer();
    g_host->video.releaseVulkan();
    g_host->audio.stop();
    if (g_host->api.handle != nullptr) {
        dlclose(g_host->api.handle);
    }
    delete g_host;
    g_host = nullptr;
}

}

namespace {

std::string javaString(JNIEnv* env, jstring value) {
    if (value == nullptr) {
        return {};
    }
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result = chars != nullptr ? chars : "";
    if (chars != nullptr) {
        env->ReleaseStringUTFChars(value, chars);
    }
    return result;
}

std::string javaStringAt(JNIEnv* env, jobjectArray array, jsize index) {
    auto value = static_cast<jstring>(env->GetObjectArrayElement(array, index));
    std::string result = javaString(env, value);
    if (value != nullptr) {
        env->DeleteLocalRef(value);
    }
    return result;
}

}

extern "C" {

// Hands NetFds' methods to the shim, which calls them from the cores' threads.
static void initNetfs(JNIEnv* env, void* shim) {
    using Init = void (*)(JavaVM*, jclass, jmethodID, jmethodID);
    auto init = reinterpret_cast<Init>(dlsym(shim, "omega_netfs_init"));
    g_netOpen = reinterpret_cast<int (*)(const char*)>(dlsym(shim, "omega_netfs_open"));
    jclass local = env->FindClass("com/sinjunyoung/omega/net/NetFds");
    if (init == nullptr || local == nullptr) {
        env->ExceptionClear();
        LOGE("netfs shim: init or NetFds missing");
        g_netOpen = nullptr;
        return;
    }
    JavaVM* vm = nullptr;
    env->GetJavaVM(&vm);
    auto type = static_cast<jclass>(env->NewGlobalRef(local));
    env->DeleteLocalRef(local);
    jmethodID open = env->GetStaticMethodID(type, "open", "(Ljava/lang/String;)I");
    jmethodID stat = env->GetStaticMethodID(type, "stat", "(Ljava/lang/String;)[J");
    if (open == nullptr || stat == nullptr) {
        env->ExceptionClear();
        LOGE("netfs shim: NetFds methods missing");
        g_netOpen = nullptr;
        return;
    }
    init(vm, type, open, stat);
}

JNIEXPORT jboolean JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadCore(JNIEnv* env, jobject, jstring corePath, jstring systemDir, jstring saveDir) {
    releaseCore();
    g_host = new HostState();
    g_host->overrides.swap(g_pendingOverrides);
    g_pendingOverrides.clear();
    g_host->systemDirectory = toString(env, systemDir);
    g_host->saveDirectory = toString(env, saveDir);

    static void* tmpfileShim = dlopen("libomega_tmpfile.so", RTLD_NOW | RTLD_GLOBAL);
    if (tmpfileShim == nullptr) {
        LOGE("tmpfile shim dlopen failed: %s", dlerror());
    }
    static void* netfsShim = nullptr;
    if (netfsShim == nullptr) {
        netfsShim = dlopen("libomega_netfs.so", RTLD_NOW | RTLD_GLOBAL);
        if (netfsShim == nullptr) {
            LOGE("netfs shim dlopen failed: %s", dlerror());
        } else {
            initNetfs(env, netfsShim);
        }
    }

    std::string path = toString(env, corePath);
    // RTLD_NODELETE: a core is never really unloaded, so its static destructors never run.
    // EasyRPG aborted on exit when FluidSynth's static atomic_lock was destroyed before
    // EasyRPG's global fluid settings, whose destructor still locks it.
    g_host->api.handle = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL | RTLD_NODELETE);
    if (g_host->api.handle == nullptr) {
        LOGE("dlopen failed: %s", dlerror());
        releaseCore();
        return JNI_FALSE;
    }
    if (!bindApi(g_host->api)) {
        releaseCore();
        return JNI_FALSE;
    }
    g_host->api.gameFrames = reinterpret_cast<uint64_t (*)()>(dlsym(g_host->api.handle, "omega_game_frames"));
    LOGI("Game frame counter: %s", g_host->api.gameFrames != nullptr ? "core" : "presented frames");

    g_host->api.setEnvironment(environment);
    g_host->api.init();
    g_host->coreInitialized = true;
    g_host->api.setVideoRefresh(videoRefresh);
    g_host->api.setAudioSample(audioSample);
    g_host->api.setAudioSampleBatch(audioSampleBatch);
    g_host->api.setInputPoll(inputPoll);
    g_host->api.setInputState(inputState);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadGame(JNIEnv* env, jobject, jstring romPath, jstring sramPath) {
    if (g_host == nullptr || !g_host->coreInitialized) {
        return JNI_FALSE;
    }
    std::string path = toString(env, romPath);
    g_host->sramPath = toString(env, sramPath);

    retro_system_info systemInfo{};
    g_host->api.getSystemInfo(&systemInfo);

    retro_game_info game{};
    game.path = path.c_str();
    if (!systemInfo.need_fullpath) {
        if (!readFile(path, g_host->romData)) {
            LOGE("Failed to read ROM %s", path.c_str());
            return JNI_FALSE;
        }
        game.data = g_host->romData.data();
        game.size = g_host->romData.size();
    }

    if (!g_host->api.loadGame(&game)) {
        LOGE("retro_load_game failed");
        return JNI_FALSE;
    }
    g_host->gameLoaded = true;
    unsigned portDevice = RETRO_DEVICE_JOYPAD;
    auto requestedDevice = g_host->overrides.find(kPortDeviceKey);
    if (requestedDevice != g_host->overrides.end()) {
        portDevice = static_cast<unsigned>(std::strtoul(requestedDevice->second.c_str(), nullptr, 10));
    }
    g_host->api.setControllerPortDevice(0, portDevice);
    g_host->api.getSystemAvInfo(&g_host->avInfo);
    loadSram();
    g_host->audio.start(g_host->avInfo.timing.sample_rate);
    g_host->stretch.configure(g_host->avInfo.timing.sample_rate);
    if (g_host->audioCallback.set_state != nullptr) {
        g_host->audioCallback.set_state(true);
    }
    LOGI("Loaded %s with %s %s", path.c_str(), systemInfo.library_name, systemInfo.library_version);
    return JNI_TRUE;
}

static double currentAspect() {
    const auto& g = g_host->avInfo.geometry;
    return g.aspect_ratio > 0.0f ? g.aspect_ratio : (g.base_height > 0 ? static_cast<double>(g.base_width) / g.base_height : 4.0 / 3.0);
}

JNIEXPORT jdouble JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_aspectRatio(JNIEnv*, jobject) {
    return g_host != nullptr ? currentAspect() : 4.0 / 3.0;
}

JNIEXPORT jdoubleArray JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_getAvInfo(JNIEnv* env, jobject) {
    jdoubleArray result = env->NewDoubleArray(5);
    if (g_host == nullptr) {
        return result;
    }
    const auto& g = g_host->avInfo.geometry;
    double aspect = currentAspect();
    jdouble values[5] = {
        static_cast<jdouble>(g.base_width),
        static_cast<jdouble>(g.base_height),
        aspect,
        g_host->avInfo.timing.fps,
        g_host->avInfo.timing.sample_rate,
    };
    env->SetDoubleArrayRegion(result, 0, 5, values);
    return result;
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setSurface(JNIEnv* env, jobject, jobject surface) {
    if (g_host == nullptr) {
        return;
    }
    g_host->video.setWindow(surface != nullptr ? ANativeWindow_fromSurface(env, surface) : nullptr);
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setSecondarySurface(JNIEnv* env, jobject, jobject surface) {
    if (g_host == nullptr) {
        return;
    }
    g_host->video.setSecondaryWindow(surface != nullptr ? ANativeWindow_fromSurface(env, surface) : nullptr);
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setCrop(JNIEnv*, jobject, jint output, jfloat x0, jfloat y0, jfloat x1, jfloat y1) {
    if (g_host != nullptr) {
        g_host->video.setCrop(output, x0, y0, x1, y1);
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setPlacement(JNIEnv*, jobject, jint piece, jfloat x0, jfloat y0, jfloat x1, jfloat y1) {
    if (g_host != nullptr) {
        g_host->video.setPlacement(piece, x0, y0, x1, y1);
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setSplit(JNIEnv*, jobject, jboolean enabled) {
    if (g_host != nullptr) {
        g_host->video.setSplit(enabled == JNI_TRUE);
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_presetOption(JNIEnv* env, jobject, jstring key, jstring value) {
    if (key == nullptr || value == nullptr) {
        return;
    }
    const char* k = env->GetStringUTFChars(key, nullptr);
    const char* v = env->GetStringUTFChars(value, nullptr);
    g_pendingOverrides[k] = v;
    env->ReleaseStringUTFChars(value, v);
    env->ReleaseStringUTFChars(key, k);
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setOption(JNIEnv* env, jobject, jstring key, jstring value) {
    if (g_host == nullptr || key == nullptr || value == nullptr) {
        return;
    }
    const char* k = env->GetStringUTFChars(key, nullptr);
    const char* v = env->GetStringUTFChars(value, nullptr);
    bool portDeviceChanged = std::strcmp(k, kPortDeviceKey) == 0 && g_host->overrides[k] != v;
    g_host->overrides[k] = v;
    if (portDeviceChanged && g_host->gameLoaded) {
        g_host->api.setControllerPortDevice(0, static_cast<unsigned>(std::strtoul(v, nullptr, 10)));
    }
    auto found = g_host->options.find(k);
    if (found != g_host->options.end() && found->second != v) {
        found->second = v;
        if (g_host->gameLoaded) {
            g_host->optionsChanged = true;
        }
    }
    env->ReleaseStringUTFChars(value, v);
    env->ReleaseStringUTFChars(key, k);
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(JNIEnv*, jobject) {
    if (g_host != nullptr && g_host->gameLoaded) {
        const auto& geometry = g_host->avInfo.geometry;
        if (g_host->video.beginFrame(geometry.max_width, geometry.max_height)) {
            g_host->runThread = std::this_thread::get_id();
            if (g_host->frameTime.callback != nullptr) {
                g_host->frameTime.callback(static_cast<retro_usec_t>(1000000.0 / hostFrameRate() + 0.5));
            }
            g_host->api.run();
            if (g_host->audioCallback.callback != nullptr) {
                pullCallbackAudio();
            }
            presentPendingFrame();
            g_host->audio.report(g_host->stretchActive, g_host->audioTempo, g_host->muteAudio);
            g_host->gameFrames.store(g_host->api.gameFrames != nullptr ? g_host->api.gameFrames() : g_host->shownFrames.load(std::memory_order_relaxed),
                std::memory_order_relaxed);
        }
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_reset(JNIEnv*, jobject) {
    if (g_host != nullptr && g_host->gameLoaded) {
        bindCoreContext();
        g_host->api.reset();
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setPaused(JNIEnv*, jobject, jboolean paused) {
    if (g_host == nullptr) {
        return;
    }
    g_host->audio.setPaused(paused == JNI_TRUE);
    if (paused == JNI_TRUE && g_host->gameLoaded) {
        saveSram();
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setButton(JNIEnv*, jobject, jint port, jint id, jboolean pressed) {
    if (g_host != nullptr && port >= 0 && port < kMaxPorts && id >= 0 && id < kButtonCount) {
        g_host->buttons[port][id].store(pressed == JNI_TRUE ? 1 : 0, std::memory_order_relaxed);
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_keyboardEvent(JNIEnv*, jobject, jboolean down, jint keycode, jint character, jint modifiers) {
    if (g_host != nullptr && g_host->gameLoaded && g_host->keyboardEvent != nullptr) {
        g_host->keyboardEvent(down == JNI_TRUE, static_cast<unsigned>(keycode), static_cast<uint32_t>(character), static_cast<uint16_t>(modifiers));
    }
}

JNIEXPORT jboolean JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_acceptsKeyboard(JNIEnv*, jobject) {
    return g_host != nullptr && g_host->keyboardEvent != nullptr ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_textInputRequested(JNIEnv*, jobject) {
    return g_host != nullptr && g_host->textInputRequested.load() ? JNI_TRUE : JNI_FALSE;
}

// Bytes, not a string: a core's message need not be valid UTF-8 (a game's own text in another
// encoding), and NewStringUTF aborts on that
JNIEXPORT jbyteArray JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_takeErrorMessage(JNIEnv* env, jobject) {
    if (g_host == nullptr) {
        return nullptr;
    }
    std::string message;
    {
        std::lock_guard<std::mutex> lock(g_host->messageLock);
        message.swap(g_host->errorMessage);
    }
    if (message.empty()) {
        return nullptr;
    }
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(message.size()));
    if (bytes != nullptr) {
        env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(message.size()), reinterpret_cast<const jbyte*>(message.data()));
    }
    return bytes;
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setAnalog(JNIEnv*, jobject, jint port, jint stick, jfloat x, jfloat y) {
    if (g_host != nullptr && port >= 0 && port < kMaxPorts && stick >= 0 && stick < 2) {
        g_host->analog[port][stick][0].store(static_cast<int16_t>(x * 32767.0f), std::memory_order_relaxed);
        g_host->analog[port][stick][1].store(static_cast<int16_t>(y * 32767.0f), std::memory_order_relaxed);
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setPointer(JNIEnv*, jobject, jfloat x, jfloat y, jboolean pressed) {
    if (g_host == nullptr) {
        return;
    }
    g_host->pointerX.store(static_cast<int16_t>(x * 65534.0f - 32767.0f), std::memory_order_relaxed);
    g_host->pointerY.store(static_cast<int16_t>(y * 65534.0f - 32767.0f), std::memory_order_relaxed);
    g_host->pointerPressed.store(pressed == JNI_TRUE ? 1 : 0, std::memory_order_relaxed);
}

JNIEXPORT jlong JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_serializeState(JNIEnv*, jobject) {
    if (g_host == nullptr || !g_host->gameLoaded) {
        return 0;
    }
    bindCoreContext();
    StateBuffer* state = allocateStateBuffer(g_host->api.serializeSize());
    if (state == nullptr) {
        return 0;
    }
    if (!g_host->api.serialize(state->data, state->size)) {
        freeStateBuffer(state);
        return 0;
    }
    trimStateBuffer(state);
    return reinterpret_cast<jlong>(state);
}

JNIEXPORT jboolean JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unserializeState(JNIEnv*, jobject, jlong handle) {
    auto* state = reinterpret_cast<StateBuffer*>(handle);
    if (g_host == nullptr || !g_host->gameLoaded || state == nullptr) {
        return JNI_FALSE;
    }
    bindCoreContext();
    return g_host->api.unserialize(state->data, state->size) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setFilter(JNIEnv*, jobject, jint filter) {
    if (g_host != nullptr) {
        g_host->video.setFilter(filter);
    }
}


JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setSourceScale(JNIEnv*, jobject, jint scale) {
    if (g_host != nullptr) {
        g_host->video.setSourceScale(scale);
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setShader(
    JNIEnv* env, jobject, jobjectArray sources, jintArray passInts, jfloatArray passFloats, jobjectArray aliases,
    jobjectArray lutNames, jobjectArray lutPixels, jintArray lutInts, jobjectArray parameterNames, jfloatArray parameterValues,
    jint finalFilter, jint feedbackPass) {
    if (g_host == nullptr) {
        return;
    }
    if (sources == nullptr) {
        g_host->video.setShader(nullptr);
        return;
    }
    auto config = std::make_shared<ShaderConfig>();
    jsize passes = env->GetArrayLength(sources);
    std::vector<jint> ints(static_cast<size_t>(passes) * 9);
    std::vector<jfloat> floats(static_cast<size_t>(passes) * 2);
    if (passes > 0) {
        env->GetIntArrayRegion(passInts, 0, static_cast<jsize>(ints.size()), ints.data());
        env->GetFloatArrayRegion(passFloats, 0, static_cast<jsize>(floats.size()), floats.data());
    }
    for (jsize i = 0; i < passes; ++i) {
        ShaderPassConfig pass;
        pass.source = javaStringAt(env, sources, i);
        const jint* values = ints.data() + static_cast<size_t>(i) * 9;
        pass.filter = values[0];
        pass.scaleTypeX = values[1];
        pass.scaleTypeY = values[2];
        pass.wrap = values[3];
        pass.floatFramebuffer = values[4] != 0;
        pass.srgbFramebuffer = values[5] != 0;
        pass.mipmapInput = values[6] != 0;
        pass.frameCountMod = static_cast<unsigned>(std::max<jint>(values[7], 0));
        pass.group = static_cast<size_t>(std::clamp<jint>(values[8], 0, i));
        pass.scaleX = floats[static_cast<size_t>(i) * 2];
        pass.scaleY = floats[static_cast<size_t>(i) * 2 + 1];
        pass.alias = javaStringAt(env, aliases, i);
        config->passes.push_back(std::move(pass));
    }
    jsize luts = env->GetArrayLength(lutNames);
    std::vector<jint> lutValues(static_cast<size_t>(luts) * 5);
    if (luts > 0) {
        env->GetIntArrayRegion(lutInts, 0, static_cast<jsize>(lutValues.size()), lutValues.data());
    }
    for (jsize i = 0; i < luts; ++i) {
        ShaderLutConfig lut;
        lut.name = javaStringAt(env, lutNames, i);
        const jint* values = lutValues.data() + static_cast<size_t>(i) * 5;
        lut.width = static_cast<unsigned>(std::max<jint>(values[0], 0));
        lut.height = static_cast<unsigned>(std::max<jint>(values[1], 0));
        lut.linear = values[2] != 0;
        lut.mipmap = values[3] != 0;
        lut.wrap = values[4];
        auto pixels = static_cast<jintArray>(env->GetObjectArrayElement(lutPixels, i));
        size_t count = static_cast<size_t>(lut.width) * lut.height;
        if (pixels == nullptr || count == 0 || static_cast<size_t>(env->GetArrayLength(pixels)) < count) {
            if (pixels != nullptr) {
                env->DeleteLocalRef(pixels);
            }
            continue;
        }
        std::vector<jint> argb(count);
        env->GetIntArrayRegion(pixels, 0, static_cast<jsize>(count), argb.data());
        env->DeleteLocalRef(pixels);
        lut.rgba.resize(count * 4);
        for (size_t p = 0; p < count; ++p) {
            uint32_t value = static_cast<uint32_t>(argb[p]);
            lut.rgba[p * 4] = static_cast<uint8_t>((value >> 16) & 0xFFu);
            lut.rgba[p * 4 + 1] = static_cast<uint8_t>((value >> 8) & 0xFFu);
            lut.rgba[p * 4 + 2] = static_cast<uint8_t>(value & 0xFFu);
            lut.rgba[p * 4 + 3] = static_cast<uint8_t>((value >> 24) & 0xFFu);
        }
        config->luts.push_back(std::move(lut));
    }
    jsize parameters = env->GetArrayLength(parameterNames);
    std::vector<jfloat> values(static_cast<size_t>(parameters));
    if (parameters > 0) {
        env->GetFloatArrayRegion(parameterValues, 0, parameters, values.data());
    }
    for (jsize i = 0; i < parameters; ++i) {
        config->parameters.emplace_back(javaStringAt(env, parameterNames, i), values[static_cast<size_t>(i)]);
    }
    config->finalFilter = finalFilter;
    config->feedbackPass = feedbackPass;
    g_host->video.setShader(std::move(config));
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setGpuDriver(JNIEnv* env, jobject, jstring directory, jstring library, jstring hookDirectory, jstring tempDirectory) {
    VulkanBridge::selectDriver(javaString(env, directory), javaString(env, library), javaString(env, hookDirectory), javaString(env, tempDirectory));
}

JNIEXPORT jstring JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_gpuDriverInfo(JNIEnv* env, jobject) {
    std::string info = VulkanBridge::driverInfo();
    return info.empty() ? nullptr : env->NewStringUTF(info.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_systemGpu(JNIEnv* env, jobject) {
    std::string gpu = VulkanBridge::systemGpu();
    return gpu.empty() ? nullptr : env->NewStringUTF(gpu.c_str());
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setShaderParameter(JNIEnv* env, jobject, jstring name, jfloat value) {
    if (g_host != nullptr) {
        g_host->video.setShaderParameter(javaString(env, name), value);
    }
}

JNIEXPORT jint JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_shaderState(JNIEnv*, jobject) {
    return g_host != nullptr ? g_host->video.shaderState() : 0;
}

JNIEXPORT jstring JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_shaderError(JNIEnv* env, jobject) {
    if (g_host == nullptr) {
        return nullptr;
    }
    std::string error = g_host->video.shaderError();
    return error.empty() ? nullptr : env->NewStringUTF(error.c_str());
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_redraw(JNIEnv*, jobject) {
    if (g_host != nullptr) {
        g_host->video.redraw();
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_releaseRenderer(JNIEnv*, jobject) {
    if (g_host != nullptr) {
        g_host->video.releaseRenderer();
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setAudioLatency(JNIEnv*, jobject, jint milliseconds) {
    if (g_host != nullptr) {
        g_host->audio.setLatency(static_cast<double>(milliseconds) / 1000.0);
    }
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setFastForward(JNIEnv*, jobject, jint multiplier) {
    if (g_host == nullptr) {
        return;
    }
    g_host->fastForward = multiplier;
    g_host->muteAudio = multiplier > kMaxStretchTempo;
    g_host->stretchAudio = multiplier > 1 && multiplier <= kMaxStretchTempo;
    g_host->stretch.setTempo(multiplier);
    g_host->audioTempo = multiplier;
    g_host->stretch.reset();
}

JNIEXPORT jdouble JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_frameRate(JNIEnv*, jobject) {
    if (g_host == nullptr) {
        return 60.0;
    }
    return hostFrameRate();
}

JNIEXPORT jdouble JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_audioSeconds(JNIEnv*, jobject) {
    if (g_host == nullptr || g_host->avInfo.timing.sample_rate <= 0.0) {
        return -1.0;
    }
    return static_cast<double>(g_host->audioFramesWritten) / g_host->avInfo.timing.sample_rate;
}

JNIEXPORT jlong JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_gameFrames(JNIEnv*, jobject) {
    if (g_host == nullptr) {
        return 0;
    }
    return static_cast<jlong>(g_host->gameFrames.load(std::memory_order_relaxed));
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setAudioTempo(JNIEnv*, jobject, jdouble tempo) {
    if (g_host == nullptr || g_host->muteAudio) {
        return;
    }
    double clamped = std::max(kMinStretchTempo, std::min(static_cast<double>(kMaxStretchTempo), static_cast<double>(tempo)));
    g_host->stretch.setTempo(clamped);
    g_host->audioTempo = clamped;
    bool stretching = g_host->fastForward > 1 || clamped < kSlowStretchStart;
    if (stretching != g_host->stretchAudio || g_host->fastForward <= 1) {
        // Slower than full speed: the sound is stretched (or no longer). Logged to tell its changes
        // apart from the output running dry.
        LOGI("Audio tempo %.3f (stretching %s)", clamped, stretching ? "on" : "off");
    }
    g_host->stretchAudio = stretching;
}

JNIEXPORT jintArray JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_diskInfo(JNIEnv* env, jobject) {
    jint values[2] = {0, 0};
    if (g_host != nullptr && g_host->gameLoaded && g_host->hasDisk && g_host->disk.get_num_images != nullptr) {
        values[0] = static_cast<jint>(g_host->disk.get_num_images());
        values[1] = g_host->disk.get_image_index != nullptr ? static_cast<jint>(g_host->disk.get_image_index()) : 0;
    }
    jintArray result = env->NewIntArray(2);
    env->SetIntArrayRegion(result, 0, 2, values);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_diskLabel(JNIEnv* env, jobject, jint index) {
    if (g_host == nullptr || !g_host->hasDisk || g_host->disk.get_image_label == nullptr || index < 0) {
        return nullptr;
    }
    char label[256] = {0};
    if (!g_host->disk.get_image_label(static_cast<unsigned>(index), label, sizeof(label) - 1) || label[0] == 0) {
        return nullptr;
    }
    return env->NewStringUTF(label);
}

JNIEXPORT jboolean JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setDisk(JNIEnv*, jobject, jint index) {
    if (g_host == nullptr || !g_host->gameLoaded || !g_host->hasDisk || g_host->disk.set_image_index == nullptr || index < 0) {
        return JNI_FALSE;
    }
    auto& disk = g_host->disk;
    if (disk.get_num_images != nullptr && static_cast<unsigned>(index) >= disk.get_num_images()) {
        return JNI_FALSE;
    }
    if (disk.set_eject_state != nullptr && !disk.set_eject_state(true)) {
        return JNI_FALSE;
    }
    bool changed = disk.set_image_index(static_cast<unsigned>(index));
    if (disk.set_eject_state != nullptr) {
        disk.set_eject_state(false);
    }
    LOGI("Disk changed to %d: %d", index, changed ? 1 : 0);
    return changed ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jintArray JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_captureFrame(JNIEnv* env, jobject) {
    if (g_host == nullptr) {
        return nullptr;
    }
    std::vector<uint32_t> pixels;
    unsigned width = 0;
    unsigned height = 0;
    if (!g_host->video.capture(pixels, width, height)) {
        return nullptr;
    }
    auto size = static_cast<jsize>(pixels.size() + 2);
    jintArray result = env->NewIntArray(size);
    jint header[2] = {static_cast<jint>(width), static_cast<jint>(height)};
    env->SetIntArrayRegion(result, 0, 2, header);
    env->SetIntArrayRegion(result, 2, static_cast<jsize>(pixels.size()), reinterpret_cast<const jint*>(pixels.data()));
    return result;
}

JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unload(JNIEnv*, jobject) {
    releaseCore();
}

}
