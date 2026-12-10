#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <aaudio/AAudio.h>
#include <cstdarg>
#include <cstdio>
#include <vector>

struct ANativeWindow {
    int32_t width = 0, height = 0, format = 0;
    std::vector<uint8_t> bits;
    int posts = 0;
};
ANativeWindow g_window;
int __android_log_print(int, const char* tag, const char* fmt, ...) {
    va_list a; va_start(a, fmt); printf("[%s] ", tag); vprintf(fmt, a); printf("\n"); va_end(a); return 0;
}
void ANativeWindow_release(ANativeWindow*) {}
ANativeWindow* ANativeWindow_fromSurface(JNIEnv*, jobject) { return &g_window; }
int32_t ANativeWindow_setBuffersGeometry(ANativeWindow* w, int32_t width, int32_t height, int32_t format) {
    w->width = width; w->height = height; w->format = format;
    w->bits.assign(size_t(width) * height * (format == WINDOW_FORMAT_RGB_565 ? 2 : 4), 0);
    return 0;
}
int32_t ANativeWindow_lock(ANativeWindow* w, ANativeWindow_Buffer* b, void*) {
    b->width = w->width; b->height = w->height; b->stride = w->width; b->format = w->format; b->bits = w->bits.data(); return 0;
}
int32_t ANativeWindow_unlockAndPost(ANativeWindow* w) { w->posts++; return 0; }

struct AAudioStreamBuilder { AAudioStream_dataCallback cb; void* ud; };
struct AAudioStream { AAudioStream_dataCallback cb; void* ud; };
AAudioStream g_stream;
aaudio_result_t AAudio_createStreamBuilder(AAudioStreamBuilder** b) { *b = new AAudioStreamBuilder(); return AAUDIO_OK; }
void AAudioStreamBuilder_setDirection(AAudioStreamBuilder*, int32_t) {}
void AAudioStreamBuilder_setFormat(AAudioStreamBuilder*, int32_t) {}
void AAudioStreamBuilder_setChannelCount(AAudioStreamBuilder*, int32_t) {}
void AAudioStreamBuilder_setPerformanceMode(AAudioStreamBuilder*, int32_t) {}
void AAudioStreamBuilder_setSharingMode(AAudioStreamBuilder*, int32_t) {}
void AAudioStreamBuilder_setDataCallback(AAudioStreamBuilder* b, AAudioStream_dataCallback cb, void* ud) { b->cb = cb; b->ud = ud; }
void AAudioStreamBuilder_setErrorCallback(AAudioStreamBuilder*, AAudioStream_errorCallback, void*) {}
aaudio_result_t AAudioStreamBuilder_openStream(AAudioStreamBuilder* b, AAudioStream** s) { g_stream.cb = b->cb; g_stream.ud = b->ud; *s = &g_stream; return AAUDIO_OK; }
aaudio_result_t AAudioStreamBuilder_delete(AAudioStreamBuilder* b) { delete b; return AAUDIO_OK; }
int32_t AAudioStream_getSampleRate(AAudioStream*) { return 48000; }
aaudio_result_t AAudioStream_requestStart(AAudioStream*) { return AAUDIO_OK; }
aaudio_result_t AAudioStream_requestStop(AAudioStream*) { return AAUDIO_OK; }
aaudio_result_t AAudioStream_requestPause(AAudioStream*) { return AAUDIO_OK; }
aaudio_result_t AAudioStream_close(AAudioStream*) { return AAUDIO_OK; }
