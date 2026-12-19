#pragma once

#include <aaudio/AAudio.h>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <vector>

class AudioOutput {
public:
    AudioOutput() = default;
    ~AudioOutput();

    bool start(double sourceSampleRate);
    // A core that changed its sample rate (SET_SYSTEM_AV_INFO): the stream is opened again for it
    // (paused if it was); nothing happens for the same rate
    void setSourceRate(double sourceSampleRate);
    void stop();
    void setPaused(bool paused);
    // How much sound is kept queued (the audio latency setting): aimed at, and skipped back to
    // past 2.5 times as much (at least 150 ms)
    void setLatency(double seconds);
    void write(const int16_t* frames, size_t frameCount);
    // From the run thread after each frame: every 5 s of running, logs what went wrong with the
    // sound, including the core going silent after it had played and the device no longer asking
    void report(bool stretching, double tempo, bool muted);

private:
    static aaudio_data_callback_result_t onData(AAudioStream* stream, void* userData, void* audioData, int32_t numFrames);
    static void onError(AAudioStream* stream, void* userData, aaudio_result_t error);

    void render(int16_t* out, int32_t numFrames);
    size_t available() const;
    bool openStream();
    void resetRing(double sourceSampleRate);
    void closeStream();
    void reopenIfLost();

    // stream_ is opened, paused and closed from the emulation thread (pause, start, stop, a new
    // sample rate) and from whichever thread a core writes its audio on (reopening a stream the
    // device dropped); the ring is resized under it too, so write() holds it
    std::mutex streamMutex_;
    bool paused_ = false;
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
    std::atomic<double> targetSeconds_{0.06};

    // Diagnostics, written by the device's callback and logged from write() every few seconds when
    // something went wrong: frames played as the held last sample because the ring was empty,
    // frames skipped because it held too much, frames a write found no room for.
    std::atomic<uint64_t> writtenFrames_{0};
    std::atomic<uint64_t> callbacks_{0};
    // Whether the core has sent any sound yet: before that (a 3DS game before its DSP is set up)
    // an empty queue is not counted
    std::atomic<bool> heard_{false};
    std::atomic<uint64_t> underrunFrames_{0};
    std::atomic<uint64_t> underrunCallbacks_{0};
    std::atomic<uint64_t> skippedFrames_{0};
    std::atomic<uint64_t> droppedFrames_{0};
    std::atomic<size_t> minFill_{SIZE_MAX};
    std::atomic<size_t> maxFill_{0};
    int64_t reportStart_ = 0;
};
