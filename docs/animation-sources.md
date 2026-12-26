# Guided animation sources

Where to get demo animations for new exercises, and what each source lets us ship.
Licenses were checked on 2026-12-18; check them again before adding media.

## What the app ships

- **Coaches:** a man and a woman, chosen in Settings → Coach. Both are the MakeHuman hm08 body with its game-engine rig,
  skin weights and the male, female, muscle, proportion and face targets, from [MPFB2](https://github.com/makehumancommunity/mpfb2) `src/mpfb/data`. The assets
  are CC0 1.0 (the MPFB2 code is GPL, but none of it ships). `blender --background --python
  tools/figure/build_athlete.py` builds `man/figure.bin` and `woman/figure.bin` from them on one and the same 78-bone
  rig, with fingers and twist bones in the forearms, upper arms and thighs, so every move suits both. The shade is baked in. The body is
  bound to its bones in the relaxed A-pose it was sculpted in, so hanging and raised arms keep the shape of a real
  shoulder. The builder fits the mesh and arm joints together to a 1.86 m span.
- **Outfits:** the T-shirt, the woman's leggings and the running shoes are layers of the same file. Sessions done standing
  wear shoes, those on a mat go barefoot, and the full anatomy view takes the shirt off, down to shorts and a sports top.
  Working muscles show through the cloth.
- **Skin, hair, eyes and clothes:** photographed skin, eyebrows, eyelashes, eyes, shirts and shoes from the MakeHuman system
  assets, and a skin relief and shine map from Mindfront's Aksel skin, all CC0 1.0 (checked 2026-12-25). The man's hair is
  `culturalibre_hair_02` (MHteam, AGPL-3.0). The woman's is the front of the CC0 `ponytail01` with the bun of `hair_bun_brown`
  by Rehman Polanski (AGPL-3.0). The app's whole source is public in this repository.
  `uv run --with pillow --with numpy --with scipy tools/figure/build_textures.py` packs the pictures of each coach. `tools/figure/source/mpfb/README.md` says where each file comes from.
- **Bending:** [FigureSkin](../app/src/main/java/com/activetrainer/game/figure/FigureSkin.kt) follows the bones and then
  puts the sculpted relief back on the relaxed surface ("delta mush", Mancewicz et al. 2014), so folded elbows, knees
  and hips keep their flesh. Dual quaternions were tried and swelled the raised shoulder.
- **Drawing:** the shaders in `app/src/main/assets/figure/` light the figure: light that spreads under skin, shine from
  the map, a shadow map for the key light, and see-through hair.
- **Clips:** `jumping-jacks` from [Mesh2Motion](https://github.com/Mesh2Motion/mesh2motion-app)'s
  `static/assets/human/animations/` at commit `342da14956893dab0d2a4687588c2ce09f423e01`. CC0. Its mannequin
  (`tools/figure/source/mannequin.glb`) supplies the rig the clip is retargeted from. The builder
  aligns the captured arm swing with the cue and solves the legs and pelvis on the target rig.
  The feet change width during flight and the knees flex on each landing.
- **Every other move:** posed at runtime from the exercise's `PoseGuide`. A limb drawn shorter
  than its full length is read as reaching toward the viewer.
- **Hands:** posed at runtime from the guide's `GuideHand`: knuckle bend, finger-joint bend, spread,
  wrist bend, a sideways wrist tilt, thumb bend and the way the palm faces. The forearm turns to match
  the palm. How much each finger curls in a resting hand was measured from the "Rest" and "Easy" motions of
  [Handcraft](https://github.com/kevintngo/handcraft) by Kevin Ngo (MIT). A desk exercise can set `closeUp` to show the hands up close, with the camera turned to the
  angle that shows them best, and `steps` to name each pose in a few words under the demo.
- **Timing:** the demo rests on each end pose for a beat (`DemoCycle.POSE_HOLD_MS`), then moves to
  the other at the exercise's tempo. The trunk leads each move and the arms and legs follow it through
  (`FigureSkeleton.followLag`), so the hands and feet arrive a beat after the hips.
- **Muscles:** each muscle group is a few soft ellipsoids on the rest-pose body (`MuscleMap.kt`), softened
  across the mesh, so a working muscle lights up in its own rounded shape.
  `MuscleEffort` reads how hard each one works at every moment off the figure's joints (how far the muscle's
  joint has travelled, which leg carries the body, whether the hands hold a plank), so the red moves with the
  exercise. It is an estimate from the motion, not a measurement.
- **Floor and balance:** `Footing` keeps planted feet still and the weight over them in standing moves;
  `FloorSupport` keeps the hands, knees and feet of a floor move where they press. `ArmAim` sends a hand to what
  it touches (a knee, a foot, the head, the hips) where the flat drawing cannot say so. `MoveRealismTest`
  checks every move for sliding hands and feet, balance and muscles that light at the right time.
- **Arms and body:** the guides are drawn for a slim body, so `ArmClearance` moves a hand or forearm that would sink into the
  coach's own body or clothes out to their surface. `ArmsAndFloorTest` checks that on the skin of both coaches, and that
  planted palms lie on the floor.
- **Shown and scored:** where the pose the camera scores does not say how the move really looks, `SHOWN` in
  `MoveDemo.kt` pairs it with the pose the figure takes.

To add a hand move:

1. Give both of the exercise's guides hands (`withHands(...)` or the two hand arguments), so the
   demo blends between them. A test fails when only one has them.
2. If the hands must sit in front of the chest, draw the arm segments shorter than their full
   length, so the figure brings them forward.
3. `DemoFigureTest` measures the figure's own fingers the way the camera does and checks them
   against the exercise's finger checks.
4. `HandContactTest` wraps the fingers, palms, arms, chest and head in capsules and fails when a
   hand passes into the other hand or the body anywhere along the move, or when hands that should
   touch (prayer, clasp, spider, hook grip) leave a gap. Hands that meet were placed by solving the
   arm for a wrist position in 3D, so palms and fingertips touch without passing through.

The finger moves (spider, hook to fist, table hook, hook grip, spread and clasp) have a richer demonstration of
their own, in `HandDemo.kt`: a loop of stops with the poses the hands pass through between them, how long each push
or pull is held and which way it goes, a camera angle, and a table if there is one. `HandGuides.kt` holds the poses,
solved in 3D so fingertips meet, hooks catch and hands rest on the table. The view is framed once for the whole loop, so
the hands move in it and it stays still. `HandDemoTest` checks the whole path, not only the stops: no hand passes
through the other or the table, spider fingertips stay together and every finger stays in view.
`HandCoach.kt` times the demonstration to the coach's words; see [voice-credits.md](voice-credits.md).

The hand moves follow common hand-therapy routines, for example
[Virtual Hand Care's 5-minute finger stiffness routine](https://www.youtube.com/watch?v=2G6pHQJEbWQ):
hook to fist, finger spreads into a clasp, spider fingers, a hook stretch on the table and a hook grip pull. Only
the movements were used, and the coach's words are our own; nothing from the video ships.

Barber & Beauty Hands follows Dr. Levi Harrison's
[exercises for barbers, estheticians and nail artists](https://www.youtube.com/watch?v=MCHLcqin7Ng): wrist circles, an
up-and-down rock, an in-and-out rock, a fingertip pluck and a one-arm glide, all with the arms reaching forward. Only the
movements were used, and the coach's words are our own; nothing from the video ships.

- **Floor moves:** a guide's `view` can show the figure side-on, facing the screen's right or left. Its
  limbs are then drawn in profile, the screen-left limbs being the figure's right side, nearest the
  viewer when it faces right; `mirrored()` gives the other leg seen from the other side. A trunk
  tipped past 45° turns the pelvis with it, fully at 90°, so lying poses lie flat. `centreShift`
  centres a long lying figure on its stage. Floor poses are drawn 1.3× larger on the same floor line.

The knee-care moves follow a physical therapist's beginner knee routine,
[Tone and Tighten's "5 Exercises To Strengthen Your Knees"](https://www.youtube.com/watch?v=ikt6NME0k9E):
quad set, straight leg raise, short arc quad, bridge (and single-leg bridge) and side-lying hip
abduction. Only the movements were used; nothing from the video ships. A knee bent toward the camera
cannot show its bend from the front, so the side-lying demo stacks both legs and the text offers the
bent bottom knee for balance.

The three care sessions and Full-Body Stretch follow these routines. Only the movements were used, and the coach's words are our own; nothing
from the videos ships. [CareGuides](../app/src/main/java/com/activetrainer/game/motion/CareGuides.kt) solves their poses
in metres against what they lean on (bed, chairs, bar, wall, roller, pillow), and `CareCheck.kt` reads them from the camera.

- **Neck Disc Care:** [Rehab Science's neck disc exercises](https://www.youtube.com/watch?v=_1CQhEjBI5c): median nerve
  floss, back angels, upper-back roller and a deep neck flexor hold.
- **Lower-Back Disc Care:** [Tone and Tighten's lower-back disc exercises](https://www.youtube.com/watch?v=oCZKt4jWmpg):
  decompression, side shift, and the steps from lying face down to a full press-up.
- **Leg Vein Care:** [Dr Sumit Kapadia's varicose vein exercises](https://www.youtube.com/watch?v=jfK6OFg1Vnk): ankle pumps
  and circles, seated march, calf raise, wall sit, leg raise, bicycle and legs up the wall.
- **Full-Body Stretch:** [Tone and Tighten's "8 Minute Stretching Routine For People Who AREN'T Flexible!"](https://www.youtube.com/watch?v=FI51zRzgIe4):
  its nine stretches in the same order, 30 s each. The time to change position between them is ours.
  [StretchGuides](../app/src/main/java/com/activetrainer/game/motion/StretchGuides.kt) holds the poses.

Four circuit sessions follow the order and timing of these classes. Only the movements were used;
nothing from the videos ships.

- **Full-Body Burn:** [Jae-ho's "25 Min Full Body Workout at Home"](https://www.youtube.com/watch?v=3EKcdVsYdk4),
  five rounds of five moves, 40 s on and 20 s off.
- **Low-Impact Cardio:** [Body Project's "30 minute fat burning home workout for beginners"](https://www.youtube.com/watch?v=gC_L9qAHVJ8),
  warm-up, five circuits with a march between moves, a water break, a burnout and a cool-down.
- **Back Pain Core:** [Tone and Tighten's "10-Minute Core Workout For Lower Back Pain Relief"](https://www.youtube.com/watch?v=WO1a3pWJiz0),
  ten floor moves, 40 s each.
- **Heart Health Cardio:** [Caroline Jordan's "10-Minute Heart Health Workout"](https://www.youtube.com/watch?v=aiB9wQY1GkQ),
  ten standing moves, a minute each; the marches between them and the cool-down are ours.

Each circuit move (`CircuitMove`) supplies the poses used for tracking. Most demonstrations ease
between keys. For continuous steps and jumps, [BodyMotion](../app/src/main/java/com/activetrainer/game/motion/BodyMotion.kt)
samples weight transfer, ankle pitch and foot clearance through the cycle. Split squats and floor
transitions use two-link inverse kinematics. The session, preview and portable export all sample
[MoveDemo](../app/src/main/java/com/activetrainer/game/motion/MoveDemo.kt).
Moves done on one side have a mirrored twin, and floor moves use `otherSide()` to swap the near and
far limbs.

To add a Mesh2Motion clip:

1. Decode it, because the clips are meshopt-compressed: `npx @gltf-transform/cli copy in.glb tools/figure/source/clips/<name>.glb`.
2. Run `blender --background --factory-startup --python-exit-code 1 --python tools/figure/build_athlete.py`.
3. Set `demoClip = "<name>"` on the exercise. Run `./gradlew :app:exportFigure` to update the [portable library](../models/README.md).

Only use a clip that shows the same movement the form check counts, as seen from the front.
For example, the jab clips punch toward the camera, but Shadow Boxing checks a punch out to the side.

## Main source: MoveKit

[MoveKit exercise database](https://movekit-dev.github.io/exercise-database/) ([repo](https://github.com/movekit-dev/exercise-database))
has 697 exercises animated on one faceless 3D figure, as looping H.264 MP4s.

| Part | License | Can the app ship it? |
| --- | --- | --- |
| Metadata (`data/exercises.json`: names, aliases, muscles, equipment, MET, 13 languages) | CC BY 4.0 | Yes, with the credit line below |
| Watermarked 480p previews and posters on `previews.movekit.com` | Not open | No: development and evaluation only |
| Clean MP4s and posters | Paid one-time pack ([pricing](https://movekit.com/packs)): Starter US$199, Home US$269, Gym US$329, Complete US$399 | Yes, after buying, self-hosted or bundled |

Credit line for the metadata: `Exercise data by MoveKit (https://movekit.com), licensed under CC BY 4.0.`

Do not ship the preview URLs, remove watermarks, mirror the media, or train models on the clips
([NOTICE](https://github.com/movekit-dev/exercise-database/blob/main/NOTICE)).

Coverage of our exercises: workout and desk moves only. **None of the yoga poses are in MoveKit.**
Nearly all matches are in the Home Pack.

| Our exercise | MoveKit slug | Match |
| --- | --- | --- |
| `JUMPING_JACKS` | `jumping-jack` | exact |
| `HIGH_KNEES` | `high-knees-running` | exact |
| `SHADOW_BOXING` | `shadow-boxing` | exact |
| `SQUATS` | `bodyweight-squat` | exact |
| `DESK_CHAIR_SQUATS` | `bodyweight-squat` | close |
| `LUNGES` | `split-squat-isometric-hold` | close |
| `ARM_OPENER` | `arm-circles-front-back` | close |
| `SIDE_REACH`, `STRETCH_LEFT/RIGHT`, `SIDE_RIB_DECOMPRESS_LEFT/RIGHT` | `abdominals-stretch-variation-three` (standing side bend) | close |
| `SEATED_STRADDLE` | `adductor-groin-stretch` | exact |
| `SEATED_SIDE_LEFT/RIGHT` | `pilates-mermaid` | close |
| `CHEST_OPENER` | `standing-wall-shoulder-opening-stretch` | close |
| `DOORWAY_CHEST_OPENER` | `standing-wall-shoulder-opening-stretch`, `seated-thoracic-extension-chest-opener` | close |
| `UPPER_TRAP_RELEASE_LEFT/RIGHT` | `seated-lateral-neck-flexion-hold` | exact |
| `SHOULDER_BLADE_DROP`, `SCAPULAR_ROWS` | `seated-shoulder-rolls-scapular-retraction` | close |
| `WRIST_PRAYER_PRESS`, `MEDIAN_NERVE_GLIDE` | `seated-wrist-flexor-stretch`, `seated-wrist-extensor-stretch` | close |
| `THORACIC_OPEN_BOOK` | `quadruped-thoracic-rotation` | close |

No match: all yoga poses, `WARMUP_MARCH`, `OVERHEAD_REACH`, `CROSS_CRUNCH`, `SKY_PRESS`,
`SQUAT_REACH`, `SIDE_KICKS`, `SUMO_SQUATS`, `CORE_WOODCHOPS`, `SHOULDER_GOALPOST`,
`SEATED_BUTTERFLY`, `SUNRISE_STRETCH`, `OVERHEAD_FINGER_DECOMPRESS`,
`WALL_ANGELS`, `HIP_FLEXOR_MARCH`, `POSTURE_BREATH_RESET`.

Look up a slug: `https://movekit-dev.github.io/exercise-database/data/exercises.json`
(the `slug`, `name` and `aliases` fields).

## Open alternatives

| Source | What it is | License | Fit |
| --- | --- | --- | --- |
| [Mesh2Motion](https://github.com/Mesh2Motion/mesh2motion-app) | Rigged mannequin and 3D human clips (GLB) | CC0 | **In use.** Only ~10 fitness clips: `jumping-jacks`, `burpee`, `pushup`, `punch-jab`, `punch-cross`, `jog`, `kick-side`, `kick-front`, `chest-open`, `meditate` |
| [Quaternius Universal Animation Library](https://quaternius.com/packs/universalanimationlibrary.html) | 120+ humanoid clips on one rig | CC0 | Locomotion, combat and everyday moves; no yoga or stretches |
| [OpenGym3D](https://github.com/AssiamahS/opengym3d) | Pipeline: pose keyframes or phone video → MediaPipe → retargeted 3D clip | MIT code; CC0 or own-capture clips | Best model to copy for our own clips |
| [CMU Motion Capture](https://mocap.cs.cmu.edu/) | Raw mocap, BVH conversions | Free to use | Few exercise takes, uncleaned (joint flips) |
| [Mixamo](https://www.mixamo.com/) | 3D clips incl. air squat, jumping jacks, burpee | Adobe terms: usable inside an app, not as redistributed files | Needs an Adobe account; no yoga set |
| [free-exercise-db](https://github.com/yuhonas/free-exercise-db) | Start and end photos | Unlicense | Static, gym-focused |
| [wger](https://wger.de) | Exercise images, some videos | CC BY-SA per image | Static, share-alike, uneven quality |

Rejected:
- [Workout Motions sample](https://github.com/workoutmotionsofficial/workout-motions-free-exercise-dataset): evaluation only.
- ExerciseDB and GymVisual GIFs: copyrighted media.
- [Flow exercise dataset](https://github.com/ozansozuozgit/flow-exercise-dataset): AI-generated SVGs with self-reported unclear provenance; gym-focused.
- LottieFiles fitness packs: licensed per asset, and the large collections need a paid commercial license.

## Own capture (covers everything, including yoga)

1. Film a coach doing one clean rep or hold.
2. Run the clip through the app's own pose tracker.
3. Save the joint keyframes and drive the in-app demo figure with them.

This gives full rights, works offline, and matches the joint-angle checks exactly.
OpenGym3D's `pipeline/video_mocap.py` does the same thing for Blender.
