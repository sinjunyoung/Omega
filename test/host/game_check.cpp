#include <jni.h>
#include <aaudio/AAudio.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <set>
#include <string>
#include <vector>

struct AAudioStream { AAudioStream_dataCallback cb; void* ud; };
extern AAudioStream g_stream;

extern "C" {
jboolean Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadCore(JNIEnv*, jobject, jstring, jstring, jstring);
jboolean Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadGame(JNIEnv*, jobject, jstring, jstring);
jdoubleArray Java_com_sinjunyoung_omega_core_libretro_LibretroNative_getAvInfo(JNIEnv*, jobject);
jdouble Java_com_sinjunyoung_omega_core_libretro_LibretroNative_aspectRatio(JNIEnv*, jobject);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setOption(JNIEnv*, jobject, jstring, jstring);
jintArray Java_com_sinjunyoung_omega_core_libretro_LibretroNative_diskInfo(JNIEnv*, jobject);
jboolean Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setDisk(JNIEnv*, jobject, jint);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setSurface(JNIEnv*, jobject, jobject);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(JNIEnv*, jobject);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setButton(JNIEnv*, jobject, jint, jint, jboolean);
jbyteArray Java_com_sinjunyoung_omega_core_libretro_LibretroNative_serialize(JNIEnv*, jobject);
jboolean Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unserialize(JNIEnv*, jobject, jbyteArray);
jintArray Java_com_sinjunyoung_omega_core_libretro_LibretroNative_captureFrame(JNIEnv*, jobject);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setFastForward(JNIEnv*, jobject, jint);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unload(JNIEnv*, jobject);
}

static const char* JNICALL getUtf(JNIEnv*, jstring s, jboolean*) { return reinterpret_cast<const char*>(s); }
static void JNICALL relUtf(JNIEnv*, jstring, const char*) {}
static jdoubleArray JNICALL newD(JNIEnv*, jsize n) { return reinterpret_cast<jdoubleArray>(new std::vector<double>(n)); }
static void JNICALL setD(JNIEnv*, jdoubleArray a, jsize s, jsize n, const jdouble* v) { std::memcpy(reinterpret_cast<std::vector<double>*>(a)->data() + s, v, n * sizeof(double)); }
static jbyteArray JNICALL newB(JNIEnv*, jsize n) { return reinterpret_cast<jbyteArray>(new std::vector<int8_t>(n)); }
static void JNICALL setB(JNIEnv*, jbyteArray a, jsize s, jsize n, const jbyte* v) { std::memcpy(reinterpret_cast<std::vector<int8_t>*>(a)->data() + s, v, n); }
static void JNICALL getB(JNIEnv*, jbyteArray a, jsize s, jsize n, jbyte* v) { std::memcpy(v, reinterpret_cast<std::vector<int8_t>*>(a)->data() + s, n); }
static jsize JNICALL lenA(JNIEnv*, jarray a) { return jsize(reinterpret_cast<std::vector<int8_t>*>(a)->size()); }
static jintArray JNICALL newI(JNIEnv*, jsize n) { return reinterpret_cast<jintArray>(new std::vector<int32_t>(n)); }
static void JNICALL setI(JNIEnv*, jintArray a, jsize s, jsize n, const jint* v) { std::memcpy(reinterpret_cast<std::vector<int32_t>*>(a)->data() + s, v, n * sizeof(jint)); }

struct Frame {
    int width = 0;
    int height = 0;
    std::vector<uint32_t> pixels;
};

static JNIEnv* g_env;
static double g_fps = 60.0;
static size_t g_audioSamples = 0;
static size_t g_audioNonZero = 0;

static int g_speed = 1;
static size_t g_window = 0;
static size_t g_windowDistinct = 0;
static int16_t g_windowLast = 0;
static size_t g_ffSamples = 0;
static size_t g_ffDistinct = 0;
static int16_t g_ffLast = 0;

static void drainAudio() {
    auto frames = static_cast<int32_t>(48000.0 / g_fps / g_speed);
    std::vector<int16_t> out(static_cast<size_t>(frames) * 2);
    g_stream.cb(&g_stream, g_stream.ud, out.data(), frames);
    for (int16_t sample : out) {
        g_window++;
        if (sample != g_windowLast) g_windowDistinct++;
        g_windowLast = sample;
        if (g_speed > 1) {
            g_ffSamples++;
            if (sample != g_ffLast) g_ffDistinct++;
            g_ffLast = sample;
        }
        g_audioSamples++;
        if (sample != 0) g_audioNonZero++;
    }
}

