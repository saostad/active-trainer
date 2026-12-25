# MakeHuman / MPFB2 source assets

Copied from [makehumancommunity/mpfb2](https://github.com/makehumancommunity/mpfb2), `src/mpfb/data/`.
Licensed CC0 1.0 (see the asset section of that repo's `LICENSE.md`). Checked 2026-12-20.

| File | From |
| --- | --- |
| `base.obj` | `3dobjs/base.obj` (MakeHuman hm08 base mesh, with its helper geometry) |
| `vertex_groups.json` | `meshes/vertex_groups.json` |
| `rig.game_engine.json`, `weights.game_engine.json` | `rigs/standard/` |
| `*_male.target.gz`, `maxmuscle_*.target.gz`, `ideal_props.target.gz` | `targets/` |

`tools/figure/build_athlete.py` reads them from here.

## `parts/`

From the MakeHuman community [asset packs](https://files2.makehumancommunity.org/asset_packs/). CC0 1.0, checked 2026-12-25.

| File | From |
| --- | --- |
| `short04.*` | hair, MakeHuman system assets |
| `eyebrow012.*`, `eyelashes01.*` | eyebrows and eyelashes, MakeHuman system assets |
| `high-poly.*`, `brown_eye.png` | eyes, MakeHuman system assets |
| `middleage_male.png` | photographed skin, MakeHuman system assets |
| `Aksel_Skin_NRM.png`, `Aksel_Skin_SPEC.png` | skin relief and shine, `mindfront_aksel_skin` by Mindfront, Skins 02 pack |

`tools/figure/build_textures.py` packs the pictures and `tools/figure/build_athlete.py` fits the meshes to the body.
