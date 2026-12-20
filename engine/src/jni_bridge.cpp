// Hydrogenoid audio engine — JNI bindings for org.hydrogenoid.core.engine.NativeBridge.
// The same bindings are used by the Android app and by the desktop app.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#include <jni.h>

#include <memory>
#include <string>
#include <vector>

#include "audio_device.h"
#include "engine.h"

using namespace h2;

namespace {

struct Handle {
    std::unique_ptr<Engine> engine;
    std::unique_ptr<AudioDevice> device;
    int bufferFrames = 0;
};

struct KitBuilder {
    std::shared_ptr<Kit> kit = std::make_shared<Kit>();
    SampleCache* cache = nullptr;
};

struct SongBuilder {
    std::shared_ptr<Song> song = std::make_shared<Song>();
};

Handle* H(jlong h) { return reinterpret_cast<Handle*>(h); }

std::string toString(JNIEnv* env, jstring s) {
    if (s == nullptr) return {};
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string out = chars != nullptr ? chars : "";
    if (chars != nullptr) env->ReleaseStringUTFChars(s, chars);
    return out;
}

template <typename T, typename JArray, typename Getter, typename Releaser>
std::vector<T> copyArray(JNIEnv* env, JArray array, Getter get, Releaser release) {
    std::vector<T> out;
    if (array == nullptr) return out;
    const jsize n = env->GetArrayLength(array);
    auto* data = (env->*get)(array, nullptr);
    out.assign(data, data + n);
    (env->*release)(array, data, JNI_ABORT);
    return out;
}

std::vector<jint> ints(JNIEnv* env, jintArray a) {
    return copyArray<jint>(env, a, &JNIEnv::GetIntArrayElements, &JNIEnv::ReleaseIntArrayElements);
}
std::vector<jfloat> floats(JNIEnv* env, jfloatArray a) {
    return copyArray<jfloat>(env, a, &JNIEnv::GetFloatArrayElements, &JNIEnv::ReleaseFloatArrayElements);
}
std::vector<jboolean> bools(JNIEnv* env, jbooleanArray a) {
    return copyArray<jboolean>(env, a, &JNIEnv::GetBooleanArrayElements, &JNIEnv::ReleaseBooleanArrayElements);
}

float at(const std::vector<jfloat>& v, size_t i, float def) { return i < v.size() ? v[i] : def; }
int at(const std::vector<jint>& v, size_t i, int def) { return i < v.size() ? v[i] : def; }

// Layout shared with NativeBridge.kt (InstrumentParams/compressor/reverb packing).
InstrumentParams unpackParams(const std::vector<jint>& iv, const std::vector<jfloat>& fv, size_t io, size_t fo) {
    InstrumentParams p;
    p.applyVelocity = at(iv, io + 0, 1) != 0;
    p.filterActive = at(iv, io + 1, 0) != 0;
    p.muteGroup = at(iv, io + 2, -1);
    p.stopNote = at(iv, io + 3, 0) != 0;
    p.selection = static_cast<SampleSelection>(at(iv, io + 4, 0));
    p.midiNote = at(iv, io + 5, 36);
    p.gain = at(fv, fo + 0, 1.0f);
    p.pitchOffset = at(fv, fo + 1, 0.0f);
    p.randomPitchFactor = at(fv, fo + 2, 0.0f);
    p.filterCutoff = at(fv, fo + 3, 1.0f);
    p.filterResonance = at(fv, fo + 4, 0.0f);
    p.attack = at(fv, fo + 5, 0.0f);
    p.decay = at(fv, fo + 6, 0.0f);
    p.sustain = at(fv, fo + 7, 1.0f);
    p.release = at(fv, fo + 8, 1000.0f);
    return p;
}

CompressorParams unpackCompressor(bool enabled, const std::vector<jfloat>& fv, size_t o) {
    CompressorParams c;
    c.enabled = enabled;
    c.thresholdDb = at(fv, o + 0, -18.0f);
    c.ratio = at(fv, o + 1, 4.0f);
    c.attackMs = at(fv, o + 2, 10.0f);
    c.releaseMs = at(fv, o + 3, 120.0f);
    c.kneeDb = at(fv, o + 4, 6.0f);
    c.makeupDb = at(fv, o + 5, 0.0f);
    return c;
}

ReverbParams unpackReverb(bool enabled, const std::vector<jfloat>& fv, size_t o) {
    ReverbParams r;
    r.enabled = enabled;
    r.roomSize = at(fv, o + 0, 0.5f);
    r.damping = at(fv, o + 1, 0.5f);
    r.wet = at(fv, o + 2, 0.25f);
    r.dry = at(fv, o + 3, 1.0f);
    r.width = at(fv, o + 4, 1.0f);
    r.preDelayMs = at(fv, o + 5, 0.0f);
    return r;
}

} // namespace

