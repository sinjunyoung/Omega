#include "time_stretch.h"

#include <algorithm>
#include <cmath>

namespace {
constexpr double kSequenceSeconds = 0.040;
constexpr double kOverlapSeconds = 0.010;
constexpr double kSeekSeconds = 0.015;
constexpr double kCorrelationRate = 16000.0;
constexpr double kMinTempo = 0.25;

int16_t clamp16(float value) {
    return static_cast<int16_t>(std::max(-32768.0f, std::min(32767.0f, std::round(value))));
}
}

void TimeStretch::configure(double sampleRate) {
    sequence_ = std::max<size_t>(64, static_cast<size_t>(sampleRate * kSequenceSeconds));
    overlapLength_ = std::max<size_t>(16, static_cast<size_t>(sampleRate * kOverlapSeconds));
    seek_ = std::max<size_t>(16, static_cast<size_t>(sampleRate * kSeekSeconds));
    stride_ = std::max<size_t>(1, static_cast<size_t>(std::lround(sampleRate / kCorrelationRate)));
    reset();
}

void TimeStretch::setTempo(double tempo) {
    tempo_ = std::max(kMinTempo, tempo);
}

void TimeStretch::reset() {
    input_.clear();
    overlap_.assign(overlapLength_ * 2, 0.0f);
    skipFraction_ = 0.0;
    primed_ = false;
}

double TimeStretch::correlation(const float* base, size_t offset) const {
    double cross = 0.0;
    double energy = 0.0;
    for (size_t i = 0; i < overlapLength_; i += stride_) {
        float a = overlap_[i * 2] + overlap_[i * 2 + 1];
        float b = base[(offset + i) * 2] + base[(offset + i) * 2 + 1];
        cross += static_cast<double>(a) * b;
        energy += static_cast<double>(b) * b;
    }
    return energy > 0.0 ? cross / std::sqrt(energy) : 0.0;
}

size_t TimeStretch::findBestOffset(const float* base) const {
    size_t coarse = stride_ * 2;
    size_t best = 0;
    double bestScore = -1e300;
    for (size_t offset = 0; offset < seek_; offset += coarse) {
        double score = correlation(base, offset);
        if (score > bestScore) {
            bestScore = score;
            best = offset;
        }
    }
    size_t from = best > coarse ? best - coarse : 0;
    size_t to = std::min(seek_ - 1, best + coarse);
    for (size_t offset = from; offset <= to; ++offset) {
        double score = correlation(base, offset);
        if (score > bestScore) {
            bestScore = score;
            best = offset;
        }
    }
    return best;
}

void TimeStretch::process(const int16_t* frames, size_t frameCount, std::vector<int16_t>& out) {
    out.clear();
    if (sequence_ == 0) {
        return;
    }
    input_.reserve(input_.size() + frameCount * 2);
    for (size_t i = 0; i < frameCount * 2; ++i) {
        input_.push_back(frames[i]);
    }

    size_t needed = std::max(seek_ + sequence_, static_cast<size_t>(std::ceil(tempo_ * static_cast<double>(sequence_ - overlapLength_))) + 1);
    size_t consumed = 0;
    while (input_.size() / 2 >= consumed + needed) {
        const float* base = input_.data() + consumed * 2;
        if (!primed_) {
            std::copy(base, base + overlapLength_ * 2, overlap_.begin());
            primed_ = true;
        }

        size_t offset = findBestOffset(base);

        const float* start = base + offset * 2;
        for (size_t i = 0; i < overlapLength_; ++i) {
            float fadeIn = static_cast<float>(i) / static_cast<float>(overlapLength_);
            float fadeOut = 1.0f - fadeIn;
            out.push_back(clamp16(overlap_[i * 2] * fadeOut + start[i * 2] * fadeIn));
            out.push_back(clamp16(overlap_[i * 2 + 1] * fadeOut + start[i * 2 + 1] * fadeIn));
        }
        for (size_t i = overlapLength_; i < sequence_ - overlapLength_; ++i) {
            out.push_back(clamp16(start[i * 2]));
            out.push_back(clamp16(start[i * 2 + 1]));
        }
        std::copy(start + (sequence_ - overlapLength_) * 2, start + sequence_ * 2, overlap_.begin());

        double skip = tempo_ * static_cast<double>(sequence_ - overlapLength_) + skipFraction_;
        auto whole = static_cast<size_t>(skip);
        skipFraction_ = skip - static_cast<double>(whole);
        consumed += whole;
    }
    if (consumed > 0) {
        input_.erase(input_.begin(), input_.begin() + static_cast<std::ptrdiff_t>(consumed * 2));
    }
}

void TimeStretch::flush(std::vector<int16_t>& out) {
    out.clear();
    size_t frames = input_.size() / 2;
    size_t fade = primed_ ? std::min(overlapLength_, frames) : 0;
    out.reserve(frames * 2);
    for (size_t i = 0; i < fade; ++i) {
        float fadeIn = static_cast<float>(i) / static_cast<float>(fade);
        float fadeOut = 1.0f - fadeIn;
        out.push_back(clamp16(overlap_[i * 2] * fadeOut + input_[i * 2] * fadeIn));
        out.push_back(clamp16(overlap_[i * 2 + 1] * fadeOut + input_[i * 2 + 1] * fadeIn));
    }
    for (size_t i = fade * 2; i < frames * 2; ++i) {
        out.push_back(clamp16(input_[i]));
    }
    reset();
}
