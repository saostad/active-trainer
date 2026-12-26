# MakeHuman / MPFB2 source assets

Copied from [makehumancommunity/mpfb2](https://github.com/makehumancommunity/mpfb2), `src/mpfb/data/`.
Licensed CC0 1.0 (see the asset section of that repo's `LICENSE.md`). Checked 2026-12-20, the woman's and the face targets 2026-12-25.

| File | From |
| --- | --- |
| `base.obj` | `3dobjs/base.obj` (MakeHuman hm08 base mesh, with its helper geometry) |
| `vertex_groups.json` | `meshes/vertex_groups.json` |
| `rig.game_engine.json`, `weights.game_engine.json` | `rigs/standard/` |
| `*_male.target.gz`, `*_female.target.gz`, `female_*.target.gz`, `maxmuscle_*.target.gz`, `ideal_props.target.gz`, `face_*.target.gz`, `neck-*.target.gz` | `targets/` |

`tools/figure/build_athlete.py` reads them from here.

## `parts/`

From the MakeHuman community [asset packs](https://files2.makehumancommunity.org/asset_packs/). CC0 1.0 unless the table says otherwise, checked 2026-12-25.

| File | From |
| --- | --- |
| `hair_crop.*` | the man's hair, `culturalibre_hair_02`, MHteam, **AGPL-3.0** |
| `hair_bun.*` | the woman's hair: `ponytail01`, MakeHuman system assets, without its tail, and the bun of `hair_bun_brown` by Rehman Polanski, **AGPL-3.0** |
| `male_casualsuit04*`, `female_casualsuit01*`, `shoes05*` | shirts and shoes, MakeHuman system assets; the makers' marks are painted over |
| `eyebrow010.*`, `eyebrow012.*`, `eyelashes01.*` | eyebrows and eyelashes, MakeHuman system assets |
| `high-poly.*`, `brown_eye.png` | eyes, MakeHuman system assets |
| `middleage_male.png`, `woman_skin.png` | photographed skin, MakeHuman system assets; under the clothes the woman's is painted one plain tone |
| `Aksel_Skin_NRM.png`, `Aksel_Skin_SPEC.png` | skin relief and shine, `mindfront_aksel_skin` by Mindfront, Skins 02 pack |

`tools/figure/build_textures.py` packs the pictures and `tools/figure/build_athlete.py` fits the meshes to the body.
