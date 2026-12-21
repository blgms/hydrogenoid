#include <jni.h>
#include <oboe/Oboe.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

namespace {

constexpr int kMaxInstruments = 32;
constexpr int kMaxLayersPerInstrument = 8;
constexpr int kMaxVoices = 24;

struct Layer {
    std::vector<float> samples;
    float minVelocity = 0.0f;
    float maxVelocity = 1.0f;
    float gain = 1.0f;
    bool loaded = false;
};

struct Instrument {
    Layer layers[kMaxLayersPerInstrument];
    int layerCount = 0;
    float volume = 1.0f;
    float panL = 1.0f;
    float panR = 1.0f;
    float gain = 1.0f;
    bool muted = false;
    bool soloed = false;
    bool applyVelocity = true;
};

struct Voice {
    const float* data = nullptr;
    int32_t frameCount = 0;
    float position = 0.0f;
    float leftGain = 0.0f;
    float rightGain = 0.0f;
    bool active = false;
    int instrumentId = -1; // instrument d'origine, pour le rechargement de kits
};

constexpr int kMaxSteps = 256;

// Une étape du séquenceur : au plus une note par instrument.
struct Step {
    int count = 0;
    int instruments[kMaxInstruments];
    float velocities[kMaxInstruments];
};

struct SongSegment {
    Step steps[kMaxSteps];
    int totalSteps = 0;
    int repetitions = 1;
    int numerator = 4;
    int denominator = 4;
};

constexpr int kMaxSongSegments = 128;

// Lecteur WAV minimal : PCM 16/24/32 bits et float 32 bits, mono ou stéréo
// (downmix en mono), ré-échantillonné linéairement vers le taux du flux.
class WavLoader {
public:
    static bool load(const char* path, int32_t targetRate, std::vector<float>& out) {
        FILE* file = fopen(path, "rb");
        if (file == nullptr) return false;

        auto readU32 = [&](uint32_t& value) {
            unsigned char b[4];
            if (fread(b, 1, 4, file) != 4) return false;
            value = b[0] | (b[1] << 8) | (b[2] << 16) | (uint32_t(b[3]) << 24);
            return true;
        };
        auto readU16 = [&](uint16_t& value) {
            unsigned char b[2];
            if (fread(b, 1, 2, file) != 2) return false;
            value = b[0] | (b[1] << 8);
            return true;
        };

        char riff[4];
        uint32_t riffSize;
        char wave[4];
        if (fread(riff, 1, 4, file) != 4 || memcmp(riff, "RIFF", 4) != 0 ||
            !readU32(riffSize) ||
            fread(wave, 1, 4, file) != 4 || memcmp(wave, "WAVE", 4) != 0) {
            fclose(file);
            return false;
        }

        uint16_t format = 0, channels = 0, bitsPerSample = 0;
        uint32_t sampleRate = 0;
        bool haveFmt = false;
        std::vector<unsigned char> rawData;

        while (true) {
            char chunkId[4];
            if (fread(chunkId, 1, 4, file) != 4) break;
            uint32_t chunkSize;
            if (!readU32(chunkSize)) break;

            if (memcmp(chunkId, "fmt ", 4) == 0) {
                uint16_t audioFormat;
                uint32_t byteRate;
                uint16_t blockAlign;
                if (!readU16(audioFormat) || !readU16(channels) || !readU32(sampleRate) ||
                    !readU32(byteRate) || !readU16(blockAlign) || !readU16(bitsPerSample)) break;
                format = audioFormat;
                if (format == 0xFFFE && chunkSize >= 40) {
                    // WAVE_FORMAT_EXTENSIBLE : le vrai format est les 2 premiers
                    // octets du SubFormat GUID (offset 24 du chunk).
                    fseek(file, 8, SEEK_CUR); // cbSize, validBits, channelMask
                    uint16_t subFormat;
                    if (!readU16(subFormat)) break;
                    format = subFormat;
                    fseek(file, chunkSize - 26, SEEK_CUR);
                } else if (chunkSize > 16) {
                    fseek(file, chunkSize - 16, SEEK_CUR);
                }
                haveFmt = true;
            } else if (memcmp(chunkId, "data", 4) == 0) {
                rawData.resize(chunkSize);
                if (fread(rawData.data(), 1, chunkSize, file) != chunkSize) break;
            } else {
                fseek(file, chunkSize, SEEK_CUR);
            }
        }
        fclose(file);

        if (!haveFmt || rawData.empty() || channels == 0 || sampleRate == 0) return false;
        if (format != 1 && format != 3) return false; // PCM entier ou float

        const int bytesPerSample = bitsPerSample / 8;
        if (bytesPerSample == 0) return false;
        const int32_t frameCount = rawData.size() / (bytesPerSample * channels);
        if (frameCount <= 0) return false;

        std::vector<float> mono(frameCount);
        for (int32_t i = 0; i < frameCount; i++) {
            float sum = 0.0f;
            for (int c = 0; c < channels; c++) {
                const unsigned char* p = rawData.data() + (i * channels + c) * bytesPerSample;
                float s = 0.0f;
                if (format == 3 && bitsPerSample == 32) {
                    float f;
                    memcpy(&f, p, 4);
                    s = f;
                } else if (bitsPerSample == 16) {
                    int16_t v = p[0] | (p[1] << 8);
                    s = v / 32768.0f;
                } else if (bitsPerSample == 24) {
                    int32_t v = p[0] | (p[1] << 8) | (p[2] << 16);
                    if (v & 0x800000) v |= ~0xFFFFFF;
                    s = v / 8388608.0f;
                } else if (bitsPerSample == 32) {
                    int32_t v;
                    memcpy(&v, p, 4);
                    s = v / 2147483648.0f;
                } else {
                    return false;
                }
                sum += s;
            }
            mono[i] = sum / channels;
        }

        if (sampleRate == (uint32_t) targetRate) {
            out = std::move(mono);
            return true;
        }

        // Ré-échantillonnage linéaire vers le taux du flux audio.
        const int32_t outCount = (int32_t)((int64_t) frameCount * targetRate / sampleRate);
        out.resize(outCount);
        for (int32_t i = 0; i < outCount; i++) {
            const float srcPos = (float)((double) i * sampleRate / targetRate);
            const int32_t i0 = (int32_t) srcPos;
            const int32_t i1 = std::min(i0 + 1, frameCount - 1);
            const float frac = srcPos - i0;
            out[i] = mono[i0] * (1.0f - frac) + mono[i1] * frac;
        }
        return true;
    }
};

class Engine : public oboe::AudioStreamCallback {
public:
    explicit Engine(int32_t sampleRate) : sampleRate_(sampleRate) {
        stepFrames_ = computeStepFrames(bpm_);
        clickAccent_ = synthesizeClick(2000.0f, 0.030f, 0.9f);
        clickNormal_ = synthesizeClick(1200.0f, 0.020f, 0.6f);
    }

