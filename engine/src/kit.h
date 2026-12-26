// Hydrogenoid audio engine — drumkit data (immutable once committed) and
// per-instrument parameters (mutable, owned by the audio thread).
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#pragma once

#include <memory>
#include <string>
#include <vector>

#include "common.h"
#include "sample.h"

namespace h2 {

struct Layer {
    std::shared_ptr<Sample> sample;   // may be null when the file is missing
    float minVelocity = 0.0f;
    float maxVelocity = 1.0f;
    float gain = 1.0f;
    float pitch = 0.0f;               // semitones
};

struct Component {
    float gain = 1.0f;
    std::vector<Layer> layers;
};

enum class SampleSelection : int {
    Velocity = 0,
    RoundRobin = 1,
    Random = 2,
};

// Sound/behaviour parameters of an instrument (Hydrogen's instrument editor).
struct InstrumentParams {
    float gain = 1.0f;
    float pitchOffset = 0.0f;        // semitones
    float randomPitchFactor = 0.0f;
    bool applyVelocity = true;
    bool filterActive = false;
    float filterCutoff = 1.0f;       // Hydrogen's 0..1 coefficient
    float filterResonance = 0.0f;    // Hydrogen's 0..1 coefficient
    float attack = 0.0f;             // ADSR times in frames at the sample rate (Hydrogen units)
    float decay = 0.0f;
    float sustain = 1.0f;
    float release = 1000.0f;
    int muteGroup = -1;
    bool stopNote = false;
    SampleSelection selection = SampleSelection::Velocity;
    int midiNote = 36;               // used to map incoming MIDI notes
};

struct CompressorParams {
    bool enabled = false;
    float thresholdDb = -18.0f;
    float ratio = 4.0f;
    float attackMs = 10.0f;
    float releaseMs = 120.0f;
    float kneeDb = 6.0f;
    float makeupDb = 0.0f;
};

struct ReverbParams {
    bool enabled = false;
    float roomSize = 0.5f;
    float damping = 0.5f;
    float wet = 0.25f;
    float dry = 1.0f;
    float width = 1.0f;
    float preDelayMs = 0.0f;
};

// Channel strip of the mixer for one instrument.
struct MixParams {
    float volume = 1.0f;
    float pan = 0.0f;                // -1 (left) .. +1 (right)
    bool muted = false;
    bool soloed = false;
};

struct KitInstrument {
    int id = 0;                      // Hydrogen instrument id (informational)
    std::string name;
    std::vector<Component> components;
    InstrumentParams params;
    MixParams mix;
    CompressorParams compressor;
    ReverbParams reverb;
};

// A drumkit as loaded into the engine. Immutable after commit: parameter
// changes go through engine commands into the audio thread's own copies.
struct Kit {
    std::vector<KitInstrument> instruments;
};

} // namespace h2
