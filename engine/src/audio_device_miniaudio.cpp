// Hydrogenoid audio engine — desktop output through miniaudio
// (WASAPI on Windows; PulseAudio/PipeWire, ALSA or JACK on Linux; CoreAudio).
// Backends are loaded at run time: no development package is needed.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#define MINIAUDIO_IMPLEMENTATION
#define MA_NO_DECODING
#define MA_NO_ENCODING
#define MA_NO_GENERATION
#define MA_NO_RESOURCE_MANAGER
#define MA_NO_NODE_GRAPH
#define MA_NO_ENGINE
#include "../third_party/miniaudio.h"

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <mutex>
#include <thread>

#include "audio_device.h"
#include "engine.h"
#include "log.h"

namespace h2 {
namespace {

class MiniaudioDevice : public AudioDevice {
public:
    MiniaudioDevice(Engine* engine, int bufferFrames) : engine_(engine), requestedBuffer_(bufferFrames) {}

    ~MiniaudioDevice() override {
        stop();
        std::lock_guard<std::mutex> lock(mutex_);
        if (contextReady_) ma_context_uninit(&context_);
    }

    bool start() override {
        std::lock_guard<std::mutex> lock(mutex_);
        if (!playing()) stopLocked();
        if (!startLocked()) return false;
        if (!watcher_.joinable()) watcher_ = std::thread([this, watch = watch_] { watchOutput(watch); });
        return true;
    }

    void stop() override {
        std::thread watcher;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            ++watch_;
            watcher = std::move(watcher_);
            stopLocked();
        }
        wake_.notify_all();
        if (watcher.joinable()) watcher.join();
    }

    bool isRunning() const override {
        std::lock_guard<std::mutex> lock(mutex_);
        return playing();
    }

    int bufferFrames() const override {
        std::lock_guard<std::mutex> lock(mutex_);
        return initialized_ ? static_cast<int>(device_.playback.internalPeriodSizeInFrames) : 0;
    }

    std::string description() const override {
        std::lock_guard<std::mutex> lock(mutex_);
        if (!initialized_) return "miniaudio (arrêté)";
        std::string backend = ma_get_backend_name(device_.pContext->backend);
        return backend + " — " + std::string(device_.playback.name) + ", " +
               std::to_string(device_.sampleRate) + " Hz, période " +
               std::to_string(device_.playback.internalPeriodSizeInFrames) + " trames";
    }

    AudioDeviceInfo info() const override {
        std::lock_guard<std::mutex> lock(mutex_);
        AudioDeviceInfo i;
        if (!initialized_) return i;
        i.sampleRate = static_cast<int>(device_.sampleRate);
        i.framesPerBurst = static_cast<int>(device_.playback.internalPeriodSizeInFrames);
        i.bufferFrames = static_cast<int>(device_.playback.internalPeriodSizeInFrames * device_.playback.internalPeriods);
        i.capacityFrames = i.bufferFrames;
        i.latencyMs = 1000.0 * i.bufferFrames / std::max<ma_uint32>(1, device_.sampleRate);
        return i;
    }

    // Sur PC, changer la période demande de rouvrir la sortie (quelques millisecondes de silence).
    bool setBufferFrames(int frames) override {
        std::lock_guard<std::mutex> lock(mutex_);
        requestedBuffer_ = std::max(0, frames);
        if (!watcher_.joinable()) return true;   // appliqué à l'ouverture
        stopLocked();
        return startLocked();
    }

    std::vector<std::string> outputDevices() override {
        std::lock_guard<std::mutex> lock(mutex_);
        std::vector<std::string> names;
        if (!ensureContext()) return names;
        ma_device_info* infos = nullptr;
        ma_uint32 count = 0;
        if (ma_context_get_devices(&context_, &infos, &count, nullptr, nullptr) != MA_SUCCESS) return names;
        for (ma_uint32 k = 0; k < count; ++k) names.emplace_back(infos[k].name);
        return names;
    }

    bool setOutputDevice(const std::string& name) override {
        std::lock_guard<std::mutex> lock(mutex_);
        deviceName_ = name;
        if (!watcher_.joinable()) return true;
        stopLocked();
        return startLocked() && !(substitute_ && plugged_);   // branchée mais refusée : l'appli le dit
    }

private:
    bool ensureContext() {
        if (contextReady_) return true;
        // Ensuite, toujours le même système : le serveur de son arrêté, miniaudio prendrait sinon la carte elle-même (ALSA).
        if (ma_context_init(backendKnown_ ? &backend_ : nullptr, backendKnown_ ? 1 : 0, nullptr, &context_) != MA_SUCCESS) return false;
        backend_ = context_.backend;
        contextReady_ = backendKnown_ = true;
        return true;
    }

