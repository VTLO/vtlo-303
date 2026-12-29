<p align="center">
  <img src="assets/banner.svg" alt="VTLO 303: a robot totem between two speaker stacks" width="100%">
</p>

<p align="center">
 <a href="assets/guide.mp4" title="Begineer's Guide for Quick Edit"><img src="assets/guide.webp" width="640" alt="Begineer's Guide for Quick Edit"></a>
</p>

<p align="center">
  <a href="assets/live-set.mp4" title="Easy way User's Manual"><img src="assets/live-set.webp" width="640" alt="Easy way User's Manual"></a>
</p>

# VTLO 303_

**VTLO 3O3** is a standalone, offline studio built around the TB-303: two bass lines, a **WOBBLE**
synth for dubstep and drum and bass, a **VOXSYNTH** that plays your voice back as a synth, a **DRUMS** page with two layers and a library of twelve kits (TR-606, 808, 909, 707, 505, LinnDrum, DMX and sample-pack kits), a **DLOOPER** page that plays audio loops locked to the tempo (amen breaks, drum and bass, ten more free drum loops, your own files), a sampler, six tempo-synced master effects, a **MASTER** page for mastering the output and a 16-pad loop-recording deck,
all on one transport, with a **BRAIN** that evolves the bass lines and drum grooves while they play (no models to download, nothing online). Two built-in **live sets** (UK Drum & Bass at 170 BPM, Hardtekno Tribe at
155 BPM) come with eight scenes each. It runs as an **Android app** and as a **Windows / Linux
desktop app**; the **browser** version is the TB-303 bass line synth with the two videos. Download
the ready-made builds from the [latest release](../../releases/latest) or from
[`downloads/`](downloads/).

The app opens on a 3D jigsaw sphere that comes apart over two live diagrams, a cam sequencer and the flow around a cylinder. A tap or click skips it.

## Interface

The apps share one look, light grey device cards with a title bar, an orange power dot, cyan value arcs and yellow for what is on, over dark sequencer and clip areas; **orange** for what is on or selected,
**teal** for values and the playhead, **pink** for emphasis (an accented hit, a clip) and a periwinkle for audio.
Flat surfaces and thin edges, every panel with a title bar and a power dot, knobs with a value arc and the number underneath.

- **Level meters**: each instrument's switch in the top bar carries a slim meter (teal, yellow near the top, pink at the clip),
  so you can see who is loud while you set the gain.
- **Live visualiser** under every page, moving with the music: stereo master meters with peak hold (0 to -48 dB), a spectrum
  analyser on a logarithmic frequency axis (the whole mix filled in teal, the page's own instrument outlined in orange,
  peak caps), an oscilloscope of that instrument (the whole mix on FX) and the rhythm: four beat lamps pulsing on the
  beat, the bar and beat count, the tempo and the 16 steps of the bar.
- **Filter display** on WOBBLE: the 24 dB low-pass over a logarithmic frequency axis, with the closed (orange) and open (pink)
  positions and the live curve (teal) sweeping with the LFO on the beat, cutoff handles included.
- **High resolution**: everything is drawn as vectors at the window's real pixel size (no bitmap scaling), with quality
  rendering and fractional text metrics, so it stays sharp on 4K and high-DPI screens at any window size. The videos are
  1920 x 1080, recorded with the interface rendered natively at that size, and the screenshots here are 2000 px wide.
- **Live bar**: SET loads a set, the scene pads 1-4 switch every instrument together.

<p align="center">
  <img src="assets/screens/wobble.png" width="49%" alt="WOBBLE page: knobs, sequencer, live filter display">
  <img src="assets/screens/drums.png" width="49%" alt="DRUMS page: two layers, any sound of any kit on every track">
  <img src="assets/screens/fx.png" width="49%" alt="FX page: six effects as rack devices">
  <img src="assets/screens/deck-drums.png" width="49%" alt="DRUMS with the 16-pad deck open">
  <img src="assets/screens/dlooper.png" width="49%" alt="DLOOPER page: four lanes of audio loops locked to the tempo">
  <img src="assets/screens/master.png" width="49%" alt="MASTER page: EQ, compressor, saturation, stereo, limiter and loudness meters">
</p>

## TB-303 processing unit
> [!IMPORTANT]
> **How the original machine thinks, and where each part lives in this code.** The TB-303 is a
> small computer driving an analog voice: a µPD650C microprocessor reads a pattern memory, steps
> through it on a tempo clock and sets a pitch (CV) and a gate that feed a VCO, VCF and VCA. VTLO 3O3
> keeps that signal path block for block, and the reworked by MLOPS processing synths of this app reuses the same processing chain with a
> different voice.

