#!/usr/bin/env python3
"""Records the coach's lines and writes the Kotlin lists the app reads them from.

    python3 tools/voice/build_coach_voice.py --work /tmp/coach-voice --zonos-server <path to zonos3-server>
    python3 tools/voice/build_coach_voice.py --kotlin-only     # after changing only markers

The words live in coach_lines.txt (general lines), coach_moves.txt (what is said about each move) and hand_coach.json
(the hand routines). English is ZONOS3-Mini (Apache-2.0), voice "savannah"; Persian is tiny-ava
(CC BY 4.0, Mehdi Allahyari / OncillaAI). The coach's second, male voice is ZONOS3-Mini "wyatt" in English; in Persian
it is the woman's recording, lowered by lower_voice.py (needs uv). All run on this computer, the voices through the
smart-voices command. Its text normaliser may not be used commercially, so it stays off: write numbers as words.
"""
import argparse
import hashlib
import itertools
import json
import math
import re
import shutil
import struct
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HAND_SCRIPT = Path(__file__).with_name("hand_coach.json")
LINES_SCRIPT = Path(__file__).with_name("coach_lines.txt")
MOVES_SCRIPT = Path(__file__).with_name("coach_moves.txt")
ASSETS = ROOT / "app/src/main/assets/voice"
AUDIO = ROOT / "app/src/main/java/com/activetrainer/audio"
HAND_KOTLIN = AUDIO / "HandCoachLine.kt"
LINES_KOTLIN = AUDIO / "CoachLineData.kt"
LANGUAGES = ("en", "fa")
# Each voice's folder among the assets, and what speaks it in each language.
VOICES = {"woman": "", "man": "man"}
ZONOS_VOICE = {"woman": "savannah", "man": "wyatt"}
PERSIAN_VOICE = "tiny-ava"
MOVE_LINES = ("why", "start", "do", "wrong", "pain", "brief")

# Lines per generated function: one Kotlin function may only hold so much code.
LINES_PER_PART = 80

# Matches the loudness of the older cues, so the coach never jumps out of the mix.
LOUDNESS = -20.7
PEAK = -2.0
BITRATE = "24k"
# Silence is cut from both ends, then a little is put back so no consonant is clipped.
TRIM = (
    "silenceremove=start_periods=1:start_threshold=-48dB:start_silence=0.03,areverse,"
    "silenceremove=start_periods=1:start_threshold=-48dB:start_silence=0.08,areverse"
)
MARKER = re.compile(r"\{(\d+)\}")


def run(command, **kwargs):
    result = subprocess.run(command, capture_output=True, text=True, **kwargs)
    if result.returncode != 0:
        sys.exit(f"{command[0]} failed: {result.stderr.strip()[-800:]}")
    return result


def spoken(text):
    return MARKER.sub("", text)


def marks(text):
    """Each marker's stop and how far through the spoken text it sits, 0..1."""
    plain = spoken(text)
    found, removed = [], 0
    for match in MARKER.finditer(text):
        found.append((int(match.group(1)), (match.start() - removed) / len(plain)))
        removed += len(match.group(0))
    return found


def ogg_ms(path):
    """The length of an Ogg Opus file: its last page's sample count, less the encoder's lead-in."""
    data = path.read_bytes()
    last = data.rfind(b"OggS")
    head = data.find(b"OpusHead")
    if last < 0 or head < 0:
        sys.exit(f"{path} is not an Ogg Opus file")
    samples = struct.unpack_from("<q", data, last + 6)[0]
    lead_in = struct.unpack_from("<H", data, head + 10)[0]
    return round((samples - lead_in) / 48)


def measure(path):
    """Integrated loudness, and the true peak in dB. A clip too short to have the former falls back to its RMS."""
    log = run(["ffmpeg", "-hide_banner", "-nostats", "-i", str(path), "-af", "apad=pad_dur=0.5,ebur128=peak=true", "-f", "null", "-"]).stderr
    summary = log[log.rindex("Summary:"):]
    loudness = float(re.search(r"I:\s+(-?[\d.]+|-inf) LUFS", summary).group(1))
    peak = float(re.search(r"Peak:\s+(-?[\d.]+|-inf) dBFS", summary).group(1))
    if not math.isfinite(peak):
        sys.exit(f"{path} is silent")
    return loudness, peak


def recording(line, language, voice):
    return ASSETS / VOICES[voice] / language / (line["id"] + ".ogg")


def record(text, language, voice, wav, args):
    command = ["smart-voices", "synth", text, "--out", str(wav), "--set", "normalize_text", "false"]
    if language == "en":
        command += ["--model", "zonos", "--set", "zonos.server_path", args.zonos_server, "--set", "zonos_voice", ZONOS_VOICE[voice]]
    else:
        command += ["--persian-voice", PERSIAN_VOICE]
    run(command)


