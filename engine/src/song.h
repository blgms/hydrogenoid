// Hydrogenoid audio engine — song data compiled for playback.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#pragma once

#include <vector>

#include "common.h"

namespace h2 {

struct SongNote {
    int position = 0;           // tick inside the pattern
    int instrument = 0;         // index in the kit
    float velocity = 0.8f;      // 0..1
    float pan = 0.0f;           // -1..1
    float leadLag = 0.0f;       // -1 (early) .. +1 (late), Hydrogen: +-5 ticks
    float pitch = 0.0f;         // semitones (key/octave + fine pitch), without instrument offset
    float probability = 1.0f;
    int length = -1;            // ticks, -1 = play the whole sample
    bool noteOff = false;
};

struct SongPattern {
    int length = kTicksPerBar44;          // ticks
    int denominator = 4;
    std::vector<SongNote> notes;          // sorted by position
    std::vector<int> firstNoteAtTick;     // size length + 1: index of the first note at tick t

    void buildIndex() {
        std::stable_sort(notes.begin(), notes.end(),
                         [](const SongNote& a, const SongNote& b) { return a.position < b.position; });
        // firstNoteAtTick[t] = index of the first note whose position is >= t.
        const int n = static_cast<int>(notes.size());
        firstNoteAtTick.assign(static_cast<size_t>(length) + 1, n);
        int i = 0;
        for (int t = 0; t <= length; ++t) {
            while (i < n && notes[i].position < t) ++i;
            firstNoteAtTick[t] = i;
        }
    }
};

struct SongColumn {
    std::vector<int> patterns;   // indices into Song::patterns
    int length = kTicksPerBar44; // ticks: longest pattern of the column
    long long startTick = 0;
    float bpm = 0.0f;            // tempo marker for this column, 0 = none
};

enum class PlaybackMode : int {
    Pattern = 0,
    Song = 1,
};

struct Song {
    std::vector<SongPattern> patterns;
    std::vector<SongColumn> columns;
    float bpm = 120.0f;
    float swing = 0.0f;              // 0..1
    float humanizeTime = 0.0f;       // 0..1
    float humanizeVelocity = 0.0f;   // 0..1
    bool timelineEnabled = false;    // use the tempo markers of the columns
    long long lengthTicks = 0;

    void finalize() {
        long long start = 0;
        for (auto& p : patterns) p.buildIndex();
        for (auto& c : columns) {
            int longest = 0;
            for (int idx : c.patterns) {
                if (idx >= 0 && idx < static_cast<int>(patterns.size())) {
                    longest = std::max(longest, patterns[idx].length);
                }
            }
            c.length = longest > 0 ? longest : kTicksPerBar44;
            c.startTick = start;
            start += c.length;
        }
        lengthTicks = start;
    }

    // Tempo of the column, following the timeline when enabled.
    float tempoAtColumn(int column) const {
        if (!timelineEnabled) return bpm;
        float tempo = bpm;
        for (int c = 0; c <= column && c < static_cast<int>(columns.size()); ++c) {
            if (columns[c].bpm > 0.0f) tempo = columns[c].bpm;
        }
        return tempo;
    }

    int columnAtTick(long long tick) const {
        if (columns.empty()) return -1;
        int lo = 0, hi = static_cast<int>(columns.size()) - 1;
        while (lo < hi) {
            const int mid = (lo + hi + 1) / 2;
            if (columns[mid].startTick <= tick) lo = mid; else hi = mid - 1;
        }
        return lo;
    }
};

} // namespace h2