<p align="center">
  <a href="assets/tb303/processing-unit.png"><img src="assets/tb303/processing-unit.png" width="900" alt="The TB-303 block diagram with its eight blocks highlighted and mapped to VTLO 3O3 code"></a>
</p>

| # | TB-303 block | In VTLO 3O3 |
|---|---|---|
| 1 | µPD650C microprocessor | `AcidEngine.advanceStep`: 16-step sequencer on the audio sample counter, swing, gate length |
| 2 | CMOS memory IC3-5 | `PatternBank`: 16 patterns of 16 steps (note, gate, accent, slide) |
| 3 | Latch, D/A, slide, CV / GATE | `SynthVoice.noteOn` / `noteOff`, RC glide on slid steps |
| 4 | VCO | `Voice303` saw / square (PolyBLEP, 4x oversampled); `WobbleVoice` round wavetables plus a sine sub |
| 5 | VCF | Diode-ladder model in `Voice303`; 24 dB state-variable filter with a tempo-synced LFO in `WobbleVoice` |
| 6 | VCA + envelope generator | amp and accent envelopes, the sweep capacitor that stacks accents, declick |
| 7 | Switch board | the step grid, keyboard and pads (`StepCell`, `NoteStep`, `KeyboardView`, `PadDeck`) |
| 8 | Tempo oscillator and divider | `StudioEngine` beat clock, shared tempo and swing, tempo-synced effects |

<details>
<summary><b>The 1982 service notes</b> (specifications, schematics, block diagram, IC data)</summary>

<br>

| | |
|---|---|
| <a href="assets/tb303/01-service-notes-cover.png"><img src="assets/tb303/01-service-notes-cover.png" width="420" alt="TB-303 service notes cover with the specifications"></a><br>Service notes, first edition: specifications | <a href="assets/tb303/04-block-diagram.png"><img src="assets/tb303/04-block-diagram.png" width="420" alt="TB-303 block diagram"></a><br>Block diagram |
| <a href="assets/tb303/02-main-board-analog.png"><img src="assets/tb303/02-main-board-analog.png" width="420" alt="Main board: VCO, VCF, VCA, envelope, power supply"></a><br>Main board, analog side: VCO, VCF, VCA, envelope, power | <a href="assets/tb303/03-main-board-cpu-switch.png"><img src="assets/tb303/03-main-board-cpu-switch.png" width="420" alt="Main board and switch board: the µPD650C and the pattern memory"></a><br>Main board and switch board: µPD650C, memory, LEDs and keys |
| <a href="assets/tb303/05-ic-pinouts.png"><img src="assets/tb303/05-ic-pinouts.png" width="420" alt="IC pinouts and the µPD650C port description"></a><br>IC data: µPD650C ports, logic and analog chips | <a href="assets/tb303/06-service-notes-parts.png"><img src="assets/tb303/06-service-notes-parts.png" width="420" alt="Service notes: specifications and parts list"></a><br>Specifications and parts list |

The scans are from the Roland TB-303 service notes (Feb. 19, 1982) and belong to Roland; they are
reproduced here only to document how the original works.

</details>

## Quick start

1. **Install** from [`downloads/`](downloads/): the APK on Android 8.0+, `VTLO-3O3-Setup-windows-x64.exe` on Windows 10/11 (the Linux packages and the browser zip are there too). Nothing else to install, nothing to sign in to.
2. **Open the app.** The short guide shows itself the first time (twelve pages, in French; the **?** button in the top bar replays it).
3. **Press RUN** (Space on the computer). Everything starts on one transport. Load a **LIVE** / **SET** to hear a full track at once.
4. **Put notes in a bass line**: tap a step, pick its note on the keyboard, add ACCENT or SLIDE. Or press RANDOM or PRESET.
5. **Evolve it with BRAIN** (see below) while it plays, and bring the line back with UNDO.
6. **Record loops**: knob movements on the synths, drum takes on DRUMS (see below).
7. **Save** the project (`.vtlo`) or **EXPORT** a loop as WAV.

### Loops: knob automation and drum takes

