"""Pack the athlete's pictures for the app.

    uv run --with pillow tools/figure/build_textures.py

Writes to app/src/main/assets/figure/: skin.webp (colour), skin_normal.webp (the skin's normal in red and green, its
shine in blue) and parts.webp (hair, eyes, brows and lashes, laid out as athlete_parts.py says).
"""

from PIL import Image

from athlete_parts import BROW, BROW_ASSET, EYE, HAIR, HAIR_ASSET, LASH, LASH_ASSET, OUT_DIR, PARTS, PARTS_DIR, PARTS_SIZE

SKIN_SIZE = (2048, 2048)


def main():
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    Image.open(PARTS_DIR / "middleage_male.png").convert("RGB").resize(SKIN_SIZE).save(OUT_DIR / "skin.webp", quality=90, method=6)
    red, green, _ = Image.open(PARTS_DIR / "Aksel_Skin_NRM.png").convert("RGB").resize(SKIN_SIZE).split()
    shine = Image.open(PARTS_DIR / "Aksel_Skin_SPEC.png").convert("L").resize(SKIN_SIZE)
    Image.merge("RGB", (red, green, shine)).save(OUT_DIR / "skin_normal.webp", quality=92, method=6)

    parts = Image.new("RGBA", PARTS_SIZE)
    for kind, name in ((HAIR, f"{HAIR_ASSET}_diffuse"), (EYE, "brown_eye"), (BROW, BROW_ASSET), (LASH, LASH_ASSET)):
        x, y, w, h = PARTS[kind]
        parts.paste(Image.open(PARTS_DIR / f"{name}.png").convert("RGBA").resize((w, h), Image.LANCZOS), (x, y))
    parts.save(OUT_DIR / "parts.webp", quality=90, alpha_quality=95, method=6)
    for name in ("skin", "skin_normal", "parts"):
        print(f"{name}.webp {(OUT_DIR / name).with_suffix('.webp').stat().st_size:,} bytes")


if __name__ == "__main__":
    main()