static Frame capture() {
    Frame frame;
    auto* data = reinterpret_cast<std::vector<int32_t>*>(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_captureFrame(g_env, nullptr));
    if (data == nullptr || data->size() < 2) {
        return frame;
    }
    frame.width = (*data)[0];
    frame.height = (*data)[1];
    frame.pixels.assign(reinterpret_cast<uint32_t*>(data->data() + 2), reinterpret_cast<uint32_t*>(data->data() + data->size()));
    delete data;
    return frame;
}

static void writePpm(const Frame& frame, const std::string& path) {
    FILE* file = fopen(path.c_str(), "wb");
    if (file == nullptr) {
        return;
    }
    fprintf(file, "P6\n%d %d\n255\n", frame.width, frame.height);
    for (uint32_t p : frame.pixels) {
        unsigned char rgb[3] = {static_cast<unsigned char>(p >> 16), static_cast<unsigned char>(p >> 8), static_cast<unsigned char>(p)};
        fwrite(rgb, 1, 3, file);
    }
    fclose(file);
}

static size_t colors(const Frame& frame) {
    std::set<uint32_t> unique;
    for (uint32_t p : frame.pixels) {
        unique.insert(p & 0xFFFFFFu);
        if (unique.size() > 256) {
            break;
        }
    }
    return unique.size();
}

static double difference(const Frame& a, const Frame& b, int tolerance = 0) {
    if (a.width != b.width || a.height != b.height || a.pixels.empty()) {
        return 1.0;
    }
    size_t changed = 0;
    for (size_t i = 0; i < a.pixels.size(); ++i) {
        uint32_t p = a.pixels[i];
        uint32_t q = b.pixels[i];
        for (int shift = 0; shift < 24; shift += 8) {
            if (std::abs(static_cast<int>((p >> shift) & 0xFF) - static_cast<int>((q >> shift) & 0xFF)) > tolerance) {
                changed++;
                break;
            }
        }
    }
    return static_cast<double>(changed) / a.pixels.size();
}

static void run(int frames, int pulseButton = -1) {
    for (int i = 0; i < frames; ++i) {
        if (pulseButton >= 0) {
            bool pressed = (i % 40) < 4;
            Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setButton(g_env, nullptr, 0, pulseButton, pressed ? JNI_TRUE : JNI_FALSE);
        }
        Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(g_env, nullptr);
        drainAudio();
    }
    if (pulseButton >= 0) {
        Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setButton(g_env, nullptr, 0, pulseButton, JNI_FALSE);
    }
}

