// Hydrogenoid audio engine — platform audio output.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#pragma once

#include <memory>
#include <string>

namespace h2 {

class Engine;

class AudioDevice {
public:
    virtual ~AudioDevice() = default;
    virtual bool start() = 0;
    virtual void stop() = 0;
    virtual bool isRunning() const = 0;
    virtual int bufferFrames() const = 0;
    virtual std::string description() const = 0;
    // Buffer underruns ("xruns") since the stream was opened; -1 if unknown.
    virtual int xrunCount() const { return -1; }
};

// Oboe (AAudio/OpenSL ES) on Android, miniaudio (WASAPI, PulseAudio, ALSA,
// JACK, CoreAudio...) on desktops. bufferFrames is a hint (0 = default).
std::unique_ptr<AudioDevice> createAudioDevice(Engine* engine, int bufferFrames);

} // namespace h2
