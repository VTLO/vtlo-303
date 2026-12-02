#!/usr/bin/env python3
"""Builds the drum-kit library shipped with the app: android/drums/src/main/assets/kits/<KIT>/<Sample name>.wav,
and the kit table in android/engine/.../drums/dsp/Kits.kt (between the "generated kits" markers).

    tools/build-kits.py --tdm DIR [--old DIR]

* --tdm  a checkout of https://github.com/geikha/tidal-drum-machines (community-shared one-shots of classic drum
         machines: Roland TR-606 / 707 / 808 / 909 / 505, LinnDrum, Oberheim DMX).
* --old  the previous kits folder (the sample-pack kits Frenchcore, Hardtek, DnB, the kick and bass banks were built
         from the user's own packs and are regrouped from there; without it the packs already in place are re-levelled).

Every sample is converted to mono 16-bit 44.1 kHz, loses its leading silence and its tail below -60 dB, gets a short
fade, and is levelled by its role (kick, snare, tom, clap, rim, hats, cymbal, percussion, shaker, bass hit): a peak
ceiling and an RMS ceiling, whichever is lower, so every kit and every sound sits at a similar loudness and a whole
pattern at the default settings peaks around -6 dBFS. Samples are named for what they are (Kick, Snare, Closed Hat ...).
Needs ffmpeg and numpy.
"""
import argparse, os, re, shutil, subprocess, wave
import numpy as np

FS = 44100
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android")
KITS = os.path.join(ROOT, "drums", "src", "main", "assets", "kits")
KITS_KT = os.path.join(ROOT, "engine", "src", "main", "kotlin", "com", "vtlo", "drums", "dsp", "Kits.kt")

# role -> (peak ceiling dBFS, RMS ceiling dBFS over the first 250 ms, longest tail in seconds)
ROLES = {
    "BD": (-3.0, -12.5, 0.9),
    "SD": (-6.0, -16.0, 0.45),
    "TM": (-7.0, -16.5, 0.7),
    "CP": (-7.5, -18.0, 0.5),
    "RS": (-10.0, -17.0, 0.25),
    "CH": (-13.0, -21.0, 0.2),
    "OH": (-12.0, -22.0, 0.7),
    "CY": (-13.5, -24.0, 1.6),
    "PC": (-10.0, -18.5, 0.5),
    "SK": (-13.0, -21.5, 0.25),
    "BASS": (-6.0, -17.0, 1.5),
}


def db(x):
    return 20 * np.log10(max(x, 1e-9))


def load(path):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "f32le", "-ac", "1", "-ar", str(FS), "-"],
                         capture_output=True, check=True).stdout
    return np.frombuffer(raw, dtype="<f4").astype(np.float64)


def trim(a, role, longest=None):
    """Drops the DC offset, the silence before the attack and the tail below -60 dB; caps the length; fades the end."""
    a = a - a.mean()
    pk = np.abs(a).max()
    idx = np.where(np.abs(a) > pk * 0.03)[0]
    a = a[max(0, (idx[0] if len(idx) else 0) - 2):]
    pk = np.abs(a).max()
    idx = np.where(np.abs(a) > pk * 0.001)[0]
    if len(idx):
        a = a[: idx[-1] + 1]
    a = a[: int((longest or ROLES[role][2]) * FS)].copy()
    n_in = min(len(a), int(0.0004 * FS))
    a[:n_in] *= np.linspace(0, 1, n_in)
    n_out = min(len(a), max(int(0.01 * FS), int(len(a) * 0.12)))
    a[len(a) - n_out:] *= np.linspace(1, 0, n_out) ** 1.5
    return a


def level(a, role):
    peak_t, rms_t, _ = ROLES[role]
    peak = np.abs(a).max()
    rms = np.sqrt(np.mean(a[: int(0.25 * FS)] ** 2))
    return a * 10 ** (min(peak_t - db(peak), rms_t - db(rms)) / 20)