    // Clic de métronome : sinusoïde à décroissance exponentielle, généré une
    // fois pour toutes (aucun sample à charger depuis un fichier).
    std::vector<float> synthesizeClick(float frequency, float durationSeconds,
                                       float amplitude) const {
        constexpr float kPi = 3.14159265358979f;
        const int32_t n = (int32_t) (sampleRate_ * durationSeconds);
        std::vector<float> out(n);
        for (int32_t i = 0; i < n; i++) {
            const float t = (float) i / (float) sampleRate_;
            out[i] = amplitude * std::sin(2.0f * kPi * frequency * t) * std::exp(-t * 90.0f);
        }
        return out;
    }

    void startClickLocked(bool accent) {
        const std::vector<float>& click = accent ? clickAccent_ : clickNormal_;
        metroData_ = click.data();
        metroFrameCount_ = (int32_t) click.size();
        metroPosition_ = 0.0f;
    }

    ~Engine() override { stop(); }

    float computeStepFrames(float bpm) const {
        // Une étape = une double-croche (un quarter / 4).
        return sampleRate_ * 60.0f / (bpm * 4.0f);
    }

    void setMetronomeSignatureLocked(int numerator, int denominator) {
        const int beatSteps = denominator > 0 ? 16 / denominator : 4;
        metronomeBeatSteps_ = std::max(1, beatSteps);
        metronomeMeasureSteps_ = std::max(1, numerator) * metronomeBeatSteps_;
    }

