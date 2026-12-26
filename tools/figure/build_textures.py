"""Pack the coaches' pictures for the app.

    uv run --with pillow --with numpy --with scipy tools/figure/build_textures.py

Writes to a folder for each coach in app/src/main/assets/figure/: skin.webp (colour), skin_normal.webp (the skin's normal
in red and green, its shine in blue), parts.webp (hair, eyes, brows and lashes), and wear.webp and wear_normal.webp (shirt and
shoes, laid out like the skin's). athlete_parts.py says where each part sits.
"""

import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from scipy import ndimage

from athlete_parts import BROW, COACHES, EYE, HAIR, LASH, OUT_DIR, PARTS, PARTS_DIR, PARTS_SIZE, SHIRT_AT, SHOES_AT, WEAR_SIZE

SKIN_SIZE = (2048, 2048)

# The maker's marks on the clothes, painted over: boxes in the picture, 0..1.
SHIRT_MARK = {"male_casualsuit04": (0.46, 0.09, 0.66, 0.25), "female_casualsuit01": (0.68, 0.13, 0.88, 0.34)}
SHOE_MARK = (0.255, 0.115, 0.335, 0.225)


def open_part(name, mode="RGB"):
    return Image.open(PARTS_DIR / f"{name}.png").convert(mode)


def soft(mask, least):
    """A mask with smooth edges and only its patches of at least [least] pixels, not the specks a colour finds elsewhere."""
    patches, count = ndimage.label(ndimage.binary_opening(mask, np.ones((9, 9))))
    mask = np.isin(patches, 1 + np.flatnonzero(ndimage.sum_labels(mask, patches, range(1, count + 1)) >= least))
    picture = Image.fromarray(mask.astype("uint8") * 255)
    picture = picture.filter(ImageFilter.GaussianBlur(2.5))
    return np.asarray(picture).astype(float)[..., None] / 255


def shirt(coach, size):
    """The shirt's cloth in the coach's colour, with the original's collar, tape and shade."""
    source = open_part(f"{coach.shirt}_diffuse")
    a = np.asarray(source).astype(float) / 255
    red, green, blue = a[..., 0], a[..., 1], a[..., 2]
    collar = (blue > red + 0.30) & (green < 0.30)
    trim = (red > blue + 0.12) & (red > green + 0.05)  # tape along the seams
    # The maker's mark on the chest goes with the rest of the print.
    x0, y0, x1, y1 = (round(v * source.size[i % 2]) for i, v in enumerate(SHIRT_MARK[coach.shirt]))
    trim[y0:y1, x0:x1] = False
    out = np.tile(np.array(coach.shirt_tint), (*red.shape, 1))
    out *= 1 - 0.28 * soft(collar, 5000)
    out += (np.array(coach.trim_tint) - out) * soft(trim, 600)
    # The baked shade has black specks where the cloth touched itself: closing them leaves the broad folds.
    folds = open_part(f"{coach.shirt}_ao", "L").resize((512, 512), Image.LANCZOS)
    folds = folds.filter(ImageFilter.MaxFilter(27)).filter(ImageFilter.MinFilter(27)).filter(ImageFilter.GaussianBlur(3))
    folds = folds.resize(source.size, Image.LANCZOS)
    out *= 0.65 + 0.35 * np.asarray(folds).astype(float)[..., None] / 255
    out = np.asarray(Image.fromarray((np.clip(out, 0, 1) * 255).round().astype("uint8")).resize(size, Image.LANCZOS)).astype(float)
    grain = np.random.default_rng(7).normal(0, 1, (size[1], size[0], 1))
    out *= 1 + 0.02 * (grain + np.roll(grain, 1, 0) + np.roll(grain, 1, 1))
    return Image.fromarray(np.clip(out, 0, 255).round().astype("uint8"))


