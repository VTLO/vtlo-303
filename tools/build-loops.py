#!/usr/bin/env python3
"""Builds the DLooper loop library: android/drums/src/main/assets/loops/<Name>.wav and loops/index.txt.

    tools/build-loops.py --sonicpi DIR/etc/samples

* The amen breaks and the ten other drum loops come from Sonic Pi's sample folder (sonic-pi-net/sonic-pi, etc/samples),
  whose loops are Creative Commons 0 (public domain): the freesound uploads credited in its README, and the Arovane
  beats donated under CC0. They are converted to mono 16-bit 44.1 kHz and levelled.
* Four more amen edits (chops) are cut from the amen break on the 16th-note grid.
* Four drum and bass loops at 174 BPM are played from this project's own kits (tools/kit-sources, drums/assets/kits).
Index lines: file|Name|Category|beats  (the loop's tempo follows from its length: bpm = beats * 60 / seconds).
Needs ffmpeg and numpy.
"""
import argparse, os, subprocess, wave
import numpy as np

FS = 44100
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android", "drums", "src", "main", "assets")
OUT = os.path.join(ROOT, "loops")
KITS = os.path.join(ROOT, "kits")


def load(path):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "f32le", "-ac", "1", "-ar", str(FS), "-"],
                         capture_output=True, check=True).stdout
    return np.frombuffer(raw, dtype="<f4").astype(np.float64)


def kit(name, sample):
    return load(os.path.join(KITS, name, sample + ".wav"))


def level(a, rms_db=-17.0, peak_db=-3.0):
    """Gain to an RMS of rms_db, but never past peak_db."""
    rms = np.sqrt(np.mean(a ** 2))
    g = min(10 ** (rms_db / 20) / max(rms, 1e-9), 10 ** (peak_db / 20) / max(np.abs(a).max(), 1e-9))
    return a * g


def write(name, a):
    os.makedirs(OUT, exist_ok=True)
    pcm = np.clip(np.round(a * 32767), -32768, 32767).astype("<i2")
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(FS)
        w.writeframes(pcm.tobytes())


def slices(a, beats, n):
    """The loop [a] of [beats] quarter notes cut into n equal slices (the loop is trimmed or padded to exact length)."""
    L = n * (len(a) // n)
    return [a[i * (L // n):(i + 1) * (L // n)] for i in range(n)]


def chop(a, order, n=16, fade=40):
    sl = slices(a, 4, n)
    out = []
    for i in order:
        s = sl[i].copy()
        s[:fade] *= np.linspace(0, 1, fade); s[-fade:] *= np.linspace(1, 0, fade)
        out.append(s)
    return np.concatenate(out)


def dnb(bpm, kicks, snares, hats, opens=(), shakers=(), ghost=(), steps=32, kick="Kick Damn", snare="Snare"):
    """A 2-bar loop: step lists are 16th-note indices 0..31."""
    spb = FS * 60 / bpm / 4  # samples per 16th
    total = int(round(steps * spb))
    out = np.zeros(total + FS)
    K = kit("DNB", kick); S = kit("DNB", snare); H = kit("DNB", "Closed Hat"); O = kit("DNB", "Open Hat"); SH = kit("DNB", "Shaker")

    def hit(sample, step, gain=1.0):
        p = int(round(step * spb))
        out[p:p + len(sample)] += sample * gain
    for s in kicks: hit(K, s, 1.0)
    for s in snares: hit(S, s, 0.9)
    for s in ghost: hit(S, s, 0.28)
    for s in hats: hit(H, s, 0.55 if s % 2 else 0.8)
    for s in opens: hit(O, s, 0.7)
    for s in shakers: hit(SH, s, 0.5)
    body = out[:total]
    body[:total] += out[total:total + 0].sum() * 0  # (tails past the end are dropped: the loop is exact)
    # wrap the tails of the last hits onto the start so the loop is seamless
    tail = out[total:]
    n = min(len(tail), total)
    body[:n] += tail[:n]
    return body


# index: (file, name, category, beats)
def main(sonic):
    index = []

    def add(file, name, cat, beats, a):
        write(file, level(a)); index.append("%s|%s|%s|%s" % (file, name, cat, beats))

    amen = load(os.path.join(sonic, "loop_amen.flac"))
    amen_full = load(os.path.join(sonic, "loop_amen_full.flac"))
    add("Amen Break", "Amen Break", "AMEN", 4, amen)
    add("Amen Full", "Amen Full 4 bars", "AMEN", 16, amen_full)
    # Edits of the break, all one bar of 16 slices (the break is a bar long): the snare phrase repeated, a stutter, a roll.
    add("Amen Chop A", "Amen Chop A", "AMEN", 4, chop(amen, [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 4, 5, 6, 7]))
    add("Amen Chop B", "Amen Chop B", "AMEN", 4, chop(amen, [0, 1, 2, 3, 4, 5, 4, 5, 8, 9, 10, 11, 12, 13, 14, 15]))
    add("Amen Chop C", "Amen Roll", "AMEN", 4, chop(amen, [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 12, 13, 13]))
    add("Amen Chop D", "Amen Jungle", "AMEN", 4, chop(amen, [0, 1, 10, 11, 4, 5, 6, 7, 0, 1, 2, 3, 12, 13, 6, 7]))

    # Drum and bass at 174 BPM, from the DNB kit.
    k = 16
    add("DnB Two-Step", "DnB Two-Step", "DNB", 8, dnb(174, [0, 10, 16, 26], [4, 12, 20, 28], list(range(0, 32, 2)), opens=[6, 22], shakers=[3, 11, 19, 27]))
    add("DnB Roller", "DnB Roller", "DNB", 8, dnb(174, [0, 10, 14, 16, 26, 30], [4, 12, 20, 28], list(range(0, 32)), ghost=[7, 15, 23, 31], opens=[6, 22]))
    add("DnB Liquid", "DnB Liquid", "DNB", 8, dnb(174, [0, 9, 16, 25], [4, 12, 20, 28], list(range(0, 32, 2)), shakers=list(range(1, 32, 2)), ghost=[15, 31]))
    add("DnB Jump-up", "DnB Jump-up", "DNB", 8, dnb(174, [0, 6, 10, 16, 22, 26], [4, 12, 20, 28], list(range(0, 32, 2)), opens=[2, 10, 18, 26], ghost=[14, 30]))

    # Ten more free drum loops (Sonic Pi samples, CC0).
    others = [
        ("loop_breakbeat", "Breakbeat", 4), ("arovane_beat_a", "Arovane Beat A", 32), ("arovane_beat_b", "Arovane Beat B", 32),
        ("arovane_beat_c", "Arovane Beat C", 16), ("arovane_beat_d", "Arovane Beat D", 24), ("arovane_beat_e", "Arovane Beat E", 24),
        ("loop_compus", "Compus", 16), ("loop_perc1", "Percussion 1", 4), ("loop_perc2", "Percussion 2", 4), ("loop_mehackit1", "Mehackit Beat", 4),
    ]
    for f, name, beats in others:
        add(name, name, "BREAKS", beats, load(os.path.join(sonic, f + ".flac")))
    open(os.path.join(OUT, "index.txt"), "w").write("\n".join(index) + "\n")
    for line in index:
        f = line.split("|")[0]
        with wave.open(os.path.join(OUT, f + ".wav")) as w:
            d = w.getnframes() / FS
        print("%-18s %6.2fs  %6.1f BPM" % (f, d, float(line.split("|")[3]) * 60 / d))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--sonicpi", required=True, help="the etc/samples folder of sonic-pi-net/sonic-pi")
    main(ap.parse_args().sonicpi)
