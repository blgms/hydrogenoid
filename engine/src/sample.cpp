// Hydrogenoid audio engine — sample decoding.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#include "sample.h"

#include <cstdio>
#include <cstdlib>
#include <cstring>

#include "../third_party/dr_flac.h"
#include "../third_party/dr_wav.h"

#define STB_VORBIS_HEADER_ONLY
#include "../third_party/stb_vorbis.c"

#ifdef _WIN32
#include <windows.h>
#endif

namespace h2 {
namespace {

FILE* openUtf8(const std::string& path) {
#ifdef _WIN32
    const int len = MultiByteToWideChar(CP_UTF8, 0, path.c_str(), -1, nullptr, 0);
    if (len <= 0) return nullptr;
    std::wstring wide(static_cast<size_t>(len), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, path.c_str(), -1, &wide[0], len);
    return _wfopen(wide.c_str(), L"rb");
#else
    return std::fopen(path.c_str(), "rb");
#endif
}

bool readWholeFile(const std::string& path, std::vector<unsigned char>& out) {
    FILE* f = openUtf8(path);
    if (f == nullptr) return false;
    std::fseek(f, 0, SEEK_END);
    const long size = std::ftell(f);
    std::fseek(f, 0, SEEK_SET);
    if (size <= 0) {
        std::fclose(f);
        return false;
    }
    out.resize(static_cast<size_t>(size));
    const size_t read = std::fread(out.data(), 1, out.size(), f);
    std::fclose(f);
    return read == out.size();
}

// Splits interleaved frames into left/right planes (first two channels only).
std::shared_ptr<Sample> fromInterleaved(const float* data, uint64_t frames, unsigned channels,
                                        unsigned rate, const std::string& path) {
    if (data == nullptr || frames == 0 || channels == 0 || rate == 0) return nullptr;
    auto sample = std::make_shared<Sample>();
    sample->frames = static_cast<int>(frames);
    sample->sampleRate = static_cast<int>(rate);
    sample->path = path;
    sample->left.resize(frames);
    if (channels >= 2) sample->right.resize(frames);
    for (uint64_t i = 0; i < frames; ++i) {
        sample->left[i] = data[i * channels];
        if (channels >= 2) sample->right[i] = data[i * channels + 1];
    }
    // A stereo file with identical channels is stored as mono (half the work).
    if (channels >= 2 && std::memcmp(sample->left.data(), sample->right.data(),
                                     frames * sizeof(float)) == 0) {
        sample->right.clear();
        sample->right.shrink_to_fit();
    }
    return sample;
}

std::shared_ptr<Sample> decodeWav(const std::vector<unsigned char>& bytes, const std::string& path) {
    unsigned channels = 0, rate = 0;
    drwav_uint64 frames = 0;
    float* data = drwav_open_memory_and_read_pcm_frames_f32(bytes.data(), bytes.size(), &channels,
                                                            &rate, &frames, nullptr);
    auto sample = fromInterleaved(data, frames, channels, rate, path);
    drwav_free(data, nullptr);
    return sample;
}

std::shared_ptr<Sample> decodeFlac(const std::vector<unsigned char>& bytes, const std::string& path) {
    unsigned channels = 0, rate = 0;
    drflac_uint64 frames = 0;
    float* data = drflac_open_memory_and_read_pcm_frames_f32(bytes.data(), bytes.size(), &channels,
                                                             &rate, &frames, nullptr);
    auto sample = fromInterleaved(data, frames, channels, rate, path);
    drflac_free(data, nullptr);
    return sample;
}

std::shared_ptr<Sample> decodeVorbis(const std::vector<unsigned char>& bytes, const std::string& path) {
    int error = 0;
    stb_vorbis* vorbis = stb_vorbis_open_memory(bytes.data(), static_cast<int>(bytes.size()), &error,
                                                nullptr);
    if (vorbis == nullptr) return nullptr;
    const stb_vorbis_info info = stb_vorbis_get_info(vorbis);
    const int channels = info.channels;
    std::vector<float> interleaved;
    std::vector<float> chunk(4096 * static_cast<size_t>(std::max(channels, 1)));
    while (channels > 0) {
        const int got = stb_vorbis_get_samples_float_interleaved(
            vorbis, channels, chunk.data(), static_cast<int>(chunk.size()));
        if (got <= 0) break;
        interleaved.insert(interleaved.end(), chunk.begin(),
                           chunk.begin() + static_cast<long>(got) * channels);
    }
    stb_vorbis_close(vorbis);
    if (channels <= 0) return nullptr;
    return fromInterleaved(interleaved.data(), interleaved.size() / channels,
                           static_cast<unsigned>(channels), info.sample_rate, path);
}

} // namespace

std::shared_ptr<Sample> loadSampleFile(const std::string& path, SampleLoadError* error) {
    auto setError = [&](SampleLoadError e) {
        if (error != nullptr) *error = e;
    };
    std::vector<unsigned char> bytes;
    if (!readWholeFile(path, bytes)) {
        setError(SampleLoadError::NotFound);
        return nullptr;
    }
    if (bytes.size() < 12) {
        setError(SampleLoadError::UnsupportedFormat);
        return nullptr;
    }

    std::shared_ptr<Sample> sample;
    const char* magic = reinterpret_cast<const char*>(bytes.data());
    if (std::memcmp(magic, "fLaC", 4) == 0) {
        sample = decodeFlac(bytes, path);
    } else if (std::memcmp(magic, "OggS", 4) == 0) {
        sample = decodeVorbis(bytes, path);
    } else if (std::memcmp(magic, "RIFF", 4) == 0 || std::memcmp(magic, "RIFX", 4) == 0 ||
               std::memcmp(magic, "RF64", 4) == 0 || std::memcmp(magic, "FORM", 4) == 0 ||
               std::memcmp(magic, "riff", 4) == 0) {
        sample = decodeWav(bytes, path);
    } else {
        setError(SampleLoadError::UnsupportedFormat);
        return nullptr;
    }

    if (sample == nullptr) {
        setError(SampleLoadError::DecodeFailed);
        return nullptr;
    }
    setError(SampleLoadError::None);
    return sample;
}

std::shared_ptr<Sample> SampleCache::get(const std::string& path, SampleLoadError* error) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        auto it = cache_.find(path);
        if (it != cache_.end()) {
            if (auto cached = it->second.lock()) {
                if (error != nullptr) *error = SampleLoadError::None;
                return cached;
            }
        }
    }
    auto sample = loadSampleFile(path, error);
    if (sample != nullptr) {
        std::lock_guard<std::mutex> lock(mutex_);
        cache_[path] = sample;
    }
    return sample;
}

void SampleCache::purgeUnused() {
    std::lock_guard<std::mutex> lock(mutex_);
    for (auto it = cache_.begin(); it != cache_.end();) {
        if (it->second.expired()) {
            it = cache_.erase(it);
        } else {
            ++it;
        }
    }
}

} // namespace h2
