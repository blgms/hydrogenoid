#!/usr/bin/env python3
"""Génère le kit de démonstration embarqué dans l'application.

Les samples sont synthétisés par ce script (domaine public, aucun sample
tiers) : grosse caisse, claire, charley fermé/ouvert, clap et tom, avec des
couches de vélocité pour la grosse caisse et la claire.

Usage : python3 tools/generate_demo_kit.py
Sortie : app/src/main/assets/demokit/ (drumkit.xml + samples WAV 16 bits mono)
"""

import math
import random
import struct
import wave
from pathlib import Path

SAMPLE_RATE = 44100
OUTPUT_DIR = Path(__file__).resolve().parent.parent / "app/src/main/assets/demokit"

random.seed(20240601)


def envelope(t, decay):
    return math.exp(-t * decay)


def synthesize(duration, fn):
    count = int(duration * SAMPLE_RATE)
    return [fn(i / SAMPLE_RATE, i) for i in range(count)]


def kick(hard):
    decay = 7.0 if hard else 14.0
    amp = 1.0 if hard else 0.55

    def fn(t, i):
        freq = 50 + 70 * math.exp(-t * 30)
        phase = 2 * math.pi * (50 * t + 70 * (1 - math.exp(-t * 30)) / 30)
        body = math.sin(phase) * envelope(t, decay)
        click = (random.uniform(-1, 1)) * envelope(t, 200) * 0.3
        return amp * (body + click)

    return synthesize(0.4, fn)


def snare(hard):
    noise_amp = 0.9 if hard else 0.5
    tone_amp = 0.5 if hard else 0.3

    def fn(t, i):
        noise = random.uniform(-1, 1) * envelope(t, 18 if hard else 24) * noise_amp
        tone = math.sin(2 * math.pi * 180 * t) * envelope(t, 25) * tone_amp
        return noise + tone

    return synthesize(0.25, fn)


def hihat(open_):
    decay = 12.0 if open_ else 80.0
    duration = 0.5 if open_ else 0.08
    previous = 0.0

    def fn(t, i):
        nonlocal previous
        noise = random.uniform(-1, 1)
        high = noise - previous  # filtre passe-haut sommaire
        previous = noise
        return high * envelope(t, decay) * 0.6

    return synthesize(duration, fn)


def clap():
    bursts = (0.0, 0.01, 0.02)

    def fn(t, i):
        value = 0.0
        for start in bursts:
            if t >= start:
                value += random.uniform(-1, 1) * envelope(t - start, 90) * 0.5
        value += random.uniform(-1, 1) * envelope(t, 14) * 0.4
        return value

    return synthesize(0.3, fn)


def tom():
    def fn(t, i):
        freq = 120 + 80 * math.exp(-t * 20)
        phase = 2 * math.pi * (120 * t + 80 * (1 - math.exp(-t * 20)) / 20)
        return math.sin(phase) * envelope(t, 10)

    return synthesize(0.35, fn)


def normalize(samples, peak=0.9):
    maximum = max(abs(s) for s in samples) or 1.0
    return [s * peak / maximum for s in samples]


