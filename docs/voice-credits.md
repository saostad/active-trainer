# Hand coach voice

The hand coach explains everything by voice, so nobody has to read the screen. The words are written for this app
and live in [`tools/voice/hand_coach.json`](../tools/voice/hand_coach.json). `{n}` in a line marks the word on which
the demonstration starts moving to its stop `n`.

| Language | Voice | License | Ships because |
| --- | --- | --- | --- |
| English | ZONOS3-Mini, voice `savannah` | Apache-2.0 | commercial use and redistribution allowed |
| Persian | tiny-ava | CC BY 4.0 | commercial use allowed with credit |

Credit for the Persian voice: `tiny-ava by Mehdi Allahyari (OncillaAI), licensed under CC BY 4.0.` The recordings are
trimmed, levelled and encoded as Opus. The app shows the credit in Settings → "Display, sound & language" → Voice coach.

Licenses were checked on 2026-12-21. Also considered: Phonon and Kokoro (Apache-2.0, less natural for coaching) and
Pocket Farsi v2 (CC BY-NC, so its recordings must not ship).

## Changing what the coach says

1. Edit `hand_coach.json`. Write numbers as words: the text normaliser is not licensed for commercial use and stays off.
2. Run `python3 tools/voice/build_coach_voice.py --work <folder> --zonos-server <path>`. It needs `smart-voices` and
   `ffmpeg`, records only the lines that changed, and rewrites `HandCoachLine.kt` with each recording's length.
   Recordings made on another computer go into the work folder with `--import <folder>`.
3. After changing only markers, run it with `--kotlin-only`.
4. `HandCoachTest` checks that every line has a recording in both languages, that the lines never overlap, and that a
   listener is never left in silence for long.