#define JNI_FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_org_hydrogenoid_core_engine_NativeBridge_##name

JNI_FN(jint, nVersion)(JNIEnv*, jclass) { return 3; }

JNI_FN(jlong, nCreate)(JNIEnv*, jclass, jint sampleRate, jint bufferFrames) {
    auto* h = new Handle();
    h->engine = std::make_unique<Engine>(sampleRate);
    h->bufferFrames = bufferFrames;
    return reinterpret_cast<jlong>(h);
}

JNI_FN(void, nDestroy)(JNIEnv*, jclass, jlong handle) {
    Handle* h = H(handle);
    if (h == nullptr) return;
    if (h->device) h->device->stop();
    h->device.reset();
    h->engine.reset();
    delete h;
}

JNI_FN(jboolean, nStartAudio)(JNIEnv*, jclass, jlong handle) {
    Handle* h = H(handle);
    if (!h->device) h->device = createAudioDevice(h->engine.get(), h->bufferFrames);
    return h->device->start() ? JNI_TRUE : JNI_FALSE;
}

JNI_FN(void, nStopAudio)(JNIEnv*, jclass, jlong handle) {
    Handle* h = H(handle);
    if (h->device) h->device->stop();
}

JNI_FN(jstring, nAudioDescription)(JNIEnv* env, jclass, jlong handle) {
    Handle* h = H(handle);
    const std::string d = h->device ? h->device->description() : std::string("aucune sortie audio");
    return env->NewStringUTF(d.c_str());
}

JNI_FN(jint, nSampleRate)(JNIEnv*, jclass, jlong handle) { return H(handle)->engine->sampleRate(); }

JNI_FN(jfloat, nCpuLoad)(JNIEnv*, jclass, jlong handle) { return H(handle)->engine->cpuLoad(); }

JNI_FN(void, nCollect)(JNIEnv*, jclass, jlong handle) { H(handle)->engine->collectGarbage(); }

// ---- Kit ------------------------------------------------------------------

JNI_FN(jlong, nKitBegin)(JNIEnv*, jclass, jlong handle) {
    auto* b = new KitBuilder();
    b->cache = &H(handle)->engine->sampleCache();
    return reinterpret_cast<jlong>(b);
}

// ints: [muted, soloed, compEnabled, revEnabled, <6 params ints>]
// floats: [volume, pan, <9 params floats>, <6 compressor>, <6 reverb>]
JNI_FN(jint, nKitAddInstrument)(JNIEnv* env, jclass, jlong builder, jint id, jstring name, jintArray intArgs,
                                jfloatArray floatArgs) {
    auto* b = reinterpret_cast<KitBuilder*>(builder);
    if (static_cast<int>(b->kit->instruments.size()) >= kMaxInstruments) return -1;
    const auto iv = ints(env, intArgs);
    const auto fv = floats(env, floatArgs);
    KitInstrument ki;
    ki.id = id;
    ki.name = toString(env, name);
    ki.mix.muted = at(iv, 0, 0) != 0;
    ki.mix.soloed = at(iv, 1, 0) != 0;
    ki.mix.volume = at(fv, 0, 1.0f);
    ki.mix.pan = at(fv, 1, 0.0f);
    ki.params = unpackParams(iv, fv, 4, 2);
    ki.compressor = unpackCompressor(at(iv, 2, 0) != 0, fv, 11);
    ki.reverb = unpackReverb(at(iv, 3, 0) != 0, fv, 17);
    b->kit->instruments.push_back(std::move(ki));
    return static_cast<jint>(b->kit->instruments.size() - 1);
}

