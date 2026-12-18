#include <jni.h>

#include "chd_reader.h"

extern "C" JNIEXPORT jlong JNICALL
Java_com_sinjunyoung_omega_probe_ChdNative_open(JNIEnv *env, jobject, jstring path) {
    const char *value = env->GetStringUTFChars(path, nullptr);
    omega_chd *image = omega_chd_open(value);
    env->ReleaseStringUTFChars(path, value);
    return reinterpret_cast<jlong>(image);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_sinjunyoung_omega_probe_ChdNative_openFd(JNIEnv *, jobject, jint fd) {
    return reinterpret_cast<jlong>(omega_chd_open_fd(fd));
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_sinjunyoung_omega_probe_ChdNative_readSector(JNIEnv *env, jobject, jlong handle, jint lba) {
    auto *image = reinterpret_cast<omega_chd *>(handle);
    uint8_t buffer[2048];
    if (lba < 0 || !omega_chd_read_sector(image, static_cast<uint32_t>(lba), buffer)) {
        return nullptr;
    }
    jbyteArray result = env->NewByteArray(sizeof(buffer));
    env->SetByteArrayRegion(result, 0, sizeof(buffer), reinterpret_cast<const jbyte *>(buffer));
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_sinjunyoung_omega_probe_ChdNative_close(JNIEnv *, jobject, jlong handle) {
    omega_chd_close(reinterpret_cast<omega_chd *>(handle));
}
