# Coach voice

The coach explains everything by voice, so nobody has to read the screen. The words are written for this app and live in
`tools/voice/`:

| File | Holds |
| --- | --- |
| [`coach_moves.txt`](../tools/voice/coach_moves.txt) | each move's purpose, start, movement, common mistake, pain advice and short form |
| [`coach_lines.txt`](../tools/voice/coach_lines.txt) | greetings, counting, corrections (`fix_…`, `who_…`), targets and the pain question |
| [`hand_coach.json`](../tools/voice/hand_coach.json) | the two hand routines; `{n}` marks the word on which the demonstration starts moving to its stop `n` |

Everyone chooses a woman's or a man's voice, and its speed, in their profile. Each speaks every line:

| Coach | Language | Voice | License | Ships because |
| --- | --- | --- | --- | --- |
| Woman | English | ZONOS3-Mini, voice `savannah` | Apache-2.0 | commercial use and redistribution allowed |
| Woman | Persian | tiny-ava v1 (`tiny-ava-parisa.onnx`) | CC BY 4.0 | commercial use allowed with credit |
| Man | English | ZONOS3-Mini, voice `wyatt` | Apache-2.0 | commercial use and redistribution allowed |
| Man | Persian | the woman's recordings, lowered with Praat | CC BY 4.0 | changed versions allowed with credit |

The Muscle Explorer and revised yoga level prompts were recorded in Smart Voices 2.89.0 using Savannah and Wyatt in English and
tiny-ava v2 Parisa and Dariush in Persian. Dictate 0.21.0 checked all four recordings.

The woman's recordings are in `assets/voice/<language>`, the man's in `assets/voice/man/<language>`.

Credit for the Persian voice: `tiny-ava by Mehdi Allahyari (OncillaAI), licensed under CC BY 4.0.` The recordings are
trimmed, levelled and encoded as Opus. The app shows the credit in Settings → "Display, sound & language" → Voice coach.

The man's Persian is made by [`lower_voice.py`](../tools/voice/lower_voice.py): pitch 115 Hz instead of about 220 and
resonances 16 % lower, with the words and their timing unchanged. Checked on 2026-12-26 with speech recognition on 24
lines: what it wrote down matched 97 % of the lowered voice's letters and 96 % of the original's. The Persian man's voice "amir" of
Smart Voices reached 86 %, with 11 of the 24 lines misheard, so it is not used.

Persian lines added or changed since then, such as those of the care sessions, Full-Body Stretch and Heart Health Cardio, use the Parisa voice of
tiny-ava v2, under the same licence and credit.

Licenses were checked on 2026-12-21. Also considered: Phonon and Kokoro (Apache-2.0, less natural for coaching) and
Pocket Farsi v2 (CC BY-NC, so its recordings must not ship).

`smart-voices` 2.70.0 uses other weights (v2) under the name `tiny-ava`, which would be a different voice. To match these
recordings, use a build with v1, file SHA-256 `90418714f60c1095beb2249993725c5eb63bfb0a0aaaf43d6c0a32613602f45e`.

## Changing what the coach says

1. Edit the words. Write numbers as words: the text normaliser is not licensed for commercial use and stays off. In
   Persian, avoid ending a short sentence on ر or و: the voice tends to add a faint د, which turns «خم نشو» into «خم نشد».
2. Run `python3 tools/voice/build_coach_voice.py --work <folder> --zonos-server <path>`. It needs `smart-voices`,
   `ffmpeg` and, for the man's Persian, `uv`. It records
   only the lines that changed, and rewrites `HandCoachLine.kt` and `CoachLineData.kt` with each recording's length. Recordings made on another computer go into the work folder with `--import <folder>`,
   named `<language>-<id>.wav`, and `man-en-<id>.wav` for the man. `--voices` limits it to one of them.
3. After changing only markers, run it with `--kotlin-only`.
4. `CoachLinesTest` and `HandCoachTest` check that every move and correction has its lines, that each is recorded in both
   languages by both voices, and that the coach never talks over itself.

### Shared Persian corrections

The radio server runs `python3 tools/voice/refresh_persian.py --engine <smart-voices> --core <core-id>`
after a Smart Voices upgrade. It compares each script and its phonemes with
`tools/voice/persian-readings.json`. The initial index tracks the existing scripts.
Only changed cues are synthesized again, using the Parisa voice from Tiny Ava v2, and lowered for the man
(this needs `uv`).
The index records the engine core for these replacements. The older clips keep
their original performance. The build uses an isolated settings directory so
personal pronunciation overrides do not enter the app. The generator updates
the duration used by the coach. Run the voice tests with
`python3 -m unittest discover -s tools/voice`.
