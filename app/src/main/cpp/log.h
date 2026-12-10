#pragma once

#include <android/log.h>

#define OMNI_TAG "OmniLibretro"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, OMNI_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, OMNI_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, OMNI_TAG, __VA_ARGS__)