// Returns 0 when the sample is loaded, else a SampleLoadError code. The layer is
// kept (silent) even when the sample is missing, as Hydrogen does.
JNI_FN(jint, nKitAddLayer)(JNIEnv* env, jclass, jlong builder, jint instrument, jint component,
                           jfloat componentGain, jfloat minVelocity, jfloat maxVelocity, jfloat gain, jfloat pitch,
                           jstring path) {
    auto* b = reinterpret_cast<KitBuilder*>(builder);
    if (instrument < 0 || instrument >= static_cast<int>(b->kit->instruments.size())) return -1;
    if (component < 0 || component >= kMaxComponents) return -1;
    KitInstrument& ki = b->kit->instruments[instrument];
    while (static_cast<int>(ki.components.size()) <= component) ki.components.emplace_back();
    Component& comp = ki.components[component];
    comp.gain = componentGain;
    if (static_cast<int>(comp.layers.size()) >= kMaxLayers) return -1;
    SampleLoadError error = SampleLoadError::None;
    Layer layer;
    layer.sample = b->cache->get(toString(env, path), &error);
    layer.minVelocity = minVelocity;
    layer.maxVelocity = maxVelocity;
    layer.gain = gain;
    layer.pitch = pitch;
    comp.layers.push_back(std::move(layer));
    return static_cast<jint>(error);
}

JNI_FN(void, nKitCommit)(JNIEnv*, jclass, jlong handle, jlong builder) {
    auto* b = reinterpret_cast<KitBuilder*>(builder);
    H(handle)->engine->commitKit(b->kit);
    delete b;
}

JNI_FN(void, nKitDiscard)(JNIEnv*, jclass, jlong builder) { delete reinterpret_cast<KitBuilder*>(builder); }

// ---- Song ---------------------------------------------------------------------

JNI_FN(jlong, nSongBegin)(JNIEnv*, jclass) { return reinterpret_cast<jlong>(new SongBuilder()); }

JNI_FN(void, nSongSetGlobals)(JNIEnv*, jclass, jlong builder, jfloat bpm, jfloat swing, jfloat humanizeTime,
                              jfloat humanizeVelocity, jboolean timeline) {
    auto* b = reinterpret_cast<SongBuilder*>(builder);
    b->song->bpm = clampv(static_cast<float>(bpm), 10.0f, 400.0f);
    b->song->swing = swing;
    b->song->humanizeTime = humanizeTime;
    b->song->humanizeVelocity = humanizeVelocity;
    b->song->timelineEnabled = timeline == JNI_TRUE;
}

JNI_FN(jint, nSongAddPattern)(JNIEnv* env, jclass, jlong builder, jint length, jint denominator,
                              jintArray positions, jintArray instruments, jfloatArray velocities, jfloatArray pans,
                              jfloatArray leadLags, jfloatArray pitches, jfloatArray probabilities,
                              jintArray lengths, jbooleanArray noteOffs) {
    auto* b = reinterpret_cast<SongBuilder*>(builder);
    SongPattern p;
    p.length = std::max(1, static_cast<int>(length));
    p.denominator = denominator;
    const auto pos = ints(env, positions);
    const auto ins = ints(env, instruments);
    const auto vel = floats(env, velocities);
    const auto pan = floats(env, pans);
    const auto ll = floats(env, leadLags);
    const auto pit = floats(env, pitches);
    const auto prob = floats(env, probabilities);
    const auto len = ints(env, lengths);
    const auto off = bools(env, noteOffs);
    p.notes.reserve(pos.size());
    for (size_t k = 0; k < pos.size(); ++k) {
        SongNote n;
        n.position = pos[k];
        n.instrument = at(ins, k, 0);
        n.velocity = at(vel, k, 0.8f);
        n.pan = at(pan, k, 0.0f);
        n.leadLag = at(ll, k, 0.0f);
        n.pitch = at(pit, k, 0.0f);
        n.probability = at(prob, k, 1.0f);
        n.length = at(len, k, -1);
        n.noteOff = k < off.size() && off[k] == JNI_TRUE;
        p.notes.push_back(n);
    }
    b->song->patterns.push_back(std::move(p));
    return static_cast<jint>(b->song->patterns.size() - 1);
}

