# Athlete model and movement library

Import [athlete.glb](athlete.glb) into Blender or another glTF 2.0 application. It contains the skinned mesh with its skin, hair and eye textures (WebP, `EXT_texture_webp`), 78 joints including the fingers and the twist joints of the arms and thighs, and named animations. The model uses metres, Y up, and faces +Z. No Android app or camera is needed.

In Blender, select the armature and choose an action in **Dope Sheet → Action Editor**. For instance, try `workout.SQUATS`, `relief.HOOK_FIST_GLIDE`, `circuit.SQUAT_KNEE_TO_ELBOW` or `yoga.TREE_LEFT`. Play an action repeatedly for a continuous demonstration. For a new project, copy the GLB and select the desired animation by name. The app adds its own lighting, muscle highlights, close-up cameras and live feedback.

## Reuse inside Active Trainer

The model and the exercise schedule have separate lifetimes. Android loads [mannequin.bin](../app/src/main/assets/figure/mannequin.bin) once. The portable GLB stays outside the APK.

- Pick existing poses from [WorkoutGuides](../app/src/main/java/com/activetrainer/game/motion/WorkoutGuides.kt), [DeskReliefGuides](../app/src/main/java/com/activetrainer/game/motion/DeskReliefGuides.kt), [KneeCareGuides](../app/src/main/java/com/activetrainer/game/motion/KneeCareGuides.kt), [CircuitPoses](../app/src/main/java/com/activetrainer/game/motion/CircuitPoses.kt) or [YogaGuides](../app/src/main/java/com/activetrainer/game/motion/YogaGuides.kt). For example, use `WorkoutGuides.SQUAT_READY` and `WorkoutGuides.SQUAT_DOWN` for a new two-pose movement.
- Keep the named poses and source clips when removing a schedule entry. [MoveDemo](../app/src/main/java/com/activetrainer/game/motion/MoveDemo.kt) samples the exercise independently of scoring.
- Run `./gradlew :app:exportFigure` from the repository root after changing motions. This uses the Kotlin pose solver and Python 3. Sampling defaults to 30 frames per second. Override it with a positive integer such as `-PfigureExportFps=60`. It replaces actions by name and carries forward actions absent from the current exercise list. Keep the existing GLB in place during export. A changed rig blocks reuse of archived actions until they are retargeted. Use a new model filename for a different skeleton.
- For a new walk, run or jump, reuse [BodyMotion](../app/src/main/java/com/activetrainer/game/motion/BodyMotion.kt) from the exercise’s `demoAt` function. Ground clearance is in metres. The export bakes it into the hips so other players can use the same motion without a ground solver. If you change the leg proportions, update the bind lengths in `LegMotion.reach`.
- Run `python3 -m unittest discover -s tools/figure` to check archive retention, loop continuity, jumping, marching and seated poses. Commit the GLB with motion changes.

Only mesh, rig, texture or captured clip changes need a rebuild of the Android asset. After changing a picture run `uv run --with pillow tools/figure/build_textures.py`. Run `blender --background --factory-startup --python-exit-code 1 --python tools/figure/build_athlete.py` before exporting. See [source credits](../docs/animation-sources.md) for the MakeHuman, MPFB2 and Mesh2Motion assets.