**Knob automation** (BASS 1, BASS 2, WOBBLE, VOXSYNTH). The **MOTION** switch turns the recorded movements on or off. **REC** starts the transport if needed and a loop of **4 or 8 steps**: hold and turn any knob and what you do is written into the loop, knob by knob, while the others keep playing. Press REC again to finish. A recorded knob shows a red dot and moves on its own; holding it overrides its lane. **CLEAR** erases the movements. Tempo and swing are shared by the whole studio and are not recorded.

**Drum loops** (DRUMS, one slot per layer). **REC** (**REC LOOP** on Android) records what the layer plays, pattern, pads and the loop already running, for 4 or 8 steps from the next loop boundary. The take then plays in the **LOOP** slot beside the sequencer, so you can clear the pattern, change kit and build a new beat over it. The loop keeps the sounds it was recorded with and follows the tempo. Recording again while LOOP is on stacks the new hits on the old ones.

Both are saved in the project and included in that page's WAV export. Loading a live set switches them off without erasing them.

### BRAIN: evolving a line while it plays

BRAIN is the last pad of the UTILITY panel on every bass screen (BASS 1, BASS 2, WOBBLE, VOXSYNTH) and on both drum layers. It rewrites the selected pattern in place, on the step grid, so the rest of the studio keeps playing. **UNDO** brings the previous version back, and the studio stays fully offline: it is plain code in the engine, with no model to download.

| On the basses | What it does |
|---|---|
| **MORPH** | Moves the line toward the pattern you copied with COPY (or toward the next pattern of the bank if you copied nothing): about a third of the steps that still differ per press, so a few presses land on it. |
| **MUTATE** | Changes a few steps: new notes taken from the line's own notes (sometimes an octave away), accents, slides and gates. **MUTATE+** is the wild version. |
| **CONTINUE** | Keeps steps 1 to 8 and answers them with a new second half, drawn from the line itself and from the built-in acid lines, then snapped to the line's notes. Put a few notes in steps 1 to 8 first. |

| On the drums | What it does |
|---|---|
| **GHOST** | Adds quiet hits between the hits on the hats, rim and clap, and moves some accents. Kick and snare are never touched. |
| **FILL** | Turns the last four steps into a snare and tom roll that ends on a clap. |
| **THIN** | Drops about a third of the hats, percussion and toms, to open the groove up for a break. |

A good way to play it live: copy a line, change it, and MORPH back and forth between the two while MUTATE keeps it alive; use CONTINUE when you want an answer to a phrase you just played.

## The "Live act ? Always ready in my pocket"version (`android/`)

<img src="assets/vtlo-coin.gif" width="96" align="right" alt="VTLO two-faced coin emblem">

**VTLO 3O3** is a standalone, fully offline studio for Android: two TB-303 bass
lines, a wobble bass synth, a voice-to-synth, a drum machine with two layers and twelve kits, a sampler, a master effects rack and a mastering section on nine
screens you swipe between (or pick with the tabs at the top: BASS 1, BASS 2, WOBBLE, VOXSYNTH,
DRUMS, DLOOPER, SAMPLER, FX, MASTER). Native Kotlin, no WebView, no
third-party libraries; it targets **Android 17 (API 37)** and runs on
Android 8.0 (API 26) and newer. Permissions: foreground service and
notifications (background playback) and the microphone, which is only asked
for the first time you press REC.

**BUILT IN Studio**
- One transport: RUN on any screen starts all seven instruments on the same
  sample, and they share tempo and swing, so they stay locked. The B1, B2, WB, VX,
  D1, D2 and SMP ON/OFF buttons take a part out of the mix without stopping it.
- BASS 2, WOBBLE, VOXSYNTH and DRUMS layer B are independent instruments with their own patterns,
  sounds and settings. Everything starts with empty patterns.
- **WOBBLE** (dubstep, drum and bass, reese): a monophonic synth built on round
  waveforms (OSC pad: sine, triangle, rounded square, rounded saw, two oscillators
  slightly detuned, plus a sine SUB an octave below that bypasses the filter). A
  resonant 24 dB low-pass is swept by a **tempo-synced LFO**: RATE picks the note
  division (1 bar down to 1/32, with triplets), DEPTH how far the filter closes (up to
  six octaves), the LFO pad the shape (sine, triangle, square, saw down, saw up); the
  wobble restarts on every bar so it always lands on the beat. GLIDE is the slide time,
  RELEASE the note length. Same 16-step sequencer as the basses (accent, slide,
  octaves), wobble presets, pads on a low F, WAV export.
