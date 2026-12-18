<img src="assets/icon.svg" width="64" height="64" alt="">

# Active Trainer

A camera-based guided yoga and morning fitness trainer for Android (with optional USB-C → HDMI TV output).
Tracks bodies locally on the device using MediaPipe BlazePose or YOLO26-Pose LiteRT — video is never saved or uploaded.

## Sessions

- **Yoga Trainer**: Full guided pose-by-pose yoga practice with live form coaching, alignment feedback, and mastery holds.
- **Yoga Flow**: Complete 15, 20, or 30-minute yoga classes flowing smoothly from warm-up to deep stretch.
- **Morning Workout**: 10, 15, 20, or 30-minute full-body morning workouts covering warm-up, cardio, strength, and cool-down stretches with automatic rep counting.

## Build and test

Requirements: the Android SDK at `~/Android/Sdk` and JDK 21 (pinned in `mise.toml`; run `mise install`).

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