def shoes(coach, size):
    picture = open_part("shoes05_diffuse")
    w, h = picture.size
    x0, y0, x1, y1 = (round(v * (w, h)[i % 2]) for i, v in enumerate(SHOE_MARK))
    mark = Image.new("L", picture.size)
    ImageDraw.Draw(mark).rectangle((x0, y0, x1, y1), fill=255)
    picture = Image.composite(Image.new("RGB", picture.size, (38, 36, 40)), picture, mark.filter(ImageFilter.GaussianBlur(4)))
    a = np.asarray(picture.resize(size, Image.LANCZOS)).astype(float) / 255
    green = (a[..., 1] > a[..., 0] * 1.12) & (a[..., 1] > a[..., 2] * 1.12)
    a[green] = a[green].mean(1, keepdims=True) * np.array(coach.trim_tint) * 1.6
    # The sole's dark side and lining are lifted off black, so the shoe keeps its shape against a dark room.
    a = 0.06 + 0.94 * a
    return Image.fromarray((np.clip(a, 0, 1) * 255).round().astype("uint8"))


def relief(picture, depth, shine):
    """A normal map worked out from how light a picture is, with one [shine] all over in blue."""
    grey = np.asarray(picture.convert("L").filter(ImageFilter.GaussianBlur(0.8))).astype(float) / 255
    dy, dx = np.gradient(grey)
    x, y = -dx * depth, dy * depth
    n = np.sqrt(x * x + y * y + 1)
    out = np.stack([x / n * 0.5 + 0.5, y / n * 0.5 + 0.5, np.full_like(x, shine)], 2)
    return Image.fromarray((np.clip(out, 0, 1) * 255).round().astype("uint8"))


def tinted(picture, tint):
    *rgb, alpha = picture.split()
    return Image.merge("RGBA", [c.point(lambda v, k=k: min(255, round(v * k))) for c, k in zip(rgb, tint)] + [alpha])


def main():
    for name, coach in COACHES.items():
        out = OUT_DIR / name
        out.mkdir(parents=True, exist_ok=True)
        open_part(coach.skin).resize(SKIN_SIZE).save(out / "skin.webp", quality=90, method=6)
        # Rough skin suits one face and not another.
        flat = Image.new("RGB", SKIN_SIZE, (128, 128, 255))
        bumps = open_part("Aksel_Skin_NRM").resize(SKIN_SIZE)
        red, green, _ = Image.blend(flat, bumps.filter(ImageFilter.GaussianBlur(3 * (1 - coach.relief))), coach.relief).split()
        shine = open_part("Aksel_Skin_SPEC", "L").resize(SKIN_SIZE)
        Image.merge("RGB", (red, green, shine)).save(out / "skin_normal.webp", quality=92, method=6)

        parts = Image.new("RGBA", PARTS_SIZE)
        for kind, source in ((HAIR, coach.hair), (EYE, "brown_eye"), (BROW, coach.brow), (LASH, coach.lash)):
            x, y, w, h = PARTS[kind]
            picture = open_part(source, "RGBA").resize((w, h), Image.LANCZOS)
            parts.paste(tinted(picture, coach.hair_tint) if kind == HAIR else picture, (x, y))
        parts.save(out / "parts.webp", quality=90, alpha_quality=95, method=6)

        wear, normal = Image.new("RGB", WEAR_SIZE), Image.new("RGB", WEAR_SIZE, (128, 128, 0))
        for (x, y, w, h), draw, depth, gloss in ((SHIRT_AT, shirt, 1.5, 0.0), (SHOES_AT, shoes, 2.5, 0.35)):
            picture = draw(coach, (w, h))
            wear.paste(picture, (x, y))
            normal.paste(relief(picture, depth, gloss), (x, y))
        wear.save(out / "wear.webp", quality=90, method=6)
        normal.save(out / "wear_normal.webp", quality=90, method=6)
        for file in ("skin", "skin_normal", "parts", "wear", "wear_normal"):
            print(f"{name}/{file}.webp {(out / file).with_suffix('.webp').stat().st_size:,} bytes")


if __name__ == "__main__":
    main()