- **BRAIN** (bass and drum screens): MORPH, MUTATE and CONTINUE for the bass lines, GHOST, FILL and THIN for the
  drum grooves, all in plain Kotlin and fully offline (see Quick start). The `engine` tests cover them
  (`PatternBrainTest`, `DrumGrooveTest`).
- **Live sets and scenes**: two complete tracks are built in. **SET** (desktop strip) or
  **LIVE** (Android) loads one into the whole studio, replacing patterns A1 to A8 of every
  instrument, with its own tempo, kits and sounds:
  - **UK Drum & Bass**, 170 BPM, F minor: two-step drums on the DNB kit (kick on 1 and the
    "and" of 3, snare on 2 and 4 with ghost notes, shuffled hats), an 808 layer for the drop,
    a rolling WOBBLE sub that turns into a wobble in the drop, 303 stabs with delay.
  - **Hardtekno Tribe**, 155 BPM, A minor: a driven four-on-the-floor kick on the HTK kit
    with a long sub boom, off-beat open hats, 909 toms in 3 + 3 + 2, the BASS 2 acid line,
    a square sub on BASS 1 and dark WOBBLE stabs with a fast filter LFO.
  - Eight **scenes** (A1 to A8 on every instrument): 1 intro, 2 groove or tribe, 3 drop,
    4 build (snare roll, sub cut), 5 fill, 6 break, 7 outro. The strip's scene pads 1 to 4
    (Alt+1..8 on the keyboard, the LIVE menu on Android) move every instrument to the same
    scene together; each one switches at the end of its own bar, so a drop lands on the bar
    line. Everything else stays playable on top: filters, WOBBLE rate and depth, effects
    (beat repeat into the drop), kit changes, the pad deck.
- **VOXSYNTH** (voice to synth): sing a phrase, get the same melody on a synth, looping in time with the rest.
  Press **REC VOICE** (the transport starts if it is stopped, a click plays): after a count-in of at least a beat,
  you sing 1, 2 or 4 bars into the microphone. The voice is tracked with the YIN pitch algorithm, cut into notes
  (a note ends when you stop or your pitch moves by more than a semitone and stays there), quantised to the
  sixteenth-note grid of the studio tempo with the input and output latency taken off, and moved by whole octaves into
  the synth's range. Long notes are tied (slides), the loudest onsets are accented. The result is written into the synth's
  step patterns, one per bar, chained, so you can keep editing it step by step, and the piano roll shows your pitch curve
  behind the notes. The synth is the round-wave voice of WOBBLE with a lead preset (round saw, short echo, no wobble until
  you ask), so every knob there works here. Needs a microphone (Android asks for the permission the first time).
- **One DRUMS page, two layers, twelve kits**: LAYER A and LAYER B (the D1 and D2 switches of the mix strip) share the page, each with
  its own patterns, sounds and pads. Every track can play **any sound of any kit**: the KIT drop-down picks the kit and
  the SOUND drop-down one of its sounds (ALL TRACKS puts one kit on the whole machine). The library has roughly 150
  named sounds (Kick, Snare, Clap, Rimshot, Closed Hat, Open Hat, Low / Mid / High Tom, Cowbell, Crash, Ride...):
  the classic machines **TR-606, TR-808, TR-909, TR-707, TR-505, LinnDrum and Oberheim DMX**, then **Frenchcore**,
  **Hardtek** and **Drum and Bass** kits, a **Kick Bank** (thirteen tuned kicks) and **Bass Hits** (eleven
  sustained bass sounds to play pitched). The presets set tempo, kit and groove. `tools/build-kits.py` rebuilds the library.
  The classic machine samples come from the community collection
  [tidal-drum-machines](https://github.com/geikha/tidal-drum-machines) (one-shots of vintage hardware; the collection states no
  licence, so check it before redistributing); the sample-pack kits come from packs supplied for this project.
- **Mastered levels**: every sound is levelled by its role (kick, snare, tom, clap, rim, hats, cymbal, percussion,
  shaker, bass) with a peak and an RMS ceiling, so all kits sit at the same loudness; a test checks every sound.
