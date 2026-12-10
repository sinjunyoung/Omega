#include <jni.h>
#include <android/native_window.h>
#include <aaudio/AAudio.h>
#include <cstdio>
#include <cstring>
#include <vector>

struct ANativeWindow { int32_t width, height, format; std::vector<uint8_t> bits; int posts; };
extern ANativeWindow g_window;
struct AAudioStream { AAudioStream_dataCallback cb; void* ud; };
extern AAudioStream g_stream;

extern "C" {
jboolean Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadCore(JNIEnv*, jobject, jstring, jstring, jstring);
jboolean Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadGame(JNIEnv*, jobject, jstring, jstring);
jdoubleArray Java_com_sinjunyoung_omega_core_libretro_LibretroNative_getAvInfo(JNIEnv*, jobject);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setSurface(JNIEnv*, jobject, jobject);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(JNIEnv*, jobject);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setButton(JNIEnv*, jobject, jint, jint, jboolean);
jbyteArray Java_com_sinjunyoung_omega_core_libretro_LibretroNative_serialize(JNIEnv*, jobject);
jboolean Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unserialize(JNIEnv*, jobject, jbyteArray);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setPaused(JNIEnv*, jobject, jboolean);
void Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unload(JNIEnv*, jobject);
}

static const char* JNICALL getUtf(JNIEnv*, jstring s, jboolean*) { return reinterpret_cast<const char*>(s); }
static void JNICALL relUtf(JNIEnv*, jstring, const char*) {}
static jdoubleArray JNICALL newD(JNIEnv*, jsize n) { return reinterpret_cast<jdoubleArray>(new std::vector<double>(n)); }
static void JNICALL setD(JNIEnv*, jdoubleArray a, jsize s, jsize n, const jdouble* v) { auto* vec = reinterpret_cast<std::vector<double>*>(a); std::memcpy(vec->data() + s, v, n * sizeof(double)); }
static jbyteArray JNICALL newB(JNIEnv*, jsize n) { return reinterpret_cast<jbyteArray>(new std::vector<int8_t>(n)); }
static void JNICALL setB(JNIEnv*, jbyteArray a, jsize s, jsize n, const jbyte* v) { auto* vec = reinterpret_cast<std::vector<int8_t>*>(a); std::memcpy(vec->data() + s, v, n); }
static void JNICALL getB(JNIEnv*, jbyteArray a, jsize s, jsize n, jbyte* v) { auto* vec = reinterpret_cast<std::vector<int8_t>*>(a); std::memcpy(v, vec->data() + s, n); }
static jsize JNICALL lenA(JNIEnv*, jarray a) { return jsize(reinterpret_cast<std::vector<int8_t>*>(a)->size()); }

static uint32_t pixel(int x, int y) {
    const auto& w = g_window;
    if (w.format == WINDOW_FORMAT_RGB_565) { uint16_t p; std::memcpy(&p, &w.bits[(y * w.width + x) * 2], 2); return p; }
    uint32_t p; std::memcpy(&p, &w.bits[(y * w.width + x) * 4], 4); return p;
}

int main(int argc, char** argv) {
    JNINativeInterface_ fns{};
    fns.GetStringUTFChars = getUtf; fns.ReleaseStringUTFChars = relUtf;
    fns.NewDoubleArray = newD; fns.SetDoubleArrayRegion = setD;
    fns.NewByteArray = newB; fns.SetByteArrayRegion = setB; fns.GetByteArrayRegion = getB; fns.GetArrayLength = lenA;
    JNIEnv envObj; envObj.functions = &fns; JNIEnv* env = &envObj;
    auto js = [](const char* s) { return reinterpret_cast<jstring>(const_cast<char*>(s)); };
    int fails = 0;
    auto check = [&](bool ok, const char* what) { printf("%s %s\n", ok ? "PASS" : "FAIL", what); if (!ok) fails++; };

    check(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadCore(env, nullptr, js(argv[1]), js("sys"), js("save")), "loadCore");
    check(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_loadGame(env, nullptr, js(argv[2]), js("save/omega_test.srm")), "loadGame");
    auto* av = reinterpret_cast<std::vector<double>*>(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_getAvInfo(env, nullptr));
    printf("av: %gx%g aspect %.3f fps %.3f rate %.1f\n", (*av)[0], (*av)[1], (*av)[2], (*av)[3], (*av)[4]);
    check((*av)[0] == 240 && (*av)[1] == 160, "geometry 240x160");
    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setSurface(env, nullptr, reinterpret_cast<jobject>(1));

    for (int i = 0; i < 60; ++i) Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(env, nullptr);
    printf("window %dx%d format %d posts %d\n", g_window.width, g_window.height, g_window.format, g_window.posts);
    check(g_window.posts >= 55, "frames presented");
    uint32_t red = pixel(10, 10), green = pixel(120, 10), blue = pixel(200, 10);
    printf("bars: %08x %08x %08x\n", red, green, blue);
    bool is565 = g_window.format == WINDOW_FORMAT_RGB_565;
    check(is565 ? red == 0xF800 : red == 0xFF0000FFu, "red bar");
    check(is565 ? green == 0x07C0 : green == 0xFF00FF00u, "green bar");
    check(is565 ? blue == 0x001F : blue == 0xFFFF0000u, "blue bar");

    auto findBox = [&]() { for (int x = 0; x < 240; ++x) { uint32_t p = pixel(x, 80); uint32_t white = is565 ? 0xFFDF : 0xFFFFFFFFu; uint32_t yellow = is565 ? 0xFFC0 : 0xFF00FFFFu; if (p == white || p == yellow) return std::make_pair(x, p); } return std::make_pair(-1, 0u); };
    auto b1 = findBox();
    for (int i = 0; i < 10; ++i) Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(env, nullptr);
    auto b2 = findBox();
    printf("box x %d -> %d\n", b1.first, b2.first);
    check(b1.first >= 0 && b2.first > b1.first, "box animates");

    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setButton(env, nullptr, 0, 8, JNI_TRUE);
    for (int i = 0; i < 3; ++i) Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(env, nullptr);
    auto b3 = findBox();
    printf("box color with A: %08x\n", b3.second);
    check(b3.second == (is565 ? 0xFFC0u : 0xFF00FFFFu), "A button changes color");
    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setButton(env, nullptr, 0, 8, JNI_FALSE);

    auto* state = reinterpret_cast<std::vector<int8_t>*>(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_serialize(env, nullptr));
    check(state != nullptr && !state->empty(), "serialize");
    int savedX = findBox().first;
    for (int i = 0; i < 30; ++i) Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(env, nullptr);
    check(Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unserialize(env, nullptr, reinterpret_cast<jbyteArray>(state)), "unserialize");
    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_runFrame(env, nullptr);
    int restoredX = findBox().first;
    printf("box saved %d restored %d\n", savedX, restoredX);
    check(restoredX >= savedX && restoredX <= savedX + 2, "state restores position");

    std::vector<int16_t> out(48000 / 60 * 2 * 10);
    g_stream.cb(&g_stream, g_stream.ud, out.data(), int32_t(out.size() / 2));
    check(true, "audio callback ran");

    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_setPaused(env, nullptr, JNI_TRUE);
    Java_com_sinjunyoung_omega_core_libretro_LibretroNative_unload(env, nullptr);
    check(true, "unload");
    printf("%s (%d failures)\n", fails ? "FAILED" : "ALL PASSED", fails);
    return fails ? 1 : 0;
}
