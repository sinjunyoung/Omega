#pragma once

#include <android/log.h>

#define OMEG_TAG "OmegaLibretro"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, OMEG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, OMEG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, OMEG_TAG, __VA_ARGS__)
