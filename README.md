# Bluebell

An Android app that trains you to name notes by ear, one note at a time.
Everything stays on the phone; the app has no internet permission.

## Install

    ./gradlew installDebug

with the phone plugged in and USB debugging on, or copy
`app/build/outputs/apk/debug/app-debug.apk` to the phone.

## How it trains

- **Play** goes on until you stop. A piano note plays, you name it, you see the answer.
  A wrong answer plays the note again. "Again" replays it before you answer.
- Each note has a skill score from 0 to 1, shown as cells on its key. A quick right
  answer (under 2.5 s) counts fully, a slow or replayed one 0.6, a wrong one 0. Naming
  a note that wasn't played lowers that note's score too.
- Forgetting is expected. A new note loses 20% overnight, so it has to prove itself the next
  day. Each later day it is firm again (after at least 5 answers) halves that loss: 10%, 5%,
  down to 0.6%. A note that drops under 0.5 through misses starts over at 20%.
- Shaky notes come up more often. Firm ones (0.85) come up less but never disappear.
- It starts with F. Once F is firm, the next neighbour joins: E, F#, D#, G, D, G#, C#, A, C, A#, B.
  After that at most two notes are shaky at a time, at least 20 questions apart, so one
  stubborn note doesn't block the rest.
- No answer for 15 s pauses it, with no penalty.
- **Check** is optional: all twelve notes once, 5 s each, answers hidden. It changes nothing
  in the training. Every two weeks or so, before playing, is enough.

Every note plays in one of three octaves (C3 to B5) and in one of two recordings, with a
gliding sound between notes to clear the last one from memory.

## What it is based on

| Study | People | What they did | Result |
|---|---|---|---|
| [Wong et al. 2025](https://doi.org/10.3758/s13423-024-02620-2) | 12 musicians, 8 weeks, 21 h on average | From one note up to twelve, 90% to move on, limited time, hints removed | 7 notes learned on average (3 to 12). Full test of twelve: 14% to 32% right |
| [Wong et al. 2020](https://doi.org/10.3758/s13414-019-01869-3) | 43 adults, 12 to 40 h | From three notes up to twelve | 6 of 43 learned all twelve; gains lasted at least 1 to 3 months |
| [Wong et al. 2020, non-tonal languages](https://doi.org/10.1177/1747021820935776) | 13 adults, 20 h | Personalised computer training | 2 of 13 learned all twelve; average scores improved |
| [Van Hedger et al. 2019](https://doi.org/10.1371/journal.pone.0223047) | 6 adults picked for strong auditory memory, 8 weeks | Speed drills on one target, plus all twelve notes with hints, many instruments | 2 of 6 got near-perfect scores, still high 4 months later; most improved modestly |
| [Bongiovanni et al. 2023](https://doi.org/10.3758/s13414-023-02653-0) | Short training | C against all other notes | Learned quickly, carried over partly to a new instrument, worst to a new octave |
| [Van Hedger et al. 2025](https://doi.org/10.3758/s13421-025-01686-0) | 192 adults | Six note categories, no training programme | Short-term memory for pitch predicted who learned |
| [Cuddy 1970](https://www.researchgate.net/publication/225654514_Training_the_absolute_identification_of_pitch) | Musicians and others | Focus on three notes, or equal weight on nine | Focus worked better for musically experienced listeners |

Read in full: Wong 2025 (methods) and Van Hedger 2019 (methods and main results).
The others were read as abstracts, and Cuddy 1970 only as a search summary.

| In the app | Why |
|---|---|
| Few notes first, then more | All three Wong studies; Cuddy |
| "Is it this one or not?" at the start | Wong 2025, Bongiovanni 2023, Van Hedger 2019 |
| Three octaves from day one | Bongiovanni: octave was the weakest link |
| Feedback on every answer in play | Accuracy training in Van Hedger 2019. Wong 2025 took it away in later levels; here only the check does |
| Speed counts, but no countdown | Wong 2025 used tight limits, Van Hedger 2019 mixed speed drills with unlimited time. Neither tested the limits themselves |
| Gliding sound between notes | This app's version of the noise in Van Hedger 2019; Wong 2025 played 20 s before levels without feedback |
| Jumps of more than an octave in the daily check | Both main studies did this in testing, against relative pitch |

The studies are small, and several come from the same group. No study compared
these methods head to head on modern training lengths, so the exact numbers here
(skill scoring, 0.85, two shaky notes, 20 questions) are this app's own choices.
Not built yet: other instruments, which Van Hedger 2019 trained with.

## The log

Every question goes into `answers.csv` the moment it is answered. To copy it to the computer, with the phone connected over adb:

    adb exec-out run-as dev.bluebell cat files/answers.csv > answers.csv

Uninstalling the app deletes the log. Updating it doesn't.

| Column | |
|---|---|
| `time`, `round` | when it was answered; when its session started (the same for the whole session) |
| `mode` | `play`, `check`, or `listen` (a note played without a question) |
| `notes_learned`, `notes` | how many notes were in play, and which |
| `hints` | whether the answer was shown afterwards |
| `question`, `questions` | position in the session; the total only for checks |
| `replays`, `skill` | times "Again" was pressed; the note's score after the answer |
| `step` | unused, from the first version |
| `midi`, `note`, `octave`, `previous_midi`, `take` | what played, what played before it, which recording |
| `expected`, `answer`, `right` | `none` is "none of these"; an empty answer ran out of time (check) or paused (play, `right` empty too) |
| `response_ms`, `limit_ms` | from the start of the note to the press |
| `output` | `speaker`, `wired` or `bluetooth`; Bluetooth adds delay to response times |

### The raw log

`events.jsonl` keeps everything else, one JSON object a line. `session` matches `round` in the
table, `clock_ms` is for exact gaps between events, and `build` changes with every install, so
answers given under different training rules can be told apart.

| Event | What it holds |
|---|---|
| `app_opened`, `app_left` | full training state, volume, outputs, phone |
| `session_started`, `paused`, `session_stopped`, `check_finished` | mode, state, why it stopped, in which phase |
| `wash`, `long_wash`, `note_played` | every sound: which, why (`question`, `again`, `correction`, `check`, `listen`), volume, output |
| `tapped` | every tap on an answer or "Again", also those too early or late to count |
| `answered`, `check_answered` | the answer, and in play every note's skill, holds and answers that day, just after it |
| `note_joined` | which note, and the state then |

    adb exec-out run-as dev.bluebell cat files/events.jsonl > events.jsonl

To see real improvement, plot `check` rows over time. Play scores drop
each time a note is added, so compare them only at the same `notes_learned`. The first ten or so `play`
rows of each day, before the ear warms up, are a good daily score.

## Sounds

Salamander Grand Piano V3 (a Yamaha C5) by Alexander Holm,
[CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), two hard-struck layers (13 and 15 of 16),
trimmed to 0.8 s, evened in loudness and retuned to A = 440 Hz (within 0.25 cents as measured).
`tools/make_sounds.py` rebuilds them. The font is Fira Code (OFL 1.1). The look follows
indigokit's design guide.

## Tests

    ./gradlew testDebugUnitTest lintDebug

Screenshots land in `app/build/shots`.