    bool loadSongSegmentLocked(int index) {
        if (index < 0 || index >= (int) songSegments_.size() ||
            songSegments_[index].totalSteps <= 0) return false;
        const SongSegment& segment = songSegments_[index];
        memcpy(steps_, segment.steps, sizeof(steps_));
        totalSteps_ = segment.totalSteps;
        songSegmentIndex_ = index;
        songRepetitionIndex_ = 0;
        currentStep_ = 0;
        currentStepUi_ = -1;
        setMetronomeSignatureLocked(segment.numerator, segment.denominator);
        return true;
    }

    void advanceSongLocked() {
        if (songSegments_.empty()) {
            playing_ = false;
            paused_ = false;
            songEnded_ = true;
            currentStepUi_ = -1;
            metroData_ = nullptr;
            return;
        }
        const SongSegment& segment = songSegments_[songSegmentIndex_];
        if (songRepetitionIndex_ + 1 < segment.repetitions) {
            songRepetitionIndex_++;
            currentStep_ = 0;
            currentStepUi_ = -1;
            return;
        }
        if (songSegmentIndex_ + 1 < (int) songSegments_.size()) {
            if (!loadSongSegmentLocked(songSegmentIndex_ + 1)) {
                playing_ = false;
                paused_ = false;
                songEnded_ = true;
                currentStepUi_ = -1;
                metroData_ = nullptr;
            }
            return;
        }
        playing_ = false;
        paused_ = false;
        songEnded_ = true;
        currentStep_ = 0;
        currentStepUi_ = -1;
        framesToNextStep_ = 0.0f;
        metroData_ = nullptr;
    }

    // Déclenche une note ; mutex_ doit être tenu par l'appelant.
    void triggerLocked(int instrumentId, float velocity) {
        if (instrumentId < 0 || instrumentId >= kMaxInstruments) return;
        Instrument& instrument = instruments_[instrumentId];
        if (instrument.muted) return;
        // Dès qu'au moins un instrument est en solo, les autres sont silencieux.
        if (soloCount_ > 0 && !instrument.soloed) return;

        // Couche dont la plage [min, max) contient la vélocité.
        Layer* selected = nullptr;
        for (int i = 0; i < instrument.layerCount; i++) {
            Layer& layer = instrument.layers[i];
            if (!layer.loaded) continue;
            if (velocity >= layer.minVelocity && velocity < layer.maxVelocity) {
                selected = &layer;
                break;
            }
        }
        if (selected == nullptr) {
            // Hors de toutes les plages : couche à la plage la plus proche.
            float bestDistance = 0.0f;
            for (int i = 0; i < instrument.layerCount; i++) {
                Layer& layer = instrument.layers[i];
                if (!layer.loaded) continue;
                const float distance = velocity < layer.minVelocity
                    ? layer.minVelocity - velocity
                    : velocity - layer.maxVelocity;
                if (selected == nullptr || distance < bestDistance) {
                    selected = &layer;
                    bestDistance = distance;
                }
            }
        }
        if (selected == nullptr || selected->samples.empty()) return;

        const float velocityGain = instrument.applyVelocity ? velocity : 1.0f;
        const float baseGain = instrument.volume * instrument.gain * selected->gain * velocityGain;

        Voice& voice = voices_[nextVoice_];
        nextVoice_ = (nextVoice_ + 1) % kMaxVoices;
        voice.data = selected->samples.data();
        voice.frameCount = (int32_t) selected->samples.size();
        voice.position = 0.0f;
        voice.leftGain = baseGain * instrument.panL;
        voice.rightGain = baseGain * instrument.panR;
        voice.active = true;
        voice.instrumentId = instrumentId;
    }

    void fireStepLocked(int step) {
        const Step& s = steps_[step];
        for (int i = 0; i < s.count; i++) {
            triggerLocked(s.instruments[i], s.velocities[i]);
        }
    }

    bool start() {
        oboe::AudioStreamBuilder builder;
        builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(2)
            ->setSampleRate(sampleRate_)
            ->setCallback(this);
        oboe::Result result = builder.openStream(&stream_);
        if (result != oboe::Result::OK) return false;
        result = stream_->requestStart();
        return result == oboe::Result::OK;
    }