- **DLOOPER**: four lanes of audio loops locked to the studio tempo. Each lane takes a loop from the library: **amen breaks**
  (the Amen Break, the four-bar Amen Full and four edits: two chops, a roll and a jungle cut), **drum and bass loops** at 174 BPM
  (Two-Step, Roller, Liquid, Jump-up, played from the Drum and Bass kit), **ten more free drum loops** (Breakbeat, five Arovane
  beats, Compus, two Percussion loops, Mehackit Beat) and **your own** with ADD LOOP (WAV, AIFF or AU on the desktop, any audio
  file on Android; the app guesses the number of bars and BARS corrects it). PLAY starts a lane at the next bar and STOP is
  immediate. The tempo is the studio's: BPM - / + change it, TEMPO sets it to the loop's own. **SLICE** keeps the pitch (the loop is cut
  into 1/8, 1/16 or 1/32 notes, each started on the beat); **TAPE** resamples like a turntable. LEVEL, PAN, a DJ FILTER (low-pass
  left, high-pass right), SPEED (half, normal, double), SLICE size, BARS and SHIFT (rotates the loop by 16th notes) shape each lane; the
  waveform shows the slices and the playhead. Loops you add stay in the library for the next launch and travel inside projects.
  The built-in loops come from Sonic Pi's sample folder (Creative Commons 0: freesound uploads credited in its README, and the Arovane
  beats donated under CC0); `tools/build-loops.py` rebuilds the library.
- **Blank start, projects**: the app always starts blank (empty patterns, factory knobs, empty sampler and lanes): nothing is
  restored from the last session. **FILE** keeps the work on purpose: *Save project* writes one `.vtlo` file (patterns, sounds,
  settings, pad loops, sampler audio, the loops you added, the mastering chain, the effects), *Open project* brings it back, *New
  project* clears everything. Interface preferences (orientation, open pad decks, the first-run guide) are the only thing remembered.
- **MASTER page**: the mastering of the output, in a chain of five blocks you can switch on and off, with
  live displays. **EQ** (low cut, low shelf, mid bell with a sweepable frequency, high shelf) drawn as a curve over the
  spectrum of the mix; a **compressor** (threshold, ratio, attack, release, makeup, parallel mix) with its transfer curve, the
  live input riding on it and the gain reduction history; **saturation** (drive and tone); **stereo** width with mono bass and a phase
  correlation meter; a **limiter** (push into a ceiling, no latency). **OUTPUT** gain, peak meters with hold and **loudness in
  LUFS** (momentary, integrated, and a one-minute graph with the -14 streaming and -9 club targets). Presets GLUE, CLUB, WARM,
  LOUD and FLAT start you off; BYPASS compares with the untouched mix. The settings are part of the project.
- **Gain staging**: every 606/808/909 sample used to be normalised to 0 dBFS, so a
  single groove already peaked at about -0.2 dBFS and the sum with a bass line hit the
  limiter. Samples are now levelled by role (kick, snare, hats...) with an RMS ceiling,
  the drum and bass engines have 1.6 dB / 4 dB less gain and the studio sum has 2.5 dB of
  trim: the default mix (303 plus 909 House) peaks around -2 dBFS instead of 0 dBFS, with
  room to raise the volume knobs.
- **FX page**: six master effects in series on the whole mix, each with an ON
  switch and four knobs, part of the project.
- **Pad deck** (optional, per page): the slim `▲ PADS` handle under BASS 1/2, WOBBLE,
  VOXSYNTH, DRUMS (either layer) and SAMPLER opens a 4 x 4 grid of rubber pads styled after a hardware
  clip controller (cream body, red inline wordmark, a "VTLO Mod. V2.0" nameplate).
  Play the instrument by hand (drums and sampler: pads 1-8 are the tracks, 9-16 the
  same with accent; bass: chromatic notes, OCT -/+ to move the range). Arm **REC**
  and tap a rhythm in: the first tap starts the transport and fills a **loop of
  8 or 16 bars** locked to the tempo, overdubbing on every lap. QUANT snaps taps to
  16ths, LOOP mutes or plays the recorded loop, UNDO removes the last pass, CLEAR
  empties it, CLICK adds a metronome. Each instrument has its own loop, part of
  the project; hidden or shown per page. Playback is sample-accurate.
- Orientation option in the top bar: LANDSCAPE (default), PORTRAIT or AUTO
  ROTATE, remembered between launches. Landscape fits every control of a
  screen on one display, scaled to the window; portrait scrolls. Large screens
  (where Android 16+ ignores orientation requests) follow the window's shape.
- Background playback in a `mediaPlayback` foreground service with a
  MediaSession: stop from the notification, lock screen, headset or Bluetooth
  buttons, or by swiping the app away. Audio focus is respected and playback
  stops when headphones are unplugged.
- WAV export (24-bit, 48 kHz) of either part through the system file picker.
- Edge-to-edge, predictive back, resizable windows; TalkBack can operate every
  control.

