<img src="assets/icon.svg" width="64" height="64" alt="">

# Active Trainer

A camera-based guided yoga, morning fitness, and ergonomic posture trainer for Android (with optional USB-C → HDMI TV output).
Tracks bodies locally on the device using MediaPipe BlazePose or YOLO26-Pose LiteRT — video is never saved or uploaded.

## Sessions

- **Yoga Trainer**: Full guided pose-by-pose yoga practice with live form coaching, joint-angle checks shown on your body (knees, elbows, arms, trunk lean), and mastery holds.
- **Yoga Flow**: Complete 15, 20, or 30-minute yoga classes flowing smoothly from warm-up to deep stretch.
- **Morning Workout**: 10, 15, 20, or 30-minute full-body morning workouts covering warm-up, cardio, strength, and cool-down stretches with automatic rep counting and per-rep form checks (squat depth, knee lift, overhead reach) scored as good-form reps.
- **Desk & Mouse Relief**: Targeted 5, 10, 15, or 20-minute physiotherapy & mobility routine built specifically for prolonged desk sitting, mouse, and keyboard use — covering wrists & forearms (median nerve glide, wrist flexor release), tech-neck & mouse-shoulder tension, chest opening & scapular retraction (W-to-Y wall angels, scapular rows, thoracic open-book sweeps), and hip/glute reactivation, with joint-angle checks on every held stretch and rep, and finger tracking for the hand and wrist stretches (open palms, spread fingers, wrists bent back).

## Build and test

Requirements: the Android SDK at `~/Android/Sdk` and JDK 21 (pinned in `mise.toml`; run `mise install`).

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## GitHub releases

Every push to `main` (as well as manual `v*` tags) runs the tests and lint, signs the release APK,
and publishes it with a SHA-256 checksum on GitHub Releases. Pushes to `main` are tagged
automatically as `v<major>.<minor>.<commit-count>` with a matching `versionCode` so Android
treats each build as an in-place upgrade. The workflow checks that the APK is signed with the
expected certificate. GitHub Actions uses the `APK_SIGNING_KEYSTORE_BASE64` and
`APK_SIGNING_KEYSTORE_PASSWORD` repository secrets.

## Guided animations

Source for new exercise demo animations: the [MoveKit exercise database](https://movekit-dev.github.io/exercise-database/).
Its metadata is CC BY 4.0, but the clean MP4 clips need a paid pack, and the watermarked previews
must not ship. It has no yoga poses. See [docs/animation-sources.md](docs/animation-sources.md) for
the license terms, a map from our exercises to MoveKit slugs, and the open alternatives.

## Fonts

Bundled under the SIL Open Font License 1.1: [Inter 4.1](https://github.com/rsms/inter) for English and
[Vazirmatn](https://github.com/rastikerdar/vazirmatn) for Persian.