JNI_FN(void, nSongAddColumn)(JNIEnv* env, jclass, jlong builder, jintArray patterns, jfloat bpm) {
    auto* b = reinterpret_cast<SongBuilder*>(builder);
    SongColumn c;
    const auto pv = ints(env, patterns);
    c.patterns.assign(pv.begin(), pv.end());
    c.bpm = bpm;
    b->song->columns.push_back(std::move(c));
}

JNI_FN(void, nSongCommit)(JNIEnv*, jclass, jlong handle, jlong builder) {
    auto* b = reinterpret_cast<SongBuilder*>(builder);
    H(handle)->engine->commitSong(b->song);
    delete b;
}

JNI_FN(void, nSongDiscard)(JNIEnv*, jclass, jlong builder) { delete reinterpret_cast<SongBuilder*>(builder); }

// ---- Transport ---------------------------------------------------------------------

JNI_FN(void, nPlay)(JNIEnv*, jclass, jlong handle) { H(handle)->engine->play(); }
JNI_FN(void, nStop)(JNIEnv*, jclass, jlong handle, jboolean rewind) { H(handle)->engine->stop(rewind == JNI_TRUE); }
JNI_FN(void, nLocate)(JNIEnv*, jclass, jlong handle, jlong tick) { H(handle)->engine->locate(tick); }
JNI_FN(void, nSetMode)(JNIEnv*, jclass, jlong handle, jint mode) {
    H(handle)->engine->setMode(static_cast<PlaybackMode>(mode));
}
JNI_FN(void, nSetBpm)(JNIEnv*, jclass, jlong handle, jfloat bpm) { H(handle)->engine->setBpm(bpm); }
JNI_FN(void, nSetLoop)(JNIEnv*, jclass, jlong handle, jboolean loop) { H(handle)->engine->setLoop(loop == JNI_TRUE); }
JNI_FN(void, nSetPatternSelection)(JNIEnv* env, jclass, jlong handle, jintArray patterns, jboolean immediate) {
    const auto pv = ints(env, patterns);
    H(handle)->engine->setPatternSelection(std::vector<int>(pv.begin(), pv.end()), immediate == JNI_TRUE);
}
JNI_FN(void, nSetMetronome)(JNIEnv*, jclass, jlong handle, jboolean enabled, jfloat volume) {
    H(handle)->engine->setMetronome(enabled == JNI_TRUE, volume);
}
JNI_FN(void, nSetGroove)(JNIEnv*, jclass, jlong handle, jfloat swing, jfloat humanizeTime, jfloat humanizeVelocity) {
    H(handle)->engine->setGroove(swing, humanizeTime, humanizeVelocity);
}

// out: [playing, mode, tick, column, tickInColumn, bpm, cycleLength, clockLocked]
JNI_FN(void, nTransport)(JNIEnv* env, jclass, jlong handle, jdoubleArray out) {
    const TransportInfo t = H(handle)->engine->transport();
    const jdouble values[8] = {t.playing ? 1.0 : 0.0, static_cast<double>(t.mode), t.tick,
                               static_cast<double>(t.column), t.tickInColumn, static_cast<double>(t.bpm),
                               static_cast<double>(t.cycleLength), t.clockLocked ? 1.0 : 0.0};
    env->SetDoubleArrayRegion(out, 0, std::min<jsize>(8, env->GetArrayLength(out)), values);
}

// ---- Mixer ---------------------------------------------------------------------------