    bool playing() const { return initialized_ && !killed_.load() && ma_device_is_started(&device_); }

    // La sortie choisie, par son nom dans la liste du système ; false si elle n'est pas branchée.
    bool findChosen(ma_device_id& id) {
        ma_device_info* infos = nullptr;
        ma_uint32 count = 0;
        if (ma_context_get_devices(&context_, &infos, &count, nullptr, nullptr) != MA_SUCCESS) return false;
        for (ma_uint32 k = 0; k < count; ++k) {
            if (deviceName_ != infos[k].name) continue;
            id = infos[k].id;
            return true;
        }
        return false;
    }

    ma_result openLocked(const ma_device_config& config) {
        killed_.store(false);
        ma_result result = ma_device_init(&context_, &config, &device_);
        if (result != MA_SUCCESS) return result;
        watchStream();
        result = ma_device_start(&device_);
        if (result != MA_SUCCESS) ma_device_uninit(&device_);
        return result;
    }

    // [again] : nouvel essai après une perte ; les échecs, déjà dits, ne sont pas répétés dans le journal.
    bool startLocked(bool again = false) {
        if (initialized_) return true;
        if (!ensureContext()) {
            if (!again) H2_LOGE("audio", "Aucun système audio utilisable (miniaudio)");
            return false;
        }
        ma_device_config config = ma_device_config_init(ma_device_type_playback);
        config.playback.format = ma_format_f32;
        config.playback.channels = 2;
        config.sampleRate = static_cast<ma_uint32>(engine_->sampleRate());
        config.periodSizeInFrames = static_cast<ma_uint32>(requestedBuffer_ > 0 ? requestedBuffer_ : 256);
        config.performanceProfile = ma_performance_profile_low_latency;
        config.noPreSilencedOutputBuffer = MA_TRUE;   // the engine writes every frame
        config.dataCallback = &MiniaudioDevice::callback;
        config.notificationCallback = &MiniaudioDevice::notification;
        config.pUserData = this;
        // Périphérique choisi par son nom ; celui par défaut s'il n'est pas branché, ou s'il refuse de s'ouvrir.
        ma_device_id chosen;
        plugged_ = !deviceName_.empty() && findChosen(chosen);
        substitute_ = !deviceName_.empty() && !plugged_;
        if (substitute_ && !again) H2_LOGW("audio", "Sortie « %s » introuvable : sortie par défaut", deviceName_.c_str());
        ma_result result = MA_ERROR;
        if (plugged_) {
            config.playback.pDeviceID = &chosen;
            result = openLocked(config);
            config.playback.pDeviceID = nullptr;
            substitute_ = result != MA_SUCCESS;
            if (substitute_ && !again) {
                H2_LOGW("audio", "Ouverture de la sortie « %s » impossible : %s (%d) ; sortie par défaut", deviceName_.c_str(),
                        ma_result_description(result), result);
            }
        }
        if (result != MA_SUCCESS) result = openLocked(config);
        if (result != MA_SUCCESS) {
            if (!again) H2_LOGE("audio", "Ouverture de la sortie audio impossible : %s (%d)", ma_result_description(result), result);
            return false;
        }
        initialized_ = true;
        H2_LOGI("audio", "Sortie ouverte : miniaudio %s — %s, %u Hz (interne %u Hz, %s), période %u trames x %u",
                ma_get_backend_name(device_.pContext->backend), device_.playback.name, device_.sampleRate,
                device_.playback.internalSampleRate, ma_get_format_name(device_.playback.internalFormat),
                device_.playback.internalPeriodSizeInFrames, device_.playback.internalPeriods);
        return true;
    }

    void stopLocked() {
        if (!initialized_) return;
        // ma_device_uninit() attend la fin du fil audio sans le réveiller : sur une sortie débranchée, il dort pour toujours
        // (PulseAudio, PipeWire) et l'appli restait figée. ma_device_stop() le réveille, là où la sortie a un tel fil.
        if (context_.callbacks.onDeviceDataLoopWakeup != nullptr) ma_device_stop(&device_);
        ma_device_uninit(&device_);
        initialized_ = false;
    }

    // PulseAudio et PipeWire tuent le flux d'une sortie choisie puis débranchée, et tous les flux quand ils redémarrent.
    // miniaudio ne le voit pas et dit la sortie toujours en marche : on le demande donc à libpulse.
    void watchStream() {
#ifdef MA_HAS_PULSEAUDIO
        if (context_.backend != ma_backend_pulseaudio) return;
        using StateCallback = void (*)(ma_pa_stream*, void*);
        using SetStateCallback = void (*)(ma_pa_stream*, StateCallback, void*);
        const auto set = reinterpret_cast<SetStateCallback>(
            ma_dlsym(ma_context_get_log(&context_), context_.pulse.pulseSO, "pa_stream_set_state_callback"));
        if (set == nullptr) return;
        set(static_cast<ma_pa_stream*>(device_.pulse.pStreamPlayback), [](ma_pa_stream* stream, void* self) {
            auto* me = static_cast<MiniaudioDevice*>(self);
            const auto state = reinterpret_cast<ma_pa_stream_get_state_proc>(me->context_.pulse.pa_stream_get_state);
            if (state(stream) == MA_PA_STREAM_FAILED) me->killed_.store(true);
        }, this);
#endif
    }

