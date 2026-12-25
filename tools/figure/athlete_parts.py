"""What the athlete is made of, shared by build_textures.py and build_athlete.py."""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "tools/figure/source"
MPFB_DIR = SOURCE / "mpfb"
PARTS_DIR = MPFB_DIR / "parts"
OUT_DIR = ROOT / "app/src/main/assets/figure"

SKIN, SHORTS, EYE, HAIR, BROW, LASH = range(6)

HAIR_ASSET, BROW_ASSET, LASH_ASSET, EYE_ASSET = "short04", "eyebrow012", "eyelashes01", "high-poly"

# Where each part sits in parts.webp: x, y, width and height in pixels.
PARTS_SIZE = (2048, 1024)
PARTS = {HAIR: (0, 0, 1024, 1024), EYE: (1024, 0, 512, 512), BROW: (1536, 0, 512, 512), LASH: (1024, 512, 512, 512)}
