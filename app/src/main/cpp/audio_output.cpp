#include "audio_output.h"

#include "log.h"

#include <algorithm>
#include <cstring>

namespace {
constexpr double kTargetLatencySeconds = 0.06;
constexpr double kMaxLatencySeconds = 0.15;
constexpr double kRateControl = 0.005;
}

AudioOutput::~AudioOutput() {
    stop();
}

bool AudioOutput::start(double sourceSampleRate) {
    std::lock_guard<std::mutex> lock(streamMutex_);
    closeStream();
    paused_ = false;
    resetRing(sourceSampleRate);
    return openStream();
}

void AudioOutput::setSourceRate(double sourceSampleRate) {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (sourceSampleRate <= 0 || sourceSampleRate == sourceRate_ || capacityFrames_ == 0) {
        return;
    }
    LOGI("Audio source rate %.1f -> %.1f Hz", sourceRate_, sourceSampleRate);
    // The stream is stopped first: its callback reads the ring and the rates being changed
    bool open = stream_ != nullptr;
    closeStream();
    resetRing(sourceSampleRate);
    if (open && openStream() && paused_) {
        AAudioStream_requestPause(stream_);
    }
}

void AudioOutput::resetRing(double sourceSampleRate) {
    sourceRate_ = sourceSampleRate > 0 ? sourceSampleRate : 48000.0;
    capacityFrames_ = static_cast<size_t>(sourceRate_ / 4);
    ring_.assign(capacityFrames_ * 2, 0);
    readPos_ = 0;
    writePos_ = 0;
    phase_ = 0.0;
}

bool AudioOutput::openStream() {
    AAudioStreamBuilder* builder = nullptr;
    if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK) {
        LOGE("AAudio_createStreamBuilder failed");
        return false;
    }
    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_I16);
    AAudioStreamBuilder_setChannelCount(builder, 2);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setDataCallback(builder, &AudioOutput::onData, this);
    AAudioStreamBuilder_setErrorCallback(builder, &AudioOutput::onError, this);

    aaudio_result_t result = AAudioStreamBuilder_openStream(builder, &stream_);
    AAudioStreamBuilder_delete(builder);
    if (result != AAUDIO_OK) {
        LOGE("AAudioStreamBuilder_openStream failed: %d", result);
        stream_ = nullptr;
        return false;
    }

    outputRate_ = AAudioStream_getSampleRate(stream_);
    step_ = sourceRate_ / outputRate_;
    LOGI("Audio source %.1f Hz -> output %.1f Hz", sourceRate_, outputRate_);

    result = AAudioStream_requestStart(stream_);
    if (result != AAUDIO_OK) {
        LOGE("AAudioStream_requestStart failed: %d", result);
        closeStream();
        return false;
    }
    return true;
}

void AudioOutput::closeStream() {
    if (stream_ != nullptr) {
        AAudioStream_requestStop(stream_);
        // requestStop returns before the stream has stopped: wait for it (at most 100 ms), so a data
        // callback still running is done with the ring before the stream is closed or the ring changed
        aaudio_stream_state_t next = AAUDIO_STREAM_STATE_UNINITIALIZED;
        AAudioStream_waitForStateChange(stream_, AAUDIO_STREAM_STATE_STOPPING, &next, 100'000'000);
        AAudioStream_close(stream_);
        stream_ = nullptr;
    }
}

void AudioOutput::stop() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    closeStream();
}

// A stream the device dropped (headphones unplugged, Bluetooth gone) is opened again on the new
// output, in the state the game had it in
void AudioOutput::reopenIfLost() {
    if (!restart_.exchange(false)) {
        return;
    }
    std::lock_guard<std::mutex> lock(streamMutex_);
    closeStream();
    if (openStream() && paused_) {
        AAudioStream_requestPause(stream_);
    }
}

void AudioOutput::setPaused(bool paused) {
    reopenIfLost();
    std::lock_guard<std::mutex> lock(streamMutex_);
    paused_ = paused;
    if (stream_ == nullptr) {
        return;
    }
    if (paused) {
        AAudioStream_requestPause(stream_);
    } else {
        AAudioStream_requestStart(stream_);
    }
}

size_t AudioOutput::available() const {
    return writePos_.load(std::memory_order_acquire) - readPos_.load(std::memory_order_acquire);
}

void AudioOutput::write(const int16_t* frames, size_t frameCount) {
    reopenIfLost();
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (capacityFrames_ == 0) {
        return;
    }
    size_t free = capacityFrames_ - available();
    size_t count = std::min(frameCount, free);
    size_t w = writePos_.load(std::memory_order_relaxed);
    for (size_t i = 0; i < count; ++i) {
        size_t idx = (w + i) % capacityFrames_;
        ring_[idx * 2] = frames[i * 2];
        ring_[idx * 2 + 1] = frames[i * 2 + 1];
    }
    writePos_.store(w + count, std::memory_order_release);
}

void AudioOutput::render(int16_t* out, int32_t numFrames) {
    size_t r = readPos_.load(std::memory_order_relaxed);
    size_t avail = writePos_.load(std::memory_order_acquire) - r;

    auto target = static_cast<size_t>(sourceRate_ * kTargetLatencySeconds);
    auto limit = static_cast<size_t>(sourceRate_ * kMaxLatencySeconds);
    if (avail > limit) {
        r += avail - target;
        avail = target;
        phase_ = 0.0;
    }
    double fill = target > 0 ? (static_cast<double>(avail) - static_cast<double>(target)) / static_cast<double>(target) : 0.0;
    fill = std::max(-1.0, std::min(1.0, fill));
    double step = step_ * (1.0 + kRateControl * fill);

    for (int32_t i = 0; i < numFrames; ++i) {
        if (avail < 2) {
            out[i * 2] = lastLeft_;
            out[i * 2 + 1] = lastRight_;
            continue;
        }
        size_t i0 = r % capacityFrames_;
        size_t i1 = (r + 1) % capacityFrames_;
        double t = phase_;
        int16_t left = static_cast<int16_t>(ring_[i0 * 2] + (ring_[i1 * 2] - ring_[i0 * 2]) * t);
        int16_t right = static_cast<int16_t>(ring_[i0 * 2 + 1] + (ring_[i1 * 2 + 1] - ring_[i0 * 2 + 1]) * t);
        out[i * 2] = left;
        out[i * 2 + 1] = right;
        lastLeft_ = left;
        lastRight_ = right;

        phase_ += step;
        while (phase_ >= 1.0 && avail >= 2) {
            phase_ -= 1.0;
            ++r;
            --avail;
        }
    }
    readPos_.store(r, std::memory_order_release);
}

aaudio_data_callback_result_t AudioOutput::onData(AAudioStream*, void* userData, void* audioData, int32_t numFrames) {
    static_cast<AudioOutput*>(userData)->render(static_cast<int16_t*>(audioData), numFrames);
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void AudioOutput::onError(AAudioStream*, void* userData, aaudio_result_t error) {
    LOGW("AAudio error %d, stream will be reopened", error);
    if (error == AAUDIO_ERROR_DISCONNECTED) {
        static_cast<AudioOutput*>(userData)->restart_ = true;
    }
}
