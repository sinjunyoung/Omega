#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

class TimeStretch {
public:
    void configure(double sampleRate);
    void setTempo(double tempo);
    void reset();
    void process(const int16_t* frames, size_t frameCount, std::vector<int16_t>& out);
    // Stretching stops: out gets the input not played yet, joined to the last output, and the
    // stretcher starts over
    void flush(std::vector<int16_t>& out);

private:
    size_t findBestOffset(const float* base) const;
    double correlation(const float* base, size_t offset) const;

    std::vector<float> input_;
    std::vector<float> overlap_;
    size_t sequence_ = 0;
    size_t overlapLength_ = 0;
    size_t seek_ = 0;
    size_t stride_ = 1;
    double tempo_ = 1.0;
    double skipFraction_ = 0.0;
    bool primed_ = false;
};
