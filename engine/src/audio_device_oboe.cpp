// Hydrogenoid audio engine — Android output through Oboe (AAudio / OpenSL ES).
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#include <android/log.h>
#include <oboe/Oboe.h>

#include <atomic>
#include <chrono>
#include <mutex>
#include <thread>

#include "audio_device.h"
#include "engine.h"

namespace h2 {
namespace {

constexpr const char* kTag = "h2engine";

class OboeDevice : public AudioDevice,
                   public oboe::AudioStreamDataCallback,
                   public oboe::AudioStreamErrorCallback {
public:
    OboeDevice(Engine* engine, int bufferFrames) : engine_(engine), requestedBuffer_(bufferFrames) {}

    ~OboeDevice() override { stop(); }

    bool start() override {
        std::lock_guard<std::mutex> lock(mutex_);
        wanted_ = true;
        return openAndStart();
    }

    void stop() override {
        std::thread restart;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            wanted_ = false;
            closeStream();
            restart = std::move(restartThread_);
        }
        if (restart.joinable()) restart.join();
    }

    bool isRunning() const override { return running_.load(); }

    int bufferFrames() const override { return bufferFrames_.load(); }

    std::string description() const override {
        std::lock_guard<std::mutex> lock(mutex_);
        if (stream_ == nullptr) return "Oboe (arrêté)";
        std::string api = stream_->getAudioApi() == oboe::AudioApi::AAudio ? "AAudio" : "OpenSL ES";
        std::string sharing = stream_->getSharingMode() == oboe::SharingMode::Exclusive ? "exclusif" : "partagé";
        return "Oboe " + api + " " + sharing + ", " + std::to_string(stream_->getSampleRate()) + " Hz, tampon " +
               std::to_string(stream_->getBufferSizeInFrames()) + " trames";
    }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override {
        const auto t0 = std::chrono::steady_clock::now();
        engine_->process(static_cast<float*>(audioData), numFrames);
        const auto t1 = std::chrono::steady_clock::now();
        const double used = std::chrono::duration<double>(t1 - t0).count();
        const double available = static_cast<double>(numFrames) / std::max(1, stream->getSampleRate());
        engine_->setCpuLoad(static_cast<float>(used / available));
        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream*, oboe::Result error) override {
        running_.store(false);
        __android_log_print(ANDROID_LOG_WARN, kTag, "stream closed: %s", oboe::convertToText(error));
        // Headphones/USB unplugged: reopen on the new default device.
        std::thread previous;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (!wanted_) return;
            previous = std::move(restartThread_);
        }
        if (previous.joinable()) previous.join();
        std::lock_guard<std::mutex> lock(mutex_);
        if (!wanted_) return;
        restartThread_ = std::thread([this] {
            std::this_thread::sleep_for(std::chrono::milliseconds(150));
            std::lock_guard<std::mutex> guard(mutex_);
            if (wanted_) openAndStart();
        });
    }

private:
    bool openAndStart() {
        closeStream();
        oboe::AudioStreamBuilder builder;
        builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Exclusive)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setSampleRate(engine_->sampleRate())
            ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
            ->setUsage(oboe::Usage::Media)
            ->setContentType(oboe::ContentType::Music)
            ->setDataCallback(this)
            ->setErrorCallback(this);
        oboe::Result result = builder.openStream(stream_);
        if (result != oboe::Result::OK) {
            builder.setSharingMode(oboe::SharingMode::Shared);
            result = builder.openStream(stream_);
        }
        if (result != oboe::Result::OK) {
            __android_log_print(ANDROID_LOG_ERROR, kTag, "openStream failed: %s", oboe::convertToText(result));
            stream_.reset();
            return false;
        }
        const int burst = stream_->getFramesPerBurst();
        const int wantedBuffer = requestedBuffer_ > 0 ? requestedBuffer_ : burst * 2;
        stream_->setBufferSizeInFrames(std::max(burst, wantedBuffer));
        bufferFrames_.store(stream_->getBufferSizeInFrames());
        result = stream_->requestStart();
        if (result != oboe::Result::OK) {
            __android_log_print(ANDROID_LOG_ERROR, kTag, "requestStart failed: %s", oboe::convertToText(result));
            closeStream();
            return false;
        }
        running_.store(true);
        return true;
    }

    void closeStream() {
        if (stream_ != nullptr) {
            stream_->stop();
            stream_->close();
            stream_.reset();
        }
        running_.store(false);
    }

    Engine* engine_;
    int requestedBuffer_;
    mutable std::mutex mutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    std::atomic<bool> running_{false};
    std::atomic<int> bufferFrames_{0};
    bool wanted_ = false;
    std::thread restartThread_;
};

} // namespace

std::unique_ptr<AudioDevice> createAudioDevice(Engine* engine, int bufferFrames) {
    return std::make_unique<OboeDevice>(engine, bufferFrames);
}

} // namespace h2