    // Deux fois par seconde : une sortie perdue pendant la lecture est rouverte sur celle du système (comme sur Android), puis
    // la sortie choisie est reprise dès qu'elle est rebranchée. Sans aucune sortie, nouvel essai toutes les 2 s.
    void watchOutput(int watch) {
#ifdef MA_WIN32
        ma_context* context = &context_;
        const HRESULT com = ma_CoInitializeEx(context, nullptr, MA_COINIT_VALUE);
#endif
        std::unique_lock<std::mutex> lock(mutex_);
        int looks = 0;
        int silent = 0;   // regards de suite sans sortie en marche
        while (!wake_.wait_for(lock, std::chrono::milliseconds(500), [&] { return watch_ != watch; })) {
            ++looks;
            silent = playing() ? 0 : silent + 1;
            if (silent == 0) {
                if (!substitute_ || looks % 4 != 0) continue;
                ma_device_id id;
                const bool before = plugged_;
                plugged_ = findChosen(id);
                if (before || !plugged_) continue;
                H2_LOGI("audio", "Sortie « %s » rebranchée", deviceName_.c_str());
            } else if (initialized_) {
                // Sortie du système sous Windows : miniaudio change de périphérique tout seul, on lui en laisse le temps (3 s).
                if (!killed_.load() && (deviceName_.empty() || substitute_) && silent < 6) continue;
                H2_LOGW("audio", "Sortie audio perdue (débranchée ?) : réouverture");
            } else if (silent % 4 != 0) {
                continue;
            }
            const bool again = !initialized_;
            stopLocked();
            // PulseAudio : la liste des sorties passe par une autre connexion au serveur, perdue aussi s'il a redémarré.
            if (silent > 0 && contextReady_ && backend_ == ma_backend_pulseaudio) {
                ma_context_uninit(&context_);
                contextReady_ = false;
            }
            if (startLocked(again)) silent = 0;
        }
#ifdef MA_WIN32
        lock.unlock();
        if (SUCCEEDED(com)) ma_CoUninitialize(context);
#endif
    }

    // Rare events (device unplugged, default output changed): not on the audio thread.
    static void notification(const ma_device_notification* n) {
        switch (n->type) {
        case ma_device_notification_type_rerouted:
            H2_LOGW("audio", "Sortie audio redirigée vers un autre périphérique");
            break;
        case ma_device_notification_type_interruption_began:
            H2_LOGW("audio", "Sortie audio interrompue par le système");
            break;
        case ma_device_notification_type_interruption_ended:
            H2_LOGI("audio", "Fin de l'interruption de la sortie audio");
            break;
        case ma_device_notification_type_stopped:
            H2_LOGI("audio", "Sortie audio arrêtée");
            break;
        default:
            break;
        }
    }

    static void callback(ma_device* device, void* output, const void*, ma_uint32 frames) {
        auto* self = static_cast<MiniaudioDevice*>(device->pUserData);
        const auto t0 = std::chrono::steady_clock::now();
        self->engine_->process(static_cast<float*>(output), static_cast<int>(frames));
        const double used = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        const double available = static_cast<double>(frames) / std::max<ma_uint32>(1, device->sampleRate);
        self->engine_->setCpuLoad(static_cast<float>(used / available));
    }

    Engine* engine_;
    int requestedBuffer_;
    std::string deviceName_;
    bool plugged_ = false;               // la sortie choisie était dans la liste au dernier regard
    bool substitute_ = false;            // celle du système la remplace
    mutable std::mutex mutex_;
    ma_context context_{};
    bool contextReady_ = false;
    ma_backend backend_{};
    bool backendKnown_ = false;
    ma_device device_{};
    bool initialized_ = false;
    std::atomic<bool> killed_{false};    // flux tué par le serveur de son
    std::thread watcher_;                // en marche entre start() et stop()
    int watch_ = 0;                      // changé par stop() : fin de ce fil
    std::condition_variable wake_;
};

} // namespace

std::unique_ptr<AudioDevice> createAudioDevice(Engine* engine, int bufferFrames) {
    return std::make_unique<MiniaudioDevice>(engine, bufferFrames);
}

} // namespace h2