def encode(wav, ogg):
    trimmed = wav.with_suffix(".trim.wav")
    run(["ffmpeg", "-y", "-v", "error", "-i", str(wav), "-af", TRIM, "-ar", "48000", "-ac", "1", str(trimmed)])
    loudness, peak = measure(trimmed)
    # Quiet peaks are left room; the limiter only catches the odd one.
    gain = LOUDNESS - loudness
    chain = f"volume={gain:.2f}dB"
    if peak + gain > PEAK:
        chain += f",alimiter=limit={10 ** (PEAK / 20):.4f}:level=false"
    ogg.parent.mkdir(parents=True, exist_ok=True)
    run(["ffmpeg", "-y", "-v", "error", "-i", str(trimmed), "-af", chain, "-ar", "48000", "-ac", "1", "-c:a", "libopus",
         "-b:a", BITRATE, "-application", "voip", "-map_metadata", "-1", str(ogg)])
    trimmed.unlink()


def persian_man(ids, work, woman=ASSETS / "fa", man=ASSETS / "man/fa"):
    """Makes the man's Persian recordings of [ids] out of the woman's."""
    wavs = {line_id: work / f"man-fa-{line_id}.wav" for line_id in ids}
    pairs = [[str(woman / f"{line_id}.ogg"), str(wav)] for line_id, wav in wavs.items()]
    run(["uv", "run", str(Path(__file__).with_name("lower_voice.py"))], input=json.dumps(pairs))
    for line_id, wav in wavs.items():
        encode(wav, man / f"{line_id}.ogg")


def fields(path, number, row, count):
    parts = [part.strip() for part in row.split("|")]
    if len(parts) != count or not all(parts):
        sys.exit(f"{path.name}:{number}: expected {count} parts separated by |")
    return parts


def read_lines():
    """The general lines, as (id, words in each language)."""
    lines = []
    for number, row in enumerate(LINES_SCRIPT.read_text(encoding="utf-8").splitlines(), 1):
        if row.strip() and not row.startswith("#"):
            line_id, en, fa = fields(LINES_SCRIPT, number, row, 3)
            lines.append({"id": line_id, "en": en, "fa": fa})
    return lines


def read_moves():
    """The moves' lines, and each move's (key, family, variant)."""
    lines, moves, family = [], [], None
    for number, row in enumerate(MOVES_SCRIPT.read_text(encoding="utf-8").splitlines(), 1):
        if not row.strip() or row.startswith("#"):
            continue
        if row.startswith("["):
            family, members = row[1:].split("]")
            for member in members.split():
                key, _, variant = member.partition("=")
                moves.append((key, family, variant))
            continue
        name, en, fa = fields(MOVES_SCRIPT, number, row, 3)
        key, _, variant = name.partition(".")
        if key not in MOVE_LINES:
            sys.exit(f"{MOVES_SCRIPT.name}:{number}: unknown line {key}")
        if variant and variant not in {v for _, f, v in moves if f == family}:
            sys.exit(f"{MOVES_SCRIPT.name}:{number}: no move is the {variant} variant")
        lines.append({"id": "_".join(filter(None, (family, key, variant))), "en": en, "fa": fa})
    if len({key for key, _, _ in moves}) != len(moves):
        sys.exit(f"{MOVES_SCRIPT.name} has the same move twice")
    return lines, moves


def quote(text):
    return json.dumps(text, ensure_ascii=False).replace("$", "\\$")


def kotlin_lines(lines, moves):
    """The general and per-move lines, in parts small enough for one function each."""
    def lengths(line, language):
        return ", ".join(f"{ogg_ms(recording(line, language, voice))}L" for voice in VOICES)

    rows = [f"CoachLine({quote(l['id'])}, {quote(l['en'])}, {lengths(l, 'en')}, {quote(l['fa'])}, {lengths(l, 'fa')})" for l in lines]
    links = [f"MoveVoice({quote(key)}, {quote(family)}, {quote(variant) if variant else 'null'})" for key, family, variant in moves]
    out = [
        "package com.activetrainer.audio",
        "",
        "/**",
        " * What the coach says, and which lines belong to which move. Generated by tools/voice/build_coach_voice.py from",
        " * coach_lines.txt and coach_moves.txt; change the words there, not here.",
        " */",
        "internal object CoachLineData {",
    ]
    for name, kind, items in (("lines", "CoachLine", rows), ("moves", "MoveVoice", links)):
        parts = [items[i:i + LINES_PER_PART] for i in range(0, len(items), LINES_PER_PART)]
        out.append(f"    fun {name}(): List<{kind}> = " + " + ".join(f"{name}{n}()" for n in range(len(parts))))
        out.append("")
        for n, part in enumerate(parts):
            out.append(f"    private fun {name}{n}() = listOf(")
            out += [f"        {item}," for item in part]
            out += ["    )", ""]
    out[-1] = "}"
    LINES_KOTLIN.write_text("\n".join(out) + "\n", encoding="utf-8")