**Bass lin3rz**
- TB-303 vox modelled by MLOPS finetuned by real Roland tb303 circuits's measurements: PolyBLEP saw/square, 44 Hz
  pre-HP, 4-pole diode-ladder model with 150 Hz feedback HP and soft-clipping
  feedback, post 24 Hz HP / 14 Hz all-pass / 7.5 Hz notch, calibrated
  cutoff/env-mod curves, 200 ms accent decay, 60 ms RC slide.
- Accent "sweep" circuit: consecutive accents stack, resonance sets the leak.
- Oscillator and filter run 4× oversampled with a 12th-order anti-aliasing
  decimator (aliasing below −110 dB in tests).
- Slide uses hardware semantics (slide on a step glides into the next one).
- 16 patterns (2 banks × 8) with per-pattern length, presets, random,
  copy/paste, undo; pattern changes are queued to the end of the loop.

**Drum machine**
- Twelve kits (see DRUMS above), eight tracks: kick, snare, tom, clap, rim,
  closed hat, open hat, cymbal by default. Put one kit on the whole machine with ALL TRACKS,
  or pick the kit and the sound of each track with the KIT and SOUND drop-downs.
- Samples are converted once to the device's native rate with a
  Kaiser-windowed sinc (≈100 dB SNR) and cached; retuned tracks use 4-point
  Hermite interpolation.
- 8×16 step grid with per-step accent (long-press), per-track level, tune
  (±12 semitones), decay, pan and mute, closed-hat choke of the open hat, and
  click-free retriggering. 16 patterns, presets, random, copy/paste, undo.

**Sampler**
- Eight pads. Record from the microphone (unprocessed source where the device
  offers it, up to 30 s, live waveform and level meter; silence is trimmed and
  the take normalized), or load any audio file the device can decode (WAV, MP3,
  AAC/M4A, OGG, FLAC…). On first run the pads hold sounds from the bundled kits.
- Per-pad effects: level, tune (±24 semitones), start/end trim (knobs or drag
  the markers on the waveform), attack, decay, reverse, one-knob low-pass /
  high-pass resonant filter, bit-crusher (16 → 3 bits with sample-rate
  reduction), drive, pan and an effects send into the master delay and reverb.
  NORMAL normalizes a pad, ERASE clears it, MUTE silences it in the sequence.
- 16-step sequencer per pad with accents, 16 patterns; pad audio is stored in
  app storage as 32-bit float WAV, settings and patterns in preferences.
- Recording stops whenever the app leaves the foreground.

**Shared**
- Sequencers are clocked by the audio sample counter (sample-accurate).
- Overdrive, tempo-synced ping-pong delay, FDN reverb and soft limiter per
  part, plus a limiter on the mix.
- Low-latency float `AudioTrack` at the device's native rate, real-time
  thread, buffer auto-grows on underruns.

**Modules**: `engine` (plain Kotlin/JVM: all three sound engines, sequencers,
effects, WAV I/O, resampler and the studio mixer, shared with the desktop
app), `core` (Android audio output, transport, service, widgets, pager),
`drums` (kits, drum screen), `sampler` (recorder, file decoder, sampler
screen), `app` (bass line screen, the activity), `desktop` (Windows app).

**Build**
```bash
cd android
./gradlew testDebugUnitTest assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```
Requires JDK 17+ and the Android SDK with `platforms;android-37.0` and
`build-tools;37.0.0`. Release builds are minified and signed with
`keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`)
if present, otherwise with the local debug key. CI builds the APK on every push
(see the "Android APK" workflow artifact `vtlo-3o3-apk`).

### Master effects (FX page)

Six effects, in this chain order, act on the whole mix just before the limiter.
All are in `android/engine` (`com.vtlo.fx`), pure Kotlin shared by Android and desktop,
and each switches in and out with a short crossfade.

