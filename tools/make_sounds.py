"""Builds the app's sounds from Salamander Grand Piano V3 recordings.

Usage: python make_sounds.py <folder with C4v13.flac, Ds4v13.flac, ...> <output raw folder>

Each note C3..B5 is cut from the nearest recording (sampled every minor third),
measured, and resampled so that its pitch lands on A4 = 440 Hz equal temperament.
"""
import sys
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy.signal import butter, sosfiltfilt

SR = 48000
NOTE_SECONDS = 0.8
VELOCITIES = (13, 15)
SOURCES = {48: "C3", 51: "Ds3", 54: "Fs3", 57: "A3", 60: "C4", 63: "Ds4", 66: "Fs4",
           69: "A4", 72: "C5", 75: "Ds5", 78: "Fs5", 81: "A5", 84: "C6"}


def hz(midi):
    return 440.0 * 2 ** ((midi - 69) / 12)


def pitch(x, expected):
    """Pitch over the part of a note that is heard: the first four partials, weighted by strength.

    One partial alone is not enough, because the strings of a low note beat against each other.
    """
    x = x[int(0.05 * SR):int(NOTE_SECONDS * SR)]
    n = 1 << 20
    spec = np.abs(np.fft.rfft(x * np.hanning(len(x)), n))
    freqs = np.maximum(np.fft.rfftfreq(n, 1 / SR), 1)
    errors, weights = [], []
    for h in range(1, 5):
        band = np.where(np.abs(cents(freqs, h * expected)) < 60)[0]
        k = band[np.argmax(spec[band])]
        errors.append(cents(freqs[k], h * expected))
        weights.append(spec[k])
    return expected * 2 ** (np.average(errors, weights=weights) / 1200)


def cents(f, ref):
    return 1200 * np.log2(f / ref)


def onset(x):
    return max(0, int(np.argmax(np.abs(x) > 0.05 * np.abs(x).max())) - int(0.003 * SR))


def resample(x, ratio, length):
    """Reads x `ratio` times faster, using windowed-sinc interpolation."""
    pos = np.arange(length) * ratio
    base = np.floor(pos).astype(int)
    out = np.zeros(length)
    cutoff = min(1.0, 1 / ratio)
    half = 32
    for k in range(-half + 1, half + 1):
        d = pos - (base + k)
        w = cutoff * np.sinc(cutoff * d) * (0.5 + 0.5 * np.cos(np.pi * np.clip(d / half, -1, 1)))
        out += x[np.clip(base + k, 0, len(x) - 1)] * w
    return out


def loudness(x):
    """RMS after removing lows the ear barely registers, so low notes are not boosted oddly."""
    return np.sqrt(np.mean(sosfiltfilt(butter(2, 150, "high", fs=SR, output="sos"), x) ** 2))


def fade(x, start, end):
    a, b = int(start * SR), int(end * SR)
    x[:a] *= np.linspace(0, 1, a)
    x[-b:] *= np.cos(np.linspace(0, np.pi / 2, b)) ** 2
    return x


def shepard(seconds, octaves_per_second, phase):
    """A glide through every pitch class with no clear start or end: washes out pitch memory."""
    t = np.arange(int(seconds * SR)) / SR
    out = np.zeros_like(t)
    span = 7
    for i in range(span):
        place = (i + phase + octaves_per_second * t) % span
        f = 55 * 2 ** place
        out += np.exp(-0.5 * ((place - span / 2) / 1.1) ** 2) * np.sin(2 * np.pi * np.cumsum(f) / SR)
    return out / np.abs(out).max()


def write(path, x):
    sf.write(path, x.astype(np.float32), SR, format="OGG", subtype="VORBIS")


def main():
    src, out = Path(sys.argv[1]), Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    clips, raw_errors = {}, []
    for midi in range(48, 84):
        root = min(SOURCES, key=lambda m: abs(m - midi))
        for v in VELOCITIES:
            x, sr = sf.read(src / f"{SOURCES[root]}v{v}.flac")
            assert sr == SR
            x = x.mean(axis=1)
            x = x[onset(x):][:int(2.5 * SR)]
            measured = pitch(x, hz(root))
            if midi == root:
                raw_errors.append(cents(measured, hz(root)))
            y = resample(x, hz(midi) / measured, int(NOTE_SECONDS * SR))
            clips[midi, v] = fade(y, 0.002, 0.1)

    target = min(loudness(c) * 0.89 / np.abs(c).max() for c in clips.values())
    worst = 0.0
    for (midi, v), c in clips.items():
        name = out / f"piano_{midi}_{VELOCITIES.index(v)}.ogg"
        write(name, c * target / loudness(c))
        back, _ = sf.read(name)
        worst = max(worst, abs(cents(pitch(back, hz(midi)), hz(midi))))
    print(f"recordings were off by {min(raw_errors):+.1f} to {max(raw_errors):+.1f} cents")
    print(f"{len(clips)} clips written, worst error now {worst:.2f} cents, rms {20*np.log10(target):.1f} dB")

    for i, (speed, phase) in enumerate([(-0.9, .13), (0.9, .47), (-1.3, .71), (1.3, .29)]):
        write(out / f"wash_{i}.ogg", fade(shepard(1.2, speed, phase), 0.05, 0.15) * 0.3)
    write(out / "wash_long.ogg", fade(shepard(20, -0.35, 0.4), 0.3, 1.0) * 0.3)


main()