def kotlin_hand(lines):
    def spoken_kt(text, woman_ms, man_ms):
        cues = "".join(f", {stop} to {at:.3f}f" for stop, at in marks(text))
        return f"Spoken({quote(spoken(text))}, {woman_ms}L, {man_ms}L{cues})"

    out = [
        "package com.activetrainer.audio",
        "",
        "import com.activetrainer.i18n.AppLanguage",
        "",
        "/**",
        " * What the hand coach says. Generated by tools/voice/build_coach_voice.py from hand_coach.json; change the words",
        " * there, not here.",
        " */",
        "enum class HandCoachLine(private val en: Spoken, private val fa: Spoken) : VoiceClip {",
    ]
    for line in lines:
        out.append(f"    {line['id'].upper()}(")
        for language in LANGUAGES:
            out.append(f"        {spoken_kt(line[language], *(ogg_ms(recording(line, language, voice)) for voice in VOICES))},")
        out.append("    ),")
    out[-1] = "    );"
    out += [
        "",
        "    /**",
        "     * The words in one language and how long the recording runs in each voice. [cues] says how far through it (0..1) the",
        "     * demonstration starts moving to which of its stops.",
        "     */",
        "    class Spoken(val text: String, private val womanMs: Long, private val manMs: Long, vararg val cues: Pair<Int, Float>) {",
        "        val durationMs: Long get() = CoachVoice.lasting(womanMs, manMs)",
        "    }",
        "",
        "    override val clipId: String get() = name.lowercase()",
        "",
        "    fun spoken(language: AppLanguage): Spoken = if (language == AppLanguage.PERSIAN) fa else en",
        "",
        "    override fun durationMs(language: AppLanguage): Long = spoken(language).durationMs",
        "",
        "    override fun text(language: AppLanguage): String = spoken(language).text",
        "}",
        "",
    ]
    HAND_KOTLIN.write_text("\n".join(out), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--work", type=Path, help="folder for the raw recordings; unchanged lines are reused from it")
    parser.add_argument("--zonos-server", help="path to the zonos3-server program")
    parser.add_argument("--only", nargs="*", help="line ids to record again even if unchanged")
    parser.add_argument("--import", dest="imported", type=Path,
                        help="folder of <language>-<id>.wav (man-<language>-<id>.wav for the man) recordings of the current words, "
                             "used instead of recording")
    parser.add_argument("--voices", nargs="+", choices=VOICES, default=list(VOICES), help="which of the coach's voices to record")
    parser.add_argument("--kotlin-only", action="store_true")
    parser.add_argument("--list", action="store_true", help="print every line as JSON, for recording elsewhere, and stop")
    args = parser.parse_args()
    hand = json.loads(HAND_SCRIPT.read_text(encoding="utf-8"))["lines"]
    general = read_lines()
    per_move, moves = read_moves()
    lines = hand + general + per_move
    ids = [line["id"] for line in lines]
    twice = {i for i in ids if ids.count(i) > 1}
    if twice:
        sys.exit(f"The same id is used twice: {', '.join(sorted(twice))}")
    if args.list:
        print(json.dumps([{"id": l["id"], "en": spoken(l["en"]), "fa": spoken(l["fa"])} for l in lines], ensure_ascii=False, indent=1))
        return
    if not args.kotlin_only:
        if not args.work or not (args.zonos_server or args.imported):
            sys.exit("Recording needs --work, and --zonos-server or --import")
        args.work.mkdir(parents=True, exist_ok=True)
        for voice, line, language in itertools.product(args.voices, lines, LANGUAGES):
            if (voice, language) == ("man", "fa"):
                continue
            text = spoken(line[language])
            key = hashlib.sha256(text.encode()).hexdigest()[:10]
            name = "-".join(filter(None, (VOICES[voice], language, line["id"])))
            wav = args.work / f"{name}-{key}.wav"
            source = args.imported / f"{name}.wav" if args.imported else None
            if source and source.exists():
                shutil.copyfile(source, wav)
            elif wav.exists() and args.imported:
                pass
            elif args.imported:
                sys.exit(f"{source} is missing")
            elif not wav.exists() or (args.only and line["id"] in args.only):
                record(text, language, voice, wav, args)
            ogg = recording(line, language, voice)
            encode(wav, ogg)
            print(f"{name}: {ogg_ms(ogg)} ms", flush=True)
        if "man" in args.voices:
            persian_man([line["id"] for line in lines], args.work)
    folders = [ASSETS / voice / language for voice in VOICES.values() for language in LANGUAGES]
    stale = [path for folder in folders for path in folder.glob("*.ogg") if path.stem not in ids]
    for path in stale:
        path.unlink()
        print(f"Removed {path.relative_to(ROOT)}: no line uses it")
    kotlin_hand(hand)
    kotlin_lines(general + per_move, moves)
    print(f"Wrote {len(lines)} lines and {len(moves)} moves")


if __name__ == "__main__":
    main()