| Effect | What it does | Knobs |
|---|---|---|
| **Beat Repeat** | Captures the last slice of the mix when switched on and loops it, locked to the studio tempo; the live signal returns on release | GRID (1/2 to 1/32), GATE, DECAY, MIX |
| **Warble** *(original)* | Worn tape: slow wow and fast flutter bend the pitch, a random drift keeps it from repeating, HEAT adds saturation and rolls off the highs | WOW, FLUTTER, HEAT, MIX |
| **Vowel** *(original)* | A talking filter: three resonant band-passes on the formants of A, E, I, O, U, swept by an LFO (opposite phase left and right) | VOWEL, RATE, DEPTH, MIX |
| **Flanger** | Swept comb filter with feedback, quadrature LFO per channel | RATE, DEPTH, FEEDBACK, MIX |
| **Chorus** | Three detuned voices per channel with Hermite-interpolated delays | RATE, DEPTH, SPREAD, MIX |
| **Ghost** *(original)* | Reverse echoes: overlapping windowed grains read the signal backwards, fed back so repeats reverse again | TIME, FEEDBACK, TONE, MIX |

**Tempo sync.** Each effect except Beat Repeat (always locked) has a SYNC switch. With
it on, the speed or time knob (RATE, or TIME for Ghost) becomes a note-length selector
(8 bars down to 1/16 for the sweeps; 1/16 to 1/2 for Ghost's echo) and the LFOs lock
to the transport position, so every sweep starts on a bar line. The free value and the
note length are remembered separately, so switching loses nothing.

The effects apply live to the master bus; WAV exports render each instrument on its own, without them.

### Emblem

Both the Android studio and the Windows app show the two-faced VTLO coin
(robot on one side, winking smiley on the other) flipping continuously in the
upper-right corner of every screen. It is purely decorative: it takes no
taps, clicks or focus, is hidden from screen readers, and on Android it holds
still when system animations are turned off.

## VTLoopz, the DJ booth (`android/loopz-*`)

A second app in the same repository: two decks with vinyl turntables, a Pioneer-style mixer in the middle, scrolling
waveforms, BPM detection with **auto sync**, a track library, an editable effects rack and a mastering suite. One scene
(`loopz-ui`) is drawn through a tiny graphics interface, so the Windows/Linux app (Swing) and the Android app (Canvas) are
the same pixels and the same controls.

<p align="center"><img src="assets/loopz/banner.webp" alt="VTLoopz animated banner" width="100%"></p>

![The booth](assets/loopz/booth.jpg)

- **Empty decks at launch.** The library holds four tracks by VTLO (PACTK) only: *Cyclone* parts 1, 3, 4 and 5
  (from [soundcloud.com/pactkhardtekno](https://soundcloud.com/pactkhardtekno), published by the artist under CC BY-NC-SA;
  part 2 is not published there). Everything else is yours. **ADD TRACKS** (MP3, WAV, AIFF; on Android any audio file) adds
  files to the library, and on the desktop you can also **drop files on a deck** (left half of the window: deck A, right
  half: deck B). Your library is remembered between launches.
- **Vinyl.** Motor spin-up and brake, platter touch and scratch, pitch fader (8, 16 or 50 %), cue and preview, 8 hot cues,
  auto loops, beat grid.
- **BPM and sync.** Each track is analysed when it is added (tempo and first beat). SYNC matches tempo and lines up the beats;
  AUTO SYNC does it by itself when a deck starts next to one that is playing.
- **Mixer.** Trim, three-band EQ with kill, colour filter, channel faders, crossfader (smooth or sharp), master level and
  balance, meters.
- **STUDIO page** (top bar):
  - *FX rack*, editable: echo, reverb, flanger or roll; time division; depth; feedback (repeats, size, gate); tone of the
    effect sound; mix; and where it is inserted: master, deck A or deck B.
  - *Mastering suite* on the master bus: three-band EQ, compressor (threshold, ratio, attack, release, make-up, gain
    reduction meter), saturation drive, stereo width, look-ahead limiter with ceiling, output gain, level meters and four
    presets (FLAT, CLUB, WARM, LOUD).

![Studio page](assets/loopz/studio.jpg)

**Full screen.** The scene adapts to the screen: on Android in landscape and on Windows or Linux in full screen (`F11` or `Alt+Enter`, `Esc` to leave) the design widens to the shape of the display (up to about 2:1), the mixer, waveform strip and library take the extra room, and a camera cut-out is kept clear.

![Full-screen layout](assets/loopz/booth-wide.jpg)

Keys: `Q W E` = CUE PLAY SYNC of deck A, `I O P` = deck B, `Z X` = crossfader, arrows and Enter use the library.
The guide and an animated intro (a puzzle that assembles the VTLO coin) are shown at each launch; GUIDE and INTRO in the top
bar bring them back.

### How it works, in drawings

Blueprint-style 3D renderings, no text (made by `tools/loopz-render`, three.js in headless Chromium).

| | |
|---|---|
| ![](assets/loopz/anatomy.webp) exploded turntable | ![](assets/loopz/scratch.webp) scratching |
| ![](assets/loopz/bpm-detect.webp) beat detection | ![](assets/loopz/bpm-sync.webp) BPM sync |
| ![](assets/loopz/mixer.webp) the mixer | ![](assets/loopz/signal-path.webp) signal path |

Build and run: `cd android && ./gradlew -PdesktopOnly :loopz-desktop:run`; packages with
`loopz-desktop/packaging/build-portable.sh` (Windows installer) and `build-linux.sh` (tar.gz and .deb);
Android: `./gradlew :loopz-app:assembleRelease`. Downloads are in `downloads-vtloopz/`.

| Platform | File (`downloads-vtloopz/`) |
|---|---|
| Android 8.0+ (APK) | `VTLoopz-android.apk` |
| Windows 10/11 x64 installer | `VTLoopz-Setup-windows-x64.exe` |
| Linux, Debian/Ubuntu (`sudo apt install ./vtloopz_1.0.0_amd64.deb`) | `vtloopz_1.0.0_amd64.deb` |
| Linux, any distribution (unpack and run) | `VTLoopz-linux-x64.tar.gz` |

Checksums are in `SHA256SUMS`. The desktop builds include their own Java runtime; the APK is signed with a debug key.

## Downloads (`downloads/`)

Ready-to-install builds, committed to the repository (checksums in `SHA256SUMS`):

| Platform | File |
|---|---|
| Android 8.0+ (APK) | `VTLO-3O3-android.apk` |
| Windows 10/11 x64 installer | `VTLO-3O3-Setup-windows-x64.exe` |
| Linux, Debian/Ubuntu (`sudo apt install ./vtlo-3o3_1.7.0_amd64.deb`) | `vtlo-3o3_1.7.0_amd64.deb` |
| Linux, any distribution (unpack and run) | `VTLO-3O3-linux-x64.tar.gz` |
| Browser version for Windows and Linux (launchers included) | `VTLO-303-web-windows-linux.zip` |

The desktop builds include their own Java runtime. The APK is signed with a
debug key, so Android may ask you to allow installs from this source.
Rebuild them with `android/desktop/packaging/build-portable.sh` (Windows),
`build-linux.sh`, `tools/build-web-zip.sh`, and `./gradlew assembleRelease`.

## Windows app (`android/desktop`)

The same studio for the computer: the seven instruments and the FX page on eight screens (tabs
at the top), running the very same `engine` code as the Android app, so they
sound identical. Swing UI drawn to scale like the Android landscape layout
(resize the window freely), Java Sound for output and the microphone, no
third-party libraries.

- **Download**: ready-made installers are in [`downloads/`](downloads/) (see
  below). The "Android APK and Windows app" workflow also publishes
  `vtlo-3o3-windows`, a folder with `VTLO 3O3.exe` and its own Java runtime
  (built with `jpackage`). Unzip anywhere and run; nothing to install.
- **Keys**: Space run/stop, Tab next screen (F1–F8 jump), Alt+1..8 scene, Esc panic, F11 / Alt+Enter full screen; bass line
  keyboard on Z S X D C V G B H N J M , ; sampler pads on Q W E R / A S D F.
  With a pad deck open, `1 2 3 4` / `Q W E R` / `A S D F` / `Z X C V` play its pads (top row
  to bottom row, several keys at once) instead of the page's own keys.
  Right-click a step for gate (bass) or accent (drums, sampler); knobs take
  drag, mouse wheel, and double-click to reset.
- Sampler loads WAV, AIFF and AU and records from the default microphone.
  Projects are `.vtlo` files saved where you choose; the interface preferences, the converted kits and the loops you added live in `%APPDATA%\VTLO 3O3`
  (`~/.vtlo-3o3` elsewhere).

**Build**
```bash
cd android
./gradlew -PdesktopOnly :desktop:run          # run it (any OS with JDK 17+)
./gradlew -PdesktopOnly :desktop:installDist  # jars in desktop/build/install
desktop/packaging/build-portable.sh           # portable Windows zip from Linux (needs mingw-w64)
```
`-PdesktopOnly` skips the Android modules, so no Android SDK is needed.

## Credits and origins

Built from scratch by FreeTekno Lysergic Inspired Tribe Methodology @√T|_o{PACTK}

Copyright IS FOR RETARDED PEOPLE - ENJOY COPYLEFT 🙃🙃🙃