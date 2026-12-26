# /// script
# requires-python = ">=3.11"
# dependencies = ["praat-parselmouth==0.4.7", "numpy", "soundfile"]
# ///
"""Turns recordings of a woman into a man's voice: reads [[recording, wav], …] as JSON and writes each wav.

    echo '[["in.ogg", "out.wav"]]' | uv run tools/voice/lower_voice.py

The words, their timing and their melody stay; Praat lowers the pitch and lengthens the voice's resonances.
"""
import json
import subprocess
import sys

import numpy
import parselmouth
import soundfile
from parselmouth.praat import call

RATE = 48000
# Where the woman's pitch is looked for, in Hz, and what it becomes.
LOWEST, HIGHEST, MEDIAN = 120, 450, 115
# A man's vocal tract is longer, which puts the resonances lower; his pitch moves a little less.
RESONANCE, RANGE = 0.84, 0.95


def lower(recording, wav):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", recording, "-ac", "1", "-ar", str(RATE), "-f", "f64le", "-"],
                         check=True, capture_output=True).stdout
    sound = parselmouth.Sound(numpy.frombuffer(raw, dtype=numpy.float64), RATE)
    samples = call(sound, "Change gender", LOWEST, HIGHEST, RESONANCE, MEDIAN, RANGE, 1.0).values[0]
    peak = abs(samples).max()
    if not peak > 0:
        sys.exit(f"{recording} is silent")
    soundfile.write(wav, samples / peak * 0.89, RATE)


for source, target in json.load(sys.stdin):
    lower(source, target)
