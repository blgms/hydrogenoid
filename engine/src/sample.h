// Hydrogenoid audio engine — decoded samples and the sample cache.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#pragma once

#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace h2 {

// A decoded sample, kept at its original sample rate (resampling happens at
// playback time together with pitch shifting). Mono samples only fill `left`.
struct Sample {
    std::vector<float> left;
    std::vector<float> right;   // empty for mono samples
    int frames = 0;
    int sampleRate = 44100;
    std::string path;

    bool isStereo() const { return !right.empty(); }
    const float* dataL() const { return left.data(); }
    const float* dataR() const { return isStereo() ? right.data() : left.data(); }
};

enum class SampleLoadError {
    None = 0,
    NotFound = 1,
    UnsupportedFormat = 2,
    DecodeFailed = 3,
};

// Decodes WAV/AIFF/W64 (dr_wav), FLAC (dr_flac) and Ogg Vorbis (stb_vorbis).
// The format is detected from the file content, not its extension.
std::shared_ptr<Sample> loadSampleFile(const std::string& path, SampleLoadError* error);

// Decoded samples shared between kits, songs and offline renders. Only used
// from non real-time threads.
class SampleCache {
public:
    std::shared_ptr<Sample> get(const std::string& path, SampleLoadError* error);
    void purgeUnused();

private:
    std::mutex mutex_;
    std::map<std::string, std::weak_ptr<Sample>> cache_;
};

} // namespace h2