JNI_FN(void, nSetMix)(JNIEnv*, jclass, jlong handle, jint instrument, jfloat volume, jfloat pan, jboolean muted,
                      jboolean soloed) {
    MixParams m;
    m.volume = volume;
    m.pan = pan;
    m.muted = muted == JNI_TRUE;
    m.soloed = soloed == JNI_TRUE;
    H(handle)->engine->setMix(instrument, m);
}

JNI_FN(void, nSetCompressor)(JNIEnv* env, jclass, jlong handle, jint instrument, jboolean enabled, jfloatArray values) {
    H(handle)->engine->setCompressor(instrument, unpackCompressor(enabled == JNI_TRUE, floats(env, values), 0));
}

JNI_FN(void, nSetReverb)(JNIEnv* env, jclass, jlong handle, jint instrument, jboolean enabled, jfloatArray values) {
    H(handle)->engine->setReverb(instrument, unpackReverb(enabled == JNI_TRUE, floats(env, values), 0));
}

JNI_FN(void, nSetInstrumentParams)(JNIEnv* env, jclass, jlong handle, jint instrument, jintArray intArgs,
                                   jfloatArray floatArgs) {
    H(handle)->engine->setInstrumentParams(instrument, unpackParams(ints(env, intArgs), floats(env, floatArgs), 0, 0));
}

JNI_FN(void, nSetMaster)(JNIEnv*, jclass, jlong handle, jfloat volume, jboolean limiter) {
    H(handle)->engine->setMaster(volume, limiter == JNI_TRUE);
}

// out: per instrument [peakL, peakR, gainReductionDb], then master [L, R].
JNI_FN(jint, nMeters)(JNIEnv* env, jclass, jlong handle, jfloatArray out, jint maxInstruments) {
    const jsize capacity = env->GetArrayLength(out);
    const int n = std::max(0, std::min<int>(maxInstruments, (capacity - 2) / 3));
    std::vector<float> values(static_cast<size_t>(n) * 3 + 2, 0.0f);
    H(handle)->engine->readMeters(values.data(), n);
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(values.size()), values.data());
    return n;
}

// ---- Live input ----------------------------------------------------------------------

JNI_FN(void, nTrigger)(JNIEnv*, jclass, jlong handle, jint instrument, jfloat velocity) {
    H(handle)->engine->trigger(instrument, velocity);
}

JNI_FN(void, nMidi)(JNIEnv*, jclass, jlong handle, jint status, jint data1, jint data2, jlong timestampNs) {
    H(handle)->engine->midiMessage(status, data1, data2, timestampNs);
}

JNI_FN(void, nSetMidiConfig)(JNIEnv*, jclass, jlong handle, jint channel, jboolean clockSync,
                             jboolean transportFollow, jfloat offsetMs) {
    MidiConfig c;
    c.channel = channel;
    c.clockSync = clockSync == JNI_TRUE;
    c.transportFollow = transportFollow == JNI_TRUE;
    c.syncOffsetMs = offsetMs;
    H(handle)->engine->setMidiConfig(c);
}

// ---- Export ----------------------------------------------------------------------------

JNI_FN(jint, nRender)(JNIEnv* env, jclass, jlong handle, jstring path, jint sampleRate, jint bitDepth, jint mode,
                      jint loops, jfloat tailSeconds, jboolean includeMetronome, jstring stemsDir) {
    RenderOptions o;
    o.path = toString(env, path);
    o.sampleRate = sampleRate;
    o.bitDepth = bitDepth;
    o.mode = static_cast<PlaybackMode>(mode);
    o.loops = loops;
    o.tailSeconds = tailSeconds;
    o.includeMetronome = includeMetronome == JNI_TRUE;
    o.stemsDir = toString(env, stemsDir);
    return H(handle)->engine->renderToFile(o);
}

JNI_FN(jfloat, nRenderProgress)(JNIEnv*, jclass, jlong handle) { return H(handle)->engine->renderProgress(); }

JNI_FN(void, nCancelRender)(JNIEnv*, jclass, jlong handle) { H(handle)->engine->cancelRender(); }