def write(path, a):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    pcm = np.clip(np.round(a * 32767), -32768, 32767).astype("<i2")
    with wave.open(path, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(FS)
        w.writeframes(pcm.tobytes())


# ─── The kit table ───────────────────────────────────────
# (name, role, source) where the source is a path inside the drum-machines checkout, or "old:KIT/File.wav" for a
# sample of the previous library. The kit's first eight samples are its default sounds for the eight tracks
# (kick, snare, tom, clap, rim, closed hat, open hat, cymbal) unless "defaults" says otherwise.
def tdm(machine, kind, f):
    return "tdm:%s/%s-%s/%s" % (machine, machine.lower(), kind, f)


def R(kind, f): return tdm("RolandTR808", kind, f)
def N(kind, f): return tdm("RolandTR909", kind, f)
def S7(kind, f): return tdm("RolandTR707", kind, f)
def S5(kind, f): return tdm("RolandTR505", kind, f)
def L(kind, f): return tdm("LinnDrum", kind, f)
def D(kind, f): return tdm("OberheimDMX", kind, f)
def S6(kind, f): return tdm("RolandTR606", kind, f)

KIT_TABLE = [
    # id, label (short, for knobs), title, samples, defaults (indices for BD SD TOM CP RS CH OH CY; None = 0..7)
    ("TR606", "606", "Roland TR-606", [
        ("Kick", "BD", S6("bd", "Bassdrum.wav")), ("Snare", "SD", S6("sd", "Snaredrum.wav")),
        ("Low Tom", "TM", S6("lt", "Tom L.wav")), ("High Tom", "TM", S6("ht", "Tom H.wav")),
        ("Rimshot", "RS", "old:606/Rim.wav"), ("Closed Hat", "CH", S6("hh", "Hat Closed.wav")),
        ("Open Hat", "OH", S6("oh", "Hat Open.wav")), ("Cymbal", "CY", S6("cr", "Cymbal.wav")),
    ], None),
    ("TR808", "808", "Roland TR-808", [
        ("Kick", "BD", R("bd", "BD2525.WAV")), ("Snare", "SD", R("sd", "SD2525.WAV")),
        ("Mid Tom", "TM", R("mt", "MT25.WAV")), ("Clap", "CP", R("cp", "cp0.wav")),
        ("Rimshot", "RS", R("rim", "RS.WAV")), ("Closed Hat", "CH", R("hh", "CH.WAV")),
        ("Open Hat", "OH", R("oh", "OH25.WAV")), ("Cymbal", "CY", R("cr", "CY2525.WAV")),
        ("Kick Short", "BD", R("bd", "BD0000.WAV")), ("Kick Long", "BD", R("bd", "BD2575.WAV")),
        ("Snare Long", "SD", R("sd", "SD5050.WAV")), ("Low Tom", "TM", R("lt", "LT25.WAV")),
        ("High Tom", "TM", R("ht", "HT25.WAV")), ("Cowbell", "PC", R("cb", "Cowbell.wav")),
        ("Clave", "PC", R("perc", "CL.WAV")), ("Maracas", "SK", R("sh", "MA.WAV")),
    ], None),
    ("TR909", "909", "Roland TR-909", [
        ("Kick", "BD", N("bd", "Bassdrum-01.wav")), ("Snare", "SD", N("sd", "naredrum.wav")),
        ("Mid Tom", "TM", N("mt", "Tom M.wav")), ("Clap", "CP", N("cp", "Clap.wav")),
        ("Rimshot", "RS", N("rim", "Rimhot.wav")), ("Closed Hat", "CH", N("hh", "hh01.wav")),
        ("Open Hat", "OH", N("oh", "Hat Open.wav")), ("Ride", "CY", N("rd", "Ride.wav")),
        ("Kick Short", "BD", N("bd", "Bassdrum-03.wav")), ("Kick Long", "BD", N("bd", "Bassdrum-04.wav")),
        ("Snare 2", "SD", N("sd", "sd05.wav")), ("Low Tom", "TM", N("lt", "Tom L.wav")),
        ("High Tom", "TM", N("ht", "Tom H.wav")), ("Open Hat Short", "OH", N("oh", "oh01.wav")),
        ("Crash", "CY", N("cr", "Crash.wav")),
    ], None),
    ("TR707", "707", "Roland TR-707", [
        ("Kick", "BD", S7("bd", "Bassdrum-01.wav")), ("Snare", "SD", S7("sd", "Snaredrum-01.wav")),
        ("Mid Tom", "TM", S7("mt", "Tom M.wav")), ("Clap", "CP", S7("cp", "Clap.wav")),
        ("Rimshot", "RS", S7("rim", "Rimshot.wav")), ("Closed Hat", "CH", S7("hh", "Hat Closed.wav")),
        ("Open Hat", "OH", S7("oh", "Hat Open.wav")), ("Crash", "CY", S7("cr", "Crash.wav")),
        ("Kick 2", "BD", S7("bd", "Bassdrum-02.wav")), ("Snare 2", "SD", S7("sd", "Snaredrum-02.wav")),
        ("Low Tom", "TM", S7("lt", "Tom L.wav")), ("High Tom", "TM", S7("ht", "Tom H.wav")),
        ("Cowbell", "PC", S7("cb", "Cowbell.wav")), ("Tambourine", "SK", S7("tb", "Tambourine.wav")),
    ], None),
    ("TR505", "505", "Roland TR-505", [
        ("Kick", "BD", S5("bd", "Bassdrum.wav")), ("Snare", "SD", S5("sd", "Snaredrum.wav")),
        ("Mid Tom", "TM", S5("mt", "Tom M.wav")), ("Clap", "CP", S5("cp", "Clap.wav")),
        ("Rimshot", "RS", S5("rim", "Rimshot.wav")), ("Closed Hat", "CH", S5("hh", "Hat Closed.wav")),
        ("Open Hat", "OH", S5("oh", "Hat Open.wav")), ("Crash", "CY", S5("cr", "Crash.wav")),
        ("Low Tom", "TM", S5("lt", "Tom L.wav")), ("High Tom", "TM", S5("ht", "Tom H.wav")),
        ("Ride", "CY", S5("rd", "Ride.wav")), ("Cowbell High", "PC", S5("cb", "Cowbell H.wav")),
        ("Cowbell Low", "PC", S5("cb", "Cowbell L.wav")), ("Conga High", "PC", S5("perc", "Conga H.wav")),
        ("Conga Low", "PC", S5("perc", "Conga L.wav")), ("Timbale", "PC", S5("perc", "Timbale.wav")),
    ], None),
    ("LINN", "LINN", "LinnDrum", [
        ("Kick", "BD", L("bd", "Bassdrum.wav")), ("Snare", "SD", L("sd", "0Snarderum-01.wav")),
        ("Mid Tom", "TM", L("mt", "Tom M-01.wav")), ("Clap", "CP", L("cp", "Clap.wav")),
        ("Sidestick", "RS", L("rim", "Sidestick-01.wav")), ("Closed Hat", "CH", L("hh", "Hat Closed-01.wav")),
        ("Open Hat", "OH", L("oh", "Hat Open.wav")), ("Ride", "CY", L("rd", "Ride.wav")),
        ("Snare 2", "SD", L("sd", "0Snarderum-02.wav")), ("Low Tom", "TM", L("lt", "Tom L-01.wav")),
        ("High Tom", "TM", L("ht", "Tom H-01.wav")), ("Crash", "CY", L("cr", "Crash.wav")),
        ("Cowbell", "PC", L("cb", "Cowbell.wav")), ("Conga High", "PC", L("perc", "Conga H-01.wav")),
        ("Conga Low", "PC", L("perc", "Conga L-01.wav")), ("Cabasa", "SK", L("sh", "Cabasa.wav")),
        ("Tambourine", "SK", L("tb", "Tambourine.wav")),
    ], None),
    ("DMX", "DMX", "Oberheim DMX", [
        ("Kick", "BD", D("bd", "Bassdrum-01.wav")), ("Snare", "SD", D("sd", "Snaredrum-01.wav")),
        ("Mid Tom", "TM", D("mt", "Tom M.wav")), ("Clap", "CP", D("cp", "Clap.wav")),
        ("Rimshot", "RS", D("rim", "Rim Shot.wav")), ("Closed Hat", "CH", D("hh", "Hat Closed.wav")),
        ("Open Hat", "OH", D("oh", "Hat Open.wav")), ("Ride", "CY", D("rd", "Ride.wav")),
        ("Kick 2", "BD", D("bd", "Bassdrum-02.wav")), ("Snare 2", "SD", D("sd", "Snaredrum-02.wav")),
        ("Low Tom", "TM", D("lt", "Tom L.wav")), ("High Tom", "TM", D("ht", "Tom H.wav")),
        ("Crash", "CY", D("cr", "Crash.wav")), ("Cabasa", "SK", D("sh", "Cabasa.wav")),
        ("Tambourine", "SK", D("tb", "Tamborine.wav")), ("Timbale", "PC", D("-perc", "Timbale M.wav")),
    ], None),
    # The sample-pack kits, regrouped from the user's packs: three genre kits, a bank of kicks and a bank of bass hits.
    ("FRC", "FRNC", "Frenchcore", [
        ("Kick F1", "BD", "old:FRC/F1.wav"), ("Snare", "SD", "old:FRC/SD.wav"), ("Kick E1", "BD", "old:FRC/E1.wav"),
        ("Perc 1", "PC", "old:FRC/PC1.wav"), ("Perc 2", "PC", "old:FRC/PC2.wav"), ("Closed Hat", "CH", "old:FRC/CH.wav"),
        ("Open Hat", "OH", "old:FRC/OH.wav"), ("Shaker", "SK", "old:FRC/SHK.wav"),
    ], None),
    ("HTK", "HTK", "Hardtek", [
        ("Kick 36", "BD", "old:HTK/K36.wav"), ("Snare", "SD", "old:HTK/SD.wav"), ("Kick 48", "BD", "old:HTK/K48.wav"),
        ("Perc 1", "PC", "old:HTK/PC1.wav"), ("Perc 2", "PC", "old:HTK/PC2.wav"), ("Closed Hat", "CH", "old:HTK/CH.wav"),
        ("Open Hat", "OH", "old:HTK/OH.wav"), ("Sub Kick", "BD", "old:HTK/SUB.wav"),
    ], None),
    ("DNB", "DNB", "Drum and Bass", [
        ("Kick Damn", "BD", "old:DNB/DMN.wav"), ("Snare", "SD", "old:DNB/SD.wav"), ("Kick Break", "BD", "old:DNB/BRK.wav"),
        ("Kick Crime", "BD", "old:DNB/CRM.wav"), ("Kick Rack", "BD", "old:DNB/RCK.wav"), ("Closed Hat", "CH", "old:DNB/CH.wav"),
        ("Open Hat", "OH", "old:DNB/OH.wav"), ("Shaker", "SK", "old:DNB/SHK.wav"),
    ], None),
    ("KICK", "KICK", "Kick Bank", [
        ("Kick F1 A", "BD", "old:FCK/F1A.wav"), ("Kick F1 B", "BD", "old:FCK/F1B.wav"),
        ("Kick G1 A", "BD", "old:FCK/G1A.wav"), ("Kick G1 B", "BD", "old:FCK/G1B.wav"),
        ("Kick E1", "BD", "old:FCK/E1.wav"), ("Kick E2", "BD", "old:FCK/E2.wav"),
        ("Kick D2", "BD", "old:FCK/D2.wav"), ("Kick Hard", "BD", "old:FCK/L10.wav"),
        ("Kick Soft", "BD", "old:MIX/L11.wav"), ("Kick 49", "BD", "old:MIX/K49.wav"),
        ("Kick 50", "BD", "old:MIX/K50.wav"), ("Kick Acoustic", "BD", "old:MIX/KAC.wav"),
        ("Kick Rack", "BD", "old:MIX/RACK.wav"),
    ], None),
    ("BASS", "BASS", "Bass Hits", [
        ("Bass Reese", "BASS", "old:BAS/REES.wav"), ("Bass Dark", "BASS", "old:BAS/DARK.wav"),
        ("Bass Cerbera", "BASS", "old:BAS/CERB.wav"), ("Bass Crystal", "BASS", "old:BAS/CRYS.wav"),
        ("Bass Dro", "BASS", "old:BAS/DRO.wav"), ("Bass Vanished", "BASS", "old:BAS/VANI.wav"),
        ("Bass Saw", "BASS", "old:BAS/SAW.wav"), ("Bass Spinz", "BASS", "old:BAS/SPNZ.wav"),
        ("Bass Bubble", "BASS", "old:MIX/BUBL.wav"), ("Bass Live", "BASS", "old:MIX/LIVE.wav"),
        ("Bass Acoustic", "BASS", "old:MIX/ACOU.wav"),
    ], None),
]

LONG = {("TR808", "Kick Long"): 1.8, ("TR808", "Cymbal"): 1.8, ("TR909", "Crash"): 1.5, ("TR909", "Ride"): 1.5, ("TR909", "Open Hat"): 0.8}


def build(tdm_dir, old_dir):
    shutil.rmtree(KITS, ignore_errors=True)
    for kit, label, title, samples, defaults in KIT_TABLE:
        for name, role, src in samples:
            kind, path = src.split(":", 1)
            base = tdm_dir if kind == "tdm" else old_dir
            a = load(os.path.join(base, "machines" if kind == "tdm" else "", path))
            a = level(trim(a, role, LONG.get((kit, name))), role)
            write(os.path.join(KITS, kit, name + ".wav"), a)
            print("%-5s %-14s %-4s %5.2fs  peak %6.1f dBFS" % (kit, name, role, len(a) / FS, db(np.abs(a).max())))


def kotlin():
    lines = []
    for i, (kit, label, title, samples, defaults) in enumerate(KIT_TABLE):
        names = ", ".join('"%s"' % n for n, _, _ in samples)
        d = ", ".join(str(x) for x in (defaults or list(range(8))))
        lines.append('    %s("%s", "%s", listOf(%s), listOf(%s))%s' % (kit, label, title, names, d, "," if i < len(KIT_TABLE) - 1 else ";"))
    src = open(KITS_KT).read()
    a, b = src.index("    // <generated kits>"), src.index("    // </generated kits>")
    open(KITS_KT, "w").write(src[:a] + "    // <generated kits> (tools/build-kits.py)\n" + "\n".join(lines) + "\n" + src[b:])


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--tdm", required=True, help="a checkout of geikha/tidal-drum-machines")
    ap.add_argument("--old", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "kit-sources"), help="the previous kits folder (606/, FRC/, ...)")
    args = ap.parse_args()
    build(args.tdm, args.old)
    kotlin()
