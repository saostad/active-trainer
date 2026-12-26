"""What the coaches are made of, shared by the scripts here."""

from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "tools/figure/source"
MPFB_DIR = SOURCE / "mpfb"
PARTS_DIR = MPFB_DIR / "parts"
OUT_DIR = ROOT / "app/src/main/assets/figure"

# Kinds of surface. 6 is the app's own, for a table or other plain thing.
SKIN, SHORTS, EYE, HAIR, BROW, LASH, _, WEAR, LEGGINGS = range(9)

# Triangles come in layers, so one figure can train in shoes or barefoot, and show its bare muscles.
LAYERS = ("always", "dressed", "bare", "shod", "barefoot")
ALWAYS, DRESSED, BARE, SHOD, BAREFOOT = LAYERS

# Where each part sits in parts.webp and in wear.webp: x, y, width and height in pixels.
EYE_ASSET = "high-poly"
PARTS_SIZE = (2048, 1024)
PARTS = {HAIR: (0, 0, 1024, 1024), EYE: (1024, 0, 512, 512), BROW: (1536, 0, 512, 512), LASH: (1024, 512, 512, 512)}
WEAR_SIZE = (2048, 1024)
SHIRT_AT, SHOES_AT = (0, 0, 1024, 1024), (1024, 0, 1024, 1024)


@dataclass(frozen=True)
class Coach:
    """One coach: the files that shape it (in source/mpfb) and what it wears (in source/mpfb/parts)."""
    skin: str
    hair: str
    brow: str
    lash: str
    shirt: str
    shirt_tint: tuple  # the cloth's colour, 0..1
    trim_tint: tuple
    hair_tint: tuple
    leggings: bool
    hem: float  # metres the shirt is let down by
    relief: float  # how much of the skin's fine relief shows
    # The face types (African, Asian, Caucasian), the look on the face, and other shapes, with their weights.
    face: tuple
    look: tuple
    shapes: tuple


SMILE = (("face_mouth-corner-puller", 0.35),)

COACHES = {
    "man": Coach(
        skin="middleage_male", hair="hair_crop", brow="eyebrow012", lash="eyelashes01",
        shirt="male_casualsuit04", shirt_tint=(0.36, 0.41, 0.49),
        trim_tint=(0.74, 0.79, 0.86), hair_tint=(1, 1, 1), leggings=False,
        hem=0.035, relief=1.0,
        face=(0.10, 0.08, 0.82), shapes=(),
        look=SMILE + (("face_eyebrows-left-up", 0.15), ("face_eyebrows-right-up", 0.15)),
    ),
    "woman": Coach(
        skin="woman_skin", hair="hair_bun", brow="eyebrow010", lash="eyelashes01",
        shirt="female_casualsuit01", shirt_tint=(0.30, 0.46, 0.48),
        trim_tint=(0.74, 0.79, 0.86), hair_tint=(0.52, 0.45, 0.42), leggings=True,
        hem=0.085, relief=0.3,
        face=(0.10, 0.25, 0.65),
        look=SMILE + (("face_eyebrows-left-inner-up", 0.35), ("face_eyebrows-right-inner-up", 0.35), ("face_eyebrows-left-up", 0.3),
                      ("face_eyebrows-right-up", 0.3), ("face_chin-width-decr", 0.35), ("neck-scale-horiz-decr", 0.35)),
        shapes=(("female_average", 0.45), ("female_muscle", 0.35), ("female_lean", 0.20), ("female_proportions", 0.60)),
    ),
}
