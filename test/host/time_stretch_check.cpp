#include <algorithm>
#include <cmath>
#include <cstdio>
#include <vector>

#include "time_stretch.h"

static int failures = 0;

static void check(bool ok, const char* what) {
    printf("%s %s\n", ok ? "PASS" : "FAIL", what);
    if (!ok) failures++;
}

static double measureFrequency(const std::vector<int16_t>& out, double rate) {
    size_t crossings = 0;
    size_t frames = out.size() / 2;
    for (size_t i = 1; i < frames; ++i) {
        if (out[(i - 1) * 2] < 0 && out[i * 2] >= 0) crossings++;
    }
    return crossings * rate / frames;
}

static void run(double rate, double tempo) {
    TimeStretch stretch;
    stretch.configure(rate);
    stretch.setTempo(tempo);
    const double freq = 440.0;
    size_t total = static_cast<size_t>(rate * 4);
    std::vector<int16_t> all;
    std::vector<int16_t> chunk;
    std::vector<int16_t> out;
    size_t block = static_cast<size_t>(rate / 60.0);
    for (size_t start = 0; start < total; start += block) {
        chunk.clear();
        for (size_t i = start; i < start + block; ++i) {
            auto v = static_cast<int16_t>(12000 * std::sin(2 * M_PI * freq * i / rate));
            chunk.push_back(v);
            chunk.push_back(v);
        }
        stretch.process(chunk.data(), block, out);
        all.insert(all.end(), out.begin(), out.end());
    }
    double ratio = static_cast<double>(all.size() / 2) / total;
    double measured = measureFrequency(all, rate);
    int maxJump = 0;
    for (size_t i = 1; i < all.size() / 2; ++i) {
        maxJump = std::max(maxJump, std::abs(all[i * 2] - all[(i - 1) * 2]));
    }
    int smooth = static_cast<int>(12000 * 2 * M_PI * freq / rate * 1.6) + 2;
    printf("rate %.0f tempo %.2f: length ratio %.3f pitch %.1f Hz max step %d (limit %d)\n", rate, tempo, ratio, measured, maxJump, smooth);
    char label[96];
    snprintf(label, sizeof(label), "tempo %.2f at %.0f Hz changes length to match", tempo, rate);
    check(std::fabs(ratio - 1.0 / tempo) < 0.05 * std::max(1.0, 1.0 / tempo), label);
    snprintf(label, sizeof(label), "tempo %.2f at %.0f Hz keeps pitch", tempo, rate);
    check(std::fabs(measured - freq) < 10.0, label);
    snprintf(label, sizeof(label), "tempo %.2f at %.0f Hz has no clicks", tempo, rate);
    check(maxJump <= smooth, label);
}

int main() {
    for (double rate : {32040.0, 44100.0, 48000.0, 65536.0, 384000.0}) {
        for (double tempo : {0.5, 0.67, 0.8, 2.0, 3.0, 4.0}) {
            run(rate, tempo);
        }
    }
    printf(failures == 0 ? "ALL PASSED\n" : "FAILED (%d)\n", failures);
    return failures == 0 ? 0 : 1;
}
