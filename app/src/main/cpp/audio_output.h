#pragma once

#include <aaudio/AAudio.h>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <vector>

class AudioOutput {
public:
    AudioOutput() = default;
    ~AudioOutput();

    bool start(double sourceSampleRate);
    void stop();
    void setPaused(bool paused);
    void write(const int16_t* frames, size_t frameCount);

private:
    static aaudio_data_callback_result_t onData(AAudioStream* stream, void* userData, void* audioData, int32_t numFrames);
    static void onError(AAudioStream* stream, void* userData, aaudio_result_t error);

    void render(int16_t* out, int32_t numFrames);
    size_t available() const;
    bool openStream();
    void closeStream();

    AAudioStream* stream_ = nullptr;
    std::vector<int16_t> ring_;
    size_t capacityFrames_ = 0;
    std::atomic<size_t> readPos_{0};
    std::atomic<size_t> writePos_{0};
    double sourceRate_ = 48000.0;
    double outputRate_ = 48000.0;
    double step_ = 1.0;
    double phase_ = 0.0;
    int16_t lastLeft_ = 0;
    int16_t lastRight_ = 0;
    std::atomic<bool> restart_{false};
};