def write_wav(path, samples):
    with wave.open(str(path), "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(SAMPLE_RATE)
        frames = b"".join(
            struct.pack("<h", int(max(-1.0, min(1.0, s)) * 32767)) for s in samples
        )
        wav.writeframes(frames)


LAYER_XML = """    <layer>
     <filename>{filename}</filename>
     <min>{min_v}</min>
     <max>{max_v}</max>
     <gain>1</gain>
     <pitch>0</pitch>
     <isMuted>false</isMuted>
     <isSoloed>false</isSoloed>
     <smode>forward</smode>
     <startframe>0</startframe>
     <loopframe>0</loopframe>
     <loops>0</loops>
     <endframe>0</endframe>
     <userubber>0</userubber>
     <rubberdivider>1</rubberdivider>
     <rubberCsettings>4</rubberCsettings>
     <rubberPitch>1</rubberPitch>
    </layer>"""

INSTRUMENT_XML = """  <instrument>
   <id>{id}</id>
   <name>{name}</name>
   <volume>1</volume>
   <isMuted>false</isMuted>
   <isSoloed>false</isSoloed>
   <pan_L>{pan_l}</pan_L>
   <pan_R>{pan_r}</pan_R>
   <pitchOffset>0</pitchOffset>
   <randomPitchFactor>0</randomPitchFactor>
   <gain>1</gain>
   <applyVelocity>true</applyVelocity>
   <filterActive>false</filterActive>
   <filterCutoff>1</filterCutoff>
   <filterResonance>0</filterResonance>
   <Attack>0</Attack>
   <Decay>0</Decay>
   <Sustain>1</Sustain>
   <Release>1000</Release>
   <muteGroup>-1</muteGroup>
   <midiOutChannel>-1</midiOutChannel>
   <midiOutNote>60</midiOutNote>
   <isStopNote>true</isStopNote>
   <isHihat>-1</isHihat>
   <lower_cc>0</lower_cc>
   <higher_cc>127</higher_cc>
   <FX1Level>0</FX1Level>
   <FX2Level>0</FX2Level>
   <FX3Level>0</FX3Level>
   <FX4Level>0</FX4Level>
   <instrumentComponent>
    <name>Main</name>
    <gain>1</gain>
    <isMuted>false</isMuted>
    <isSoloed>false</isSoloed>
    <sampleSelectionAlgo>VELOCITY</sampleSelectionAlgo>
{layers}
   </instrumentComponent>
  </instrument>"""


def instrument_xml(id_, name, pan_l, pan_r, layers):
    layers_xml = "\n".join(
        LAYER_XML.format(filename=filename, min_v=min_v, max_v=max_v)
        for filename, min_v, max_v in layers
    )
    return INSTRUMENT_XML.format(
        id=id_, name=name, pan_l=pan_l, pan_r=pan_r, layers=layers_xml
    )


def main():
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)

    samples = {
        "kick_soft.wav": normalize(kick(hard=False)),
        "kick_hard.wav": normalize(kick(hard=True)),
        "snare_soft.wav": normalize(snare(hard=False)),
        "snare_hard.wav": normalize(snare(hard=True)),
        "hat_closed.wav": normalize(hihat(open_=False)),
        "hat_open.wav": normalize(hihat(open_=True)),
        "clap.wav": normalize(clap()),
        "tom_low.wav": normalize(tom()),
    }
    for filename, data in samples.items():
        write_wav(OUTPUT_DIR / filename, data)

    instruments = [
        instrument_xml(0, "Grosse caisse", 1, 1, [
            ("kick_soft.wav", 0, 0.6),
            ("kick_hard.wav", 0.6, 1),
        ]),
        instrument_xml(1, "Claire", 1, 1, [
            ("snare_soft.wav", 0, 0.6),
            ("snare_hard.wav", 0.6, 1),
        ]),
        instrument_xml(2, "Charley fermé", 0.8, 1, [("hat_closed.wav", 0, 1)]),
        instrument_xml(3, "Charley ouvert", 0.8, 1, [("hat_open.wav", 0, 1)]),
        instrument_xml(4, "Clap", 1, 0.8, [("clap.wav", 0, 1)]),
        instrument_xml(5, "Tom grave", 1, 1, [("tom_low.wav", 0, 1)]),
    ]

    drumkit_xml = """<?xml version="1.0" encoding="UTF-8"?>
<drumkit_info xmlns="http://www.hydrogen-music.org/drumkit">
 <formatVersion>2</formatVersion>
 <name>Hydrogenoid Demo Kit</name>
 <author>Hydrogenoid</author>
 <info>Kit de démonstration synthétisé par tools/generate_demo_kit.py</info>
 <license>GPLv2+</license>
 <image></image>
 <imageLicense>undefined license</imageLicense>
 <instrumentList>
{instruments}
 </instrumentList>
</drumkit_info>
""".format(instruments="\n".join(instruments))

    (OUTPUT_DIR / "drumkit.xml").write_text(drumkit_xml, encoding="utf-8")
    print(f"Kit généré dans {OUTPUT_DIR} ({len(samples)} samples)")


if __name__ == "__main__":
    main()
