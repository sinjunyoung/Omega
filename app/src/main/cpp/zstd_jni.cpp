#include <jni.h>

#include <vector>

#include "zstd.h"

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_sinjunyoung_omega_probe_ZstdNative_decompress(JNIEnv *env, jobject, jbyteArray source, jint size) {
    if (source == nullptr || size <= 0) {
        return nullptr;
    }
    jsize length = env->GetArrayLength(source);
    std::vector<uint8_t> input(static_cast<size_t>(length));
    env->GetByteArrayRegion(source, 0, length, reinterpret_cast<jbyte *>(input.data()));
    std::vector<uint8_t> output(static_cast<size_t>(size));
    size_t result = ZSTD_decompress(output.data(), output.size(), input.data(), input.size());
    if (ZSTD_isError(result)) {
        return nullptr;
    }
    jbyteArray array = env->NewByteArray(static_cast<jsize>(result));
    env->SetByteArrayRegion(array, 0, static_cast<jsize>(result), reinterpret_cast<const jbyte *>(output.data()));
    return array;
}