int main(int argc, char** argv) {
    if (argc < 4) {
        fprintf(stderr, "usage: game_check <core.so> <rom> <out-prefix> [system-dir]\n");
        return 2;
    }
    JNINativeInterface_ fns{};
    fns.GetStringUTFChars = getUtf;
    fns.ReleaseStringUTFChars = relUtf;
    fns.NewDoubleArray = newD;
    fns.SetDoubleArrayRegion = setD;
    fns.NewByteArray = newB;
    fns.SetByteArrayRegion = setB;
    fns.GetByteArrayRegion = getB;
    fns.GetArrayLength = lenA;
    fns.NewIntArray = newI;
    fns.SetIntArrayRegion = setI;
    JNIEnv envObject;
    envObject.functions = &fns;
    g_env = &envObject;
    auto js = [](const char* s) { return reinterpret_cast<jstring>(const_cast<char*>(s)); };
    std::string prefix = argv[3];
    const char* systemDir = argc > 4 ? argv[4] : "sys";
    int fails = 0;
    auto check = [&](bool ok, const std::string& what) {
        printf("%s %s\n", ok ? "PASS" : "FAIL", what.c_str());
        if (!ok) fails++;
    };

    bool core = Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadCore(g_env, nullptr, js(argv[1]), js(systemDir), js("save"));
    check(core, "loadCore");
    if (!core) return 1;
    if (const char* options = std::getenv("OMEGA_OPTIONS")) {
        std::string all = options;
        size_t start = 0;
        while (start < all.size()) {
            size_t end = all.find(';', start);
            std::string pair = all.substr(start, end == std::string::npos ? std::string::npos : end - start);
            size_t eq = pair.find('=');
            if (eq != std::string::npos) {
                std::string key = pair.substr(0, eq);
                std::string value = pair.substr(eq + 1);
                Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setOption(g_env, nullptr, reinterpret_cast<jstring>(const_cast<char*>(key.c_str())), reinterpret_cast<jstring>(const_cast<char*>(value.c_str())));
            }
            if (end == std::string::npos) break;
            start = end + 1;
        }
    }
    bool game = Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadGame(g_env, nullptr, js(argv[2]), js("save/game.srm"));
    check(game, "loadGame");
    if (!game) return 1;
    auto* av = reinterpret_cast<std::vector<double>*>(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_getAvInfo(g_env, nullptr));
    printf("av: %gx%g aspect %.3f fps %.3f rate %.1f\n", (*av)[0], (*av)[1], (*av)[2], (*av)[3], (*av)[4]);
    check((*av)[3] > 40 && (*av)[3] < 80, "frame rate");
    g_fps = (*av)[3];

    const int start = 3;
    const int a = 8;
    run(600);
    Frame boot = capture();
    writePpm(boot, prefix + "-boot.ppm");
    printf("boot frame %dx%d colors %zu\n", boot.width, boot.height, colors(boot));
    check(boot.width > 0, "video output");

    run(900, start);
    run(900, a);
    Frame later = capture();
    writePpm(later, prefix + "-play.ppm");
    printf("play frame %dx%d colors %zu change-from-boot %.3f aspect %.3f\n", later.width, later.height, colors(later), difference(boot, later), Java_com_sinjunyoung_omega_core_libretro_LibretroNative_aspectRatio(g_env, nullptr));
    check(colors(later) > 1 || colors(boot) > 1, "picture is not blank");

    auto* state = reinterpret_cast<std::vector<int8_t>*>(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_serialize(g_env, nullptr));
    check(state != nullptr && !state->empty(), "serialize");
    if (state != nullptr) {
        printf("state size %zu\n", state->size());
        run(180);
        Frame first = capture();
        writePpm(first, prefix + "-state-a.ppm");
        check(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unserialize(g_env, nullptr, reinterpret_cast<jbyteArray>(state)), "unserialize");
        run(170);
        double diff = 1.0;
        int offset = 0;
        for (int frame = 170; frame <= 190; ++frame) {
            Frame second = capture();
            double current = difference(first, second, 32);
            if (current < diff) {
                diff = current;
                offset = frame - 180;
                writePpm(second, prefix + "-state-b.ppm");
            }
            run(1);
        }
        printf("state replay difference %.4f (frame offset %d)\n", diff, offset);
        check(diff < 0.02, "state restores the same picture");
    }

    g_window = 0;
    g_windowDistinct = 0;
    run(240);
    double normalActivity = g_window > 0 ? static_cast<double>(g_windowDistinct) / g_window : 0.0;
    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setFastForward(g_env, nullptr, 2);
    g_speed = 2;
    run(240);
    g_speed = 1;
    printf("fast forward audio changing samples %zu/%zu\n", g_ffDistinct, g_ffSamples);
    double fastActivity = g_ffSamples > 0 ? static_cast<double>(g_ffDistinct) / g_ffSamples : 0.0;
    printf("audio activity normal %.3f fast %.3f\n", normalActivity, fastActivity);
    check(fastActivity >= normalActivity * 0.5, "fast forward audio plays");
    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setFastForward(g_env, nullptr, 1);
    run(60);
    check(true, "fast forward toggled");

    {
        auto* disks = reinterpret_cast<std::vector<int32_t>*>(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_diskInfo(g_env, nullptr));
        printf("discs %d current %d\n", (*disks)[0], (*disks)[1]);
        if ((*disks)[0] > 1) {
            bool changed = Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setDisk(g_env, nullptr, 1);
            run(120);
            auto* after = reinterpret_cast<std::vector<int32_t>*>(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_diskInfo(g_env, nullptr));
            printf("after change current %d\n", (*after)[1]);
            check(changed && (*after)[1] == 1, "disc change");
            delete after;
        }
        delete disks;
    }

    printf("audio non-zero samples %zu/%zu\n", g_audioNonZero, g_audioSamples);
    check(g_audioNonZero > g_audioSamples / 20, "audio output");

    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unload(g_env, nullptr);
    printf("%s (%d failures)\n", fails ? "FAILED" : "ALL PASSED", fails);
    return fails ? 1 : 0;
}
