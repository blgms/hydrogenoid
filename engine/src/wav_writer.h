// Hydrogenoid audio engine — streaming stereo WAV writer (16/24-bit PCM with
// TPDF dither, or 32-bit float). Produces files every multitrack recorder and
// DAW can import.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#pragma once

#include <cstdio>
#include <string>
#include <vector>

#include "common.h"

namespace h2 {

class WavWriter {
public:
    ~WavWriter() { close(); }

    // bitDepth: 16, 24 or 32 (float).
    bool open(const std::string& path, int sampleRate, int bitDepth);
    bool write(const float* left, const float* right, int frames);
    bool close();
    bool isOpen() const { return file_ != nullptr; }
    long long framesWritten() const { return frames_; }

private:
    void writeHeader();

    FILE* file_ = nullptr;
    int sampleRate_ = 48000;
    int bitDepth_ = 24;
    long long frames_ = 0;
    std::vector<unsigned char> scratch_;
    Random dither_{0x1234567ull};
    bool failed_ = false;
};

// Writes a small text file (UTF-8 path, also on Windows).
bool writeTextFile(const std::string& path, const std::string& text);

} // namespace h2