    void stop() {
        if (stream_ != nullptr) {
            stream_->requestStop();
            stream_->close();
            stream_ = nullptr;
        }
    }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream*, void* audioData,
                                          int32_t numFrames) override {
        float* output = static_cast<float*>(audioData);
        std::lock_guard<std::mutex> lock(mutex_);

        for (int32_t f = 0; f < numFrames; f++) {
            // Transport : déclenchement des notes à la frame près.
            if (playing_ && totalSteps_ > 0) {
                if (framesToNextStep_ <= 0.0f) {
                    if (metronomeEnabled_ && currentStep_ % metronomeBeatSteps_ == 0) {
                        // Clic calé sur le transport, accentué sur le 1er temps.
                        startClickLocked(currentStep_ % metronomeMeasureSteps_ == 0);
                    }
                    fireStepLocked(currentStep_);
                    currentStepUi_ = currentStep_;
                    currentStep_ = (currentStep_ + 1) % totalSteps_;
                    if (currentStep_ == 0) {
                        if (songMode_) {
                            advanceSongLocked();
                        } else if (hasPendingPattern_) {
                            // Fin de boucle : le pattern en attente devient actif.
                            memcpy(steps_, pendingSteps_, sizeof(steps_));
                            totalSteps_ = pendingTotalSteps_;
                            hasPendingPattern_ = false;
                        }
                    }
                    framesToNextStep_ += stepFrames_;
                }
                framesToNextStep_ -= 1.0f;
            }

            float left = 0.0f;
            float right = 0.0f;
            for (auto& voice : voices_) {
                if (!voice.active) continue;
                if (voice.position >= voice.frameCount) {
                    voice.active = false;
                    continue;
                }
                const float s = voice.data[(int32_t) voice.position];
                left += s * voice.leftGain;
                right += s * voice.rightGain;
                voice.position += 1.0f;
            }
            if (metroData_ != nullptr) {
                if (metroPosition_ >= metroFrameCount_) {
                    metroData_ = nullptr;
                } else {
                    const float s = metroData_[(int32_t) metroPosition_];
                    left += s;
                    right += s;
                    metroPosition_ += 1.0f;
                }
            }
            output[2 * f] = std::tanh(left * masterVolume_);
            output[2 * f + 1] = std::tanh(right * masterVolume_);
            if (monoOutput_) {
                // Bouton S/M de la piste maître : sommation stéréo → mono.
                const float mono = (output[2 * f] + output[2 * f + 1]) * 0.5f;
                output[2 * f] = mono;
                output[2 * f + 1] = mono;
            }
        }
        return oboe::DataCallbackResult::Continue;
    }

    std::mutex mutex_;
    Instrument instruments_[kMaxInstruments];
    Voice voices_[kMaxVoices];
    float masterVolume_ = 1.0f;
    bool monoOutput_ = false;
    int soloCount_ = 0;
    int32_t sampleRate_;
    oboe::AudioStream* stream_ = nullptr;
    int nextVoice_ = 0;

    // Transport du séquenceur (protégé par mutex_).
    Step steps_[kMaxSteps];
    int totalSteps_ = 0;
    // Pattern en attente de bascule, appliqué à la prochaine boucle.
    Step pendingSteps_[kMaxSteps];
    int pendingTotalSteps_ = 0;
    bool hasPendingPattern_ = false;
    bool songMode_ = false;
    std::vector<SongSegment> songSegments_;
    int songSegmentIndex_ = 0;
    int songRepetitionIndex_ = 0;
    bool songEnded_ = false;
    bool playing_ = false;
    bool paused_ = false;
    int currentStep_ = 0;
    int currentStepUi_ = -1;
    float framesToNextStep_ = 0.0f;
    float stepFrames_ = 0.0f;
    float bpm_ = 120.0f;

    // Métronome (protégé par mutex_). Une étape = une double-croche, donc un
    // temps vaut 16/denominator étapes et une mesure numerator × ce nombre.
    bool metronomeEnabled_ = false;
    int metronomeBeatSteps_ = 4;
    int metronomeMeasureSteps_ = 16;
    std::vector<float> clickAccent_;
    std::vector<float> clickNormal_;
    const float* metroData_ = nullptr;
    int32_t metroFrameCount_ = 0;
    float metroPosition_ = 0.0f;
};

