# MakeHuman / MPFB2 source assets

Copied from [makehumancommunity/mpfb2](https://github.com/makehumancommunity/mpfb2), `src/mpfb/data/`.
Licensed CC0 1.0 (see the asset section of that repo's `LICENSE.md`). Checked 2026-12-20.

| File | From |
| --- | --- |
| `base.obj` | `3dobjs/base.obj` (MakeHuman hm08 base mesh, with its helper geometry) |
| `vertex_groups.json` | `meshes/vertex_groups.json` |
| `rig.game_engine.json`, `weights.game_engine.json` | `rigs/standard/` |
| `*_male.target.gz`, `maxmuscle_*.target.gz`, `ideal_props.target.gz` | `targets/` |

`tools/figure/build_athlete.py` reads them from here (or from `MPFB_DIR`).
