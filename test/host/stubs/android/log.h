#pragma once
enum { ANDROID_LOG_DEBUG=3, ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR };
int __android_log_print(int, const char*, const char*, ...);