Engine* fromHandle(jlong handle) {
    return reinterpret_cast<Engine*>(handle);
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeCreate(JNIEnv*, jclass, jint sampleRate) {
    return reinterpret_cast<jlong>(new Engine(sampleRate));
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    delete fromHandle(handle);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeStart(JNIEnv*, jclass, jlong handle) {
    return fromHandle(handle)->start() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeStop(JNIEnv*, jclass, jlong handle) {
    fromHandle(handle)->stop();
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetMasterVolume(JNIEnv*, jclass, jlong handle,
                                                                 jfloat volume) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->masterVolume_ = volume;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeClearInstrument(JNIEnv*, jclass, jlong handle,
                                                                 jint instrumentId) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (instrumentId < 0 || instrumentId >= kMaxInstruments) return;
    // Les voix de cet instrument pointent vers ses samples : on les éteint
    // AVANT de libérer les buffers, sinon lecture de mémoire libérée.
    for (auto& voice : engine->voices_) {
        if (voice.active && voice.instrumentId == instrumentId) voice.active = false;
    }
    if (engine->instruments_[instrumentId].soloed) engine->soloCount_--;
    engine->instruments_[instrumentId] = Instrument();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeAddLayer(JNIEnv* env, jclass, jlong handle,
                                                          jint instrumentId, jfloat minVelocity,
                                                          jfloat maxVelocity, jfloat gain,
                                                          jstring path) {
    Engine* engine = fromHandle(handle);
    if (instrumentId < 0 || instrumentId >= kMaxInstruments) return JNI_FALSE;

    const char* cPath = env->GetStringUTFChars(path, nullptr);
    std::vector<float> samples;
    const bool ok = cPath != nullptr && WavLoader::load(cPath, engine->sampleRate_, samples);
    if (cPath != nullptr) env->ReleaseStringUTFChars(path, cPath);
    if (!ok) return JNI_FALSE;

    std::lock_guard<std::mutex> lock(engine->mutex_);
    Instrument& instrument = engine->instruments_[instrumentId];
    if (instrument.layerCount >= kMaxLayersPerInstrument) return JNI_FALSE;
    Layer& layer = instrument.layers[instrument.layerCount++];
    layer.samples = std::move(samples);
    layer.minVelocity = minVelocity;
    layer.maxVelocity = maxVelocity;
    layer.gain = gain;
    layer.loaded = true;
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetInstrumentParams(
    JNIEnv*, jclass, jlong handle, jint instrumentId, jfloat volume, jfloat panL, jfloat panR,
    jfloat gain, jboolean muted, jboolean soloed, jboolean applyVelocity) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (instrumentId < 0 || instrumentId >= kMaxInstruments) return;
    Instrument& instrument = engine->instruments_[instrumentId];
    instrument.volume = volume;
    instrument.panL = panL;
    instrument.panR = panR;
    instrument.gain = gain;
    instrument.muted = muted;
    if (instrument.soloed != (bool) soloed) {
        engine->soloCount_ += soloed ? 1 : -1;
        instrument.soloed = soloed;
    }
    instrument.applyVelocity = applyVelocity;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetMonoOutput(JNIEnv*, jclass, jlong handle,
                                                               jboolean mono) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->monoOutput_ = mono;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeTrigger(JNIEnv*, jclass, jlong handle,
                                                         jint instrumentId, jfloat velocity) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->triggerLocked(instrumentId, velocity);
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetTempo(JNIEnv*, jclass, jlong handle,
                                                          jfloat bpm) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->bpm_ = std::min(400.0f, std::max(20.0f, bpm));
    engine->stepFrames_ = engine->computeStepFrames(engine->bpm_);
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeClearPattern(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    for (auto& step : engine->steps_) step.count = 0;
    engine->totalSteps_ = 0;
    engine->currentStep_ = 0;
    engine->currentStepUi_ = -1;
    engine->framesToNextStep_ = 0.0f;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetPatternLength(JNIEnv*, jclass, jlong handle,
                                                                  jint totalSteps) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->totalSteps_ = std::min(kMaxSteps, std::max(0, (int) totalSteps));
    if (engine->currentStep_ >= engine->totalSteps_) engine->currentStep_ = 0;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetStepNote(JNIEnv*, jclass, jlong handle,
                                                             jint step, jint instrumentId,
                                                             jfloat velocity) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (step < 0 || step >= engine->totalSteps_ || step >= kMaxSteps) return;
    if (instrumentId < 0 || instrumentId >= kMaxInstruments) return;
    Step& s = engine->steps_[step];
    int index = -1;
    for (int i = 0; i < s.count; i++) {
        if (s.instruments[i] == instrumentId) { index = i; break; }
    }
    if (velocity <= 0.0f) {
        if (index >= 0) {
            s.instruments[index] = s.instruments[s.count - 1];
            s.velocities[index] = s.velocities[s.count - 1];
            s.count--;
        }
        return;
    }
    if (index >= 0) {
        s.velocities[index] = velocity;
    } else if (s.count < kMaxInstruments) {
        s.instruments[s.count] = instrumentId;
        s.velocities[s.count] = velocity;
        s.count++;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeClearPendingPattern(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    for (auto& step : engine->pendingSteps_) step.count = 0;
    engine->pendingTotalSteps_ = 0;
    engine->hasPendingPattern_ = false;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetPendingPatternLength(JNIEnv*, jclass, jlong handle,
                                                                         jint totalSteps) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->pendingTotalSteps_ = std::min(kMaxSteps, std::max(0, (int) totalSteps));
    engine->hasPendingPattern_ = false;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetPendingStepNote(JNIEnv*, jclass, jlong handle,
                                                                    jint step, jint instrumentId,
                                                                    jfloat velocity) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (step < 0 || step >= engine->pendingTotalSteps_ || step >= kMaxSteps) return;
    if (instrumentId < 0 || instrumentId >= kMaxInstruments) return;
    Step& s = engine->pendingSteps_[step];
    int index = -1;
    for (int i = 0; i < s.count; i++) {
        if (s.instruments[i] == instrumentId) { index = i; break; }
    }
    if (velocity <= 0.0f) {
        if (index >= 0) {
            s.instruments[index] = s.instruments[s.count - 1];
            s.velocities[index] = s.velocities[s.count - 1];
            s.count--;
        }
        return;
    }
    if (index >= 0) {
        s.velocities[index] = velocity;
    } else if (s.count < kMaxInstruments) {
        s.instruments[s.count] = instrumentId;
        s.velocities[s.count] = velocity;
        s.count++;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeCommitPendingPattern(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (engine->pendingTotalSteps_ > 0) engine->hasPendingPattern_ = true;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeCancelPendingPattern(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->hasPendingPattern_ = false;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeHasPendingPattern(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    return engine->hasPendingPattern_ ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetSongMode(JNIEnv*, jclass, jlong handle,
                                                             jboolean enabled) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->songMode_ = enabled == JNI_TRUE;
    engine->hasPendingPattern_ = false;
    engine->songSegmentIndex_ = 0;
    engine->songRepetitionIndex_ = 0;
    engine->songEnded_ = false;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeClearSong(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->songSegments_.clear();
    engine->songSegmentIndex_ = 0;
    engine->songRepetitionIndex_ = 0;
    engine->songEnded_ = false;
    if (engine->songMode_) {
        engine->playing_ = false;
        engine->paused_ = false;
        engine->metroData_ = nullptr;
        engine->totalSteps_ = 0;
        engine->currentStep_ = 0;
        engine->currentStepUi_ = -1;
        engine->framesToNextStep_ = 0.0f;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetSongSegmentCount(JNIEnv*, jclass, jlong handle,
                                                                     jint count) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    const int safeCount = std::min(kMaxSongSegments, std::max(0, (int) count));
    engine->songSegments_.resize(safeCount);
    engine->songSegmentIndex_ = 0;
    engine->songRepetitionIndex_ = 0;
    engine->songEnded_ = false;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetSongSegmentInfo(
    JNIEnv*, jclass, jlong handle, jint segmentIndex, jint repetitions, jint totalSteps,
    jint numerator, jint denominator) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (segmentIndex < 0 || segmentIndex >= (int) engine->songSegments_.size()) return;
    SongSegment& segment = engine->songSegments_[segmentIndex];
    for (auto& step : segment.steps) step.count = 0;
    segment.repetitions = std::min(16, std::max(1, (int) repetitions));
    segment.totalSteps = std::min(kMaxSteps, std::max(0, (int) totalSteps));
    segment.numerator = std::max(1, (int) numerator);
    segment.denominator = (denominator == 4 || denominator == 8 || denominator == 16)
        ? (int) denominator : 4;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetSongStepNote(
    JNIEnv*, jclass, jlong handle, jint segmentIndex, jint step, jint instrumentId,
    jfloat velocity) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (segmentIndex < 0 || segmentIndex >= (int) engine->songSegments_.size()) return;
    SongSegment& segment = engine->songSegments_[segmentIndex];
    if (step < 0 || step >= segment.totalSteps || step >= kMaxSteps) return;
    if (instrumentId < 0 || instrumentId >= kMaxInstruments) return;
    Step& s = segment.steps[step];
    int index = -1;
    for (int i = 0; i < s.count; i++) {
        if (s.instruments[i] == instrumentId) { index = i; break; }
    }
    if (velocity <= 0.0f) {
        if (index >= 0) {
            s.instruments[index] = s.instruments[s.count - 1];
            s.velocities[index] = s.velocities[s.count - 1];
            s.count--;
        }
        return;
    }
    if (index >= 0) {
        s.velocities[index] = velocity;
    } else if (s.count < kMaxInstruments) {
        s.instruments[s.count] = instrumentId;
        s.velocities[s.count] = velocity;
        s.count++;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeGetSongSegmentIndex(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (!engine->songMode_ || engine->songEnded_ || engine->songSegments_.empty() ||
        (!engine->playing_ && !engine->paused_)) return -1;
    return engine->songSegmentIndex_;
}

extern "C" JNIEXPORT jint JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeGetSongRepetitionIndex(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (!engine->songMode_ || engine->songEnded_ || engine->songSegments_.empty() ||
        (!engine->playing_ && !engine->paused_)) return -1;
    return engine->songRepetitionIndex_;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetMetronome(JNIEnv*, jclass, jlong handle,
                                                              jboolean enabled) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->metronomeEnabled_ = enabled == JNI_TRUE;
    if (!engine->metronomeEnabled_) engine->metroData_ = nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeSetMetronomeSignature(JNIEnv*, jclass, jlong handle,
                                                                       jint numerator,
                                                                       jint denominator) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->setMetronomeSignatureLocked((int) numerator, (int) denominator);
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeStartSequencer(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (engine->songMode_) {
        if (engine->songSegments_.empty()) return;
        if (!engine->paused_) {
            engine->songEnded_ = false;
            if (!engine->loadSongSegmentLocked(0)) return;
            engine->framesToNextStep_ = 0.0f;
        }
        engine->playing_ = true;
        engine->paused_ = false;
        return;
    }
    if (engine->totalSteps_ <= 0) return;
    if (!engine->paused_) {
        // Démarrage depuis l'arrêt : on repart du début.
        engine->currentStep_ = 0;
        engine->currentStepUi_ = -1;
        engine->framesToNextStep_ = 0.0f;
    }
    // Sinon reprise de pause : on conserve la position.
    engine->playing_ = true;
    engine->paused_ = false;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativePauseSequencer(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (!engine->playing_) return;
    engine->playing_ = false;
    engine->paused_ = true;
    engine->metroData_ = nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeStopSequencer(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    engine->playing_ = false;
    engine->paused_ = false;
    engine->metroData_ = nullptr;
    engine->hasPendingPattern_ = false;
    engine->songSegmentIndex_ = 0;
    engine->songRepetitionIndex_ = 0;
    engine->songEnded_ = false;
    engine->currentStep_ = 0;
    engine->currentStepUi_ = -1;
    engine->framesToNextStep_ = 0.0f;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeIsSequencerPlaying(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    return engine->playing_ ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeGetCurrentStep(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    return (engine->playing_ || engine->paused_) ? engine->currentStepUi_ : -1;
}

extern "C" JNIEXPORT jfloat JNICALL
Java_org_hydrogenoid_app_audio_AudioEngine_nativeGetTransportPosition(JNIEnv*, jclass, jlong handle) {
    Engine* engine = fromHandle(handle);
    std::lock_guard<std::mutex> lock(engine->mutex_);
    if (!engine->playing_ || engine->totalSteps_ <= 0 || engine->stepFrames_ <= 0.0f) {
        return -1.0f;
    }
    // Position en étapes (flottant) : étape écoulée + fraction dans l'étape.
    float fraction = (engine->stepFrames_ - engine->framesToNextStep_) / engine->stepFrames_;
    fraction = std::min(1.0f, std::max(0.0f, fraction));
    const int step = engine->currentStepUi_ >= 0 ? engine->currentStepUi_ : 0;
    return step + fraction;
}
