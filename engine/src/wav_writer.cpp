// Hydrogenoid audio engine — streaming WAV writer.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#include "wav_writer.h"

#include <cstring>

#ifdef _WIN32
#include <windows.h>
#endif

namespace h2 {
namespace {

FILE* openUtf8Write(const std::string& path) {
#ifdef _WIN32
    const int len = MultiByteToWideChar(CP_UTF8, 0, path.c_str(), -1, nullptr, 0);
    if (len <= 0) return nullptr;
    std::wstring wide(static_cast<size_t>(len), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, path.c_str(), -1, &wide[0], len);
    return _wfopen(wide.c_str(), L"wb");
#else
    return std::fopen(path.c_str(), "wb");
#endif
}

void put16(unsigned char* p, uint32_t v) {
    p[0] = static_cast<unsigned char>(v);
    p[1] = static_cast<unsigned char>(v >> 8);
}
void put32(unsigned char* p, uint32_t v) {
    p[0] = static_cast<unsigned char>(v);
    p[1] = static_cast<unsigned char>(v >> 8);
    p[2] = static_cast<unsigned char>(v >> 16);
    p[3] = static_cast<unsigned char>(v >> 24);
}

} // namespace

bool WavWriter::open(const std::string& path, int sampleRate, int bitDepth) {
    close();
    if (bitDepth != 16 && bitDepth != 24 && bitDepth != 32) return false;
    file_ = openUtf8Write(path);
    if (file_ == nullptr) return false;
    sampleRate_ = sampleRate;
    bitDepth_ = bitDepth;
    frames_ = 0;
    failed_ = false;
    writeHeader();
    return !failed_;
}

void WavWriter::writeHeader() {
    // RIFF header with a WAVE_FORMAT_PCM (16/24) or IEEE_FLOAT (32) fmt chunk;
    // sizes are patched in close().
    unsigned char h[44];
    const uint32_t bytesPerSample = static_cast<uint32_t>(bitDepth_ / 8);
    const uint32_t blockAlign = 2 * bytesPerSample;
    const uint64_t dataBytes = static_cast<uint64_t>(frames_) * blockAlign;
    const uint32_t data32 = dataBytes > 0xFFFFFFF0ull ? 0xFFFFFFF0u : static_cast<uint32_t>(dataBytes);
    std::memcpy(h, "RIFF", 4);
    put32(h + 4, 36 + data32);
    std::memcpy(h + 8, "WAVE", 4);
    std::memcpy(h + 12, "fmt ", 4);
    put32(h + 16, 16);
    put16(h + 20, bitDepth_ == 32 ? 3 : 1);
    put16(h + 22, 2);
    put32(h + 24, static_cast<uint32_t>(sampleRate_));
    put32(h + 28, static_cast<uint32_t>(sampleRate_) * blockAlign);
    put16(h + 32, blockAlign);
    put16(h + 34, static_cast<uint32_t>(bitDepth_));
    std::memcpy(h + 36, "data", 4);
    put32(h + 40, data32);
    if (std::fwrite(h, 1, sizeof(h), file_) != sizeof(h)) failed_ = true;
}

bool WavWriter::write(const float* left, const float* right, int frames) {
    if (file_ == nullptr || failed_) return false;
    const int bytesPerSample = bitDepth_ / 8;
    scratch_.resize(static_cast<size_t>(frames) * 2 * bytesPerSample);
    unsigned char* out = scratch_.data();
    for (int i = 0; i < frames; ++i) {
        const float ch[2] = {left[i], right[i]};
        for (float s : ch) {
            if (bitDepth_ == 32) {
                float v = s;
                std::memcpy(out, &v, 4);
                out += 4;
                continue;
            }
            const float scale = bitDepth_ == 16 ? 32767.0f : 8388607.0f;
            // TPDF dither of +-1 LSB.
            const float dither = (dither_.uniform() - dither_.uniform());
            float v = clampv(s, -1.0f, 1.0f) * scale + dither;
            v = clampv(v, -scale - 1.0f, scale);
            const int32_t q = static_cast<int32_t>(std::lrint(v));
            out[0] = static_cast<unsigned char>(q);
            out[1] = static_cast<unsigned char>(q >> 8);
            if (bitDepth_ == 24) out[2] = static_cast<unsigned char>(q >> 16);
            out += bytesPerSample;
        }
    }
    if (std::fwrite(scratch_.data(), 1, scratch_.size(), file_) != scratch_.size()) {
        failed_ = true;
        return false;
    }
    frames_ += frames;
    return true;
}

bool writeTextFile(const std::string& path, const std::string& text) {
    FILE* f = openUtf8Write(path);
    if (f == nullptr) return false;
    const bool ok = std::fwrite(text.data(), 1, text.size(), f) == text.size();
    return std::fclose(f) == 0 && ok;
}

bool WavWriter::close() {
    if (file_ == nullptr) return !failed_;
    if (!failed_) {
        std::fseek(file_, 0, SEEK_SET);
        writeHeader();
    }
    const bool ok = std::fclose(file_) == 0 && !failed_;
    file_ = nullptr;
    return ok;
}

} // namespace h2
