"""Re-record only changed Persian readings using the signed Smart Voices build."""

import argparse
import hashlib
import json
import os
import shutil
import tempfile
from pathlib import Path

import build_coach_voice as coach

INDEX = Path(__file__).with_name("persian-readings.json")


def fingerprints(lines, phones):
    result = {}
    if len(lines) != len(phones):
        raise ValueError("Incomplete Persian readings")
    for row, words in zip(lines, phones):
        if not words or not all(isinstance(w, str) and w.strip() for w in words):
            raise ValueError(f"Missing Persian pronunciation for {row['id']}")
        payload = json.dumps([row["fa"], words], ensure_ascii=False)
        result[row["id"]] = hashlib.sha256(payload.encode()).hexdigest()
    return result


def changes(previous, current):
    return [name for name, digest in current.items() if previous.get(name) != digest]


def refresh(engine, core):
    index = json.loads(INDEX.read_text("utf-8"))
    lines = json.loads(coach.run(["python3", str(Path(coach.__file__)), "--list"]).stdout)
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp)
        # Only use shipped pronunciation data in public recordings. The model
        # directory is independent of the personal settings file.
        env = dict(os.environ, SMART_VOICES_CONFIG=str(folder / "settings.toml"))
        text = "".join(row["fa"] + "\n" for row in lines)
        raw = coach.run([engine, "persian-phones"], env=env, input=text)
        readings = [json.loads(r) for r in raw.stdout.splitlines()]
        if not readings or any(r["core"] != core for r in readings):
            raise ValueError("The installed Smart Voices build does not match the requested core")
        current = fingerprints(lines, [r["phones"] for r in readings])
        changed = changes(index["readings"], current)
        if not changed:
            print("Persian coach readings unchanged")
            return
        scripts = {row["id"]: row["fa"] for row in lines}
        for name in changed:
            wav = folder / f"{name}.wav"
            coach.run([engine, "synth", scripts[name], "--out", str(wav), "--set",
                       "normalize_text", "false", "--persian-voice", index["voice"]], env=env)
            ogg = folder / f"{name}.ogg"
            coach.encode(wav, ogg)
            if coach.ogg_ms(ogg) <= 0:
                raise ValueError(f"Invalid recording for {name}")
            coach.measure(ogg)
        # The man's Persian is made from the woman's.
        coach.persian_man(changed, folder, woman=folder, man=folder / "man")
        # Do not replace any recording if synthesis or encoding failed.
        for name in changed:
            shutil.move(folder / f"{name}.ogg", coach.ASSETS / "fa" / f"{name}.ogg")
            shutil.move(folder / "man" / f"{name}.ogg", coach.ASSETS / "man/fa" / f"{name}.ogg")
        coach.run(["python3", str(Path(coach.__file__)), "--kotlin-only"])
        index.update(readings=current)
        for name in changed:
            index["recordedWith"][name] = core
        INDEX.write_text(json.dumps(index, sort_keys=True, indent=2) + "\n", encoding="utf-8")
        print("Updated Persian recordings:", ", ".join(changed))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--engine", required=True)
    parser.add_argument("--core", required=True)
    args = parser.parse_args()
    refresh(args.engine, args.core)
