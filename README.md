<img src="assets/icon.svg" width="64" height="64" alt="">

# Active Trainer

A camera-based guided yoga, fitness, ergonomic posture, knee-care and back-care trainer for Android (with optional USB-C → HDMI TV output).
Tracks bodies locally on the device using MediaPipe BlazePose or YOLO26-Pose LiteRT — video is never saved or uploaded.

## Sessions

Open **Yoga** to choose a level. The phone and TV show the same choices, filtered by the active profile.
Swipe between levels on a yoga detail page. Back returns to the level picker, then to all sessions.

- **Yoga for Beginners** teaches one pose at a time with live joint checks and mastery holds.
- **Intermediate Yoga** flows from warm-up to deep stretch in a 15, 20 or 30-minute class.
- **Advanced Yoga** combines 27 poses with longer balances, twists and inversions. A round takes about 20 minutes by default.

- **Morning Workout**: 10, 15, 20, or 30-minute full-body morning workouts covering warm-up, cardio, strength, and cool-down stretches with automatic rep counting and per-rep form checks (squat depth, knee lift, overhead reach) scored as good-form reps. Squats count facing the camera or side-on: the app learns how tall you stand and measures how far you come down.
- **Desk & Mouse Relief**: Targeted 5, 10, 15, or 20-minute physiotherapy & mobility routine built specifically for prolonged desk sitting, mouse, and keyboard use — covering wrists & forearms (median nerve glide, wrist flexor release), tech-neck & mouse-shoulder tension, chest opening & scapular retraction (W-to-Y wall angels, scapular rows, thoracic open-book sweeps), and hip/glute reactivation, with joint-angle checks on every held stretch and rep, and finger tracking for the hand and wrist stretches (open palms, spread fingers, wrists bent back). Moves of one body area run back to back with a short get-ready (5 s by default) showing the next starting position, and a breathing break (15 s, can be turned off) comes after each area; the 5-minute break runs straight through.
- **Finger & Hand Care**: Seated 8-minute routine for stiff fingers, coached entirely by voice in English or Persian: spider fingers, hook to fist, a hook stretch on the table, a hook grip pull, and spread and clasp. The coach shows and explains each move on large 3D hands, then keeps time, gives tips and answers what the camera sees, so nothing has to be read. Captions, the time per move and the hold length are in Settings.
- **Barber & Beauty Hands**: Seated 7 to 8-minute routine for hands that hold scissors, clippers and brushes all day, coached by voice the same way: wrist circles, an up-and-down rock, an in-and-out rock, a fingertip pluck and a one-arm glide. Finger tracking counts the reps.
- **Knee Care**: 10, 15 or 20-minute floor routine that strengthens the thighs and hips around a painful knee: quad sets, straight leg raises, short-arc quads, bridges (single-leg bridges in longer sessions) and side-lying leg lifts, done on a mat lying side-on to the camera. Reps count from the leg lift, knee straightening and hip line; a leg raise only counts with the knee straight.
- **Full-Body Burn**: 25-minute no-equipment interval workout: five rounds of five moves, 40 s on and 20 s rest, from jumping jacks, burpees and squat variations to plank walks, donkey kicks, bridges and back extensions. Standing and floor moves mix, and floor moves are shown side-on.
- **Low-Impact Cardio**: 27-minute standing cardio class with no jumping: a warm-up, five short circuits of moves like hook and knee, shoulder raise lunges, punches and side-step squats with a march between moves and a water break halfway, a burnout of runs, punches and stars, and a stretching cool-down.
- **Back Pain Core**: 10-minute floor routine for lower-back pain: single-leg bridges, side plank hip lifts, bird dog, plank, upper circle crunch, reverse crunch, tabletop toe taps and swimmer, on a mat side-on to the camera.
- **Heart Health Cardio**: 13-minute standing cardio with no jumping: ten moves of a minute each (step jacks, heel kicks, cross reaches, knee chops, swing-ups, out-out-in-in steps, front and side punches, squat and shoot, a cross step with a knee, and a victory march), a short march between them and a cool-down.
- **Neck Disc Care**: 8-minute routine for a bulging disc in the neck: a nerve floss for each arm, lying back angels, an upper-back roller and a chin-tuck hold.
- **Lower-Back Disc Care**: 6 to 7-minute routine for a bulging disc in the lower back: take the load off (over a bed, between two chairs or hanging from a bar), then open the back step by step, from lying over a pillow to a full press-up. A back that leans to one side gets a side shift at the wall first; pick the side, and what to relieve the back on, in Settings.
- **Leg Vein Care**: 10-minute routine for heavy legs and varicose veins: ankle pumps and circles, a seated march, calf raises, a wall sit, lying leg raises, bicycle legs and a rest with the legs up the wall.
- **Full-Body Stretch**: 11 to 13-minute routine for stiff bodies: sixteen gentle stretches from the lower back and hips to the neck, lying down, kneeling, then sitting.

In the three care sessions the coach says when to stop, and what to do if a move hurts. They are exercise guides and do not replace a doctor or physiotherapist.

Rounds, work, rest and break lengths for the interval, cardio, core, care and stretch sessions are under Settings. Reps count only when the body moves through a move's key poses, so holding still or doing a different move scores nothing; planks and stretches count held time.

## Muscle Explorer

Choose **Muscle Explorer** under Other sessions. Tap the coach or point with one hand to find exercises for a muscle.
Swipe the figure to turn it, use the front, side and back views or pick a muscle by name. The phone can also search
by name. Choose a movement to preview it and practice just that step with its usual voice and camera checks.

With a profile, **Activity** shows logged sets today, this calendar week or this month. Each set with at least one
repetition or a measured hold counts once per primary or secondary muscle group. Grey means no logged sets, yellow
means one, green means several and red marks the high-volume threshold in Settings. These counts describe training
history. They do not measure fatigue.

**My workout** builds a timed camera session with a warm-up and cool-down. Select muscles, duration, level, goal,
available gear and position. The floor option applies to the main intervals. The coach checks the personal exercise
catalog against limitations and recent pain reports, then adjusts the intervals using recorded form and effort.
Time spent on voice introductions and corrections can extend the session. Heart profiles keep their own programme.

**My week** stores training days and swaps for each profile. Tap a day to preview it and the adjacent control to
switch between training and rest. Choose **Use on Home** to follow that schedule from the start page. A rest day
opens the week for review. The normal daily coach remains available by switching off the schedule.

**Library** on the phone contains 897 English exercise references. Filter by muscle or gear and add a lift to a
training day for manual logging. These sets are separate from timed camera intervals. The dumbbell suggestion uses
the last comfortable weight recorded for that exercise. The app does not estimate load from video.

The offline text comes from [Free Exercise DB](https://github.com/yuhonas/free-exercise-db/tree/a304abf2afcf2d2e89db658431f2a1ae52b5ebf1),
published under [The Unlicense](https://github.com/yuhonas/free-exercise-db/blob/a304abf2afcf2d2e89db658431f2a1ae52b5ebf1/LICENSE).
The bundled TSV holds the ID, name, equipment, level, category, primary and secondary muscles and one column per
instruction. Two source entries have no instructions. No third-party photos, models or videos are included.

## Everyone's own trainer

Creating or editing a profile turns the phone upright. Back and the action for each screen stay above the
keyboard as you scroll. Saving or cancelling returns the phone to landscape.

Each page asks about one thing, including name, age, sex, a photo (a selfie, the rear camera or the gallery),
pains and limits, goal, fitness and time. With a heart condition the last three make way for one page about the heart.
Everything can be changed later in the profile, where the coach's look and voice are too.

A profile holds a person's photo, age, limitations and goals, and their own coach: a woman or a man, whose voice, how
fast they talk, music, captions and text size. They come with the person, so nobody changes them for anybody else. From
60 on, or with a heart condition or poor balance, a profile starts with large text, a slower voice, captions, calm music
and longer rests. Whoever is chosen is greeted by a page of their own, on the phone and the TV, with today's plan and one
way to start it: a raised hand, or a tap. Sessions that do not suit their limitations are left out. Photos and
profiles stay on the device.

After heart surgery or with a heart condition a person gets the [heart programme](docs/heart-programme.md): standing,
gentle, with a long warm-up and cool-down. It starts once a doctor's approval is recorded and builds up only while
sessions feel comfortable. It does not replace a doctor or a cardiac rehabilitation team.

## Choosing without the phone

Once the profiles are made, nobody has to walk up to the phone. Every page looks the same on the phone's screen and on the
TV, and is used from in front of the camera, or by touch: raise a hand and hold the pointer on a card (who trains, which
session, how it was, where it hurt), raise one hand to start, hold the left arm out to go back or to the other sessions,
the right arm out for the progress page or another session length, and cross the arms to leave a page. The small round
buttons on the phone (a new profile, editing one, settings) are only for setting things up.

When someone comes into view the coach greets them and says what the page is, what was opened, what it is for, how long it
takes, which song plays and how to choose. The name of the card under the hand is said aloud, and someone who does nothing
is told again a few times. An empty room hears nothing. People's names are only written: the coach's lines are recordings.
Settings → "Hands-free menu" has the timing and the switch for it.

## The coach

The app speaks Persian until someone picks English, in Settings or with the language button.

Every session is coached aloud in English or Persian, so it can be followed from across the room without reading. In the
first sessions the coach explains a move in full (its purpose, starting position, how to do it, the common mistake,
and in the knee and back sessions what to do if it hurts) while the figure shows it: arrows for the direction, a close-up
of small movements, and the mistake beside the right way. Later it only names the move. During the move it says the one
correction that matters most, once it lasts, and says so when it is put right. With more than one person in front of the camera, the coach names who it is talking to (left, middle or right) and shows a callout above their head; by default only a person with a form mistake shows a skeleton, with the wrong limb lit in yellow (Settings → "Display, sound & language" → "Skeleton only on mistake"). How often, how soon and how much it says is
in Settings → "Voice coach".

Knee Care, Back Pain Core, the three care sessions and the two hand routines ask a signed-in person how much it hurts, 0 to 10, before and after; hold a
raised hand over a number or tap it. The dashboard charts training per week, pain before and after each session, and the best
set of every move. All of it stays on the device.

The words are in `tools/voice/`; see [docs/voice-credits.md](docs/voice-credits.md).

## Build and test

Requirements: the Android SDK at `~/Android/Sdk` and JDK 25 (pinned in `mise.toml`; run `mise install`).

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

The [reusable 3D library](models/README.md) includes a standalone [athlete.glb](models/athlete.glb) with
named movements. The session panel plays the next movement beside its name, including during rest.

Every exercise is demonstrated by a lifelike 3D athlete with photographed skin, drawn on the device and posed from the same
guide the form checks use. The muscles under load at each moment turn red, on the figure and on the body map. Limbs turn green or amber with the live form status. Jumping Jacks plays a
motion-capture clip. Settings → "Coach" picks a man or a woman, dressed for training: in running shoes when the session is done standing, barefoot on the mat. Both are built from the CC0 [MakeHuman / MPFB2](https://github.com/makehumancommunity/mpfb2)
base mesh and rig by `blender --background --python tools/figure/build_athlete.py`, with skin, hair, eyes and clothes from the
MakeHuman asset packs ([sources and licences](docs/animation-sources.md)); the clip is CC0 from
[Mesh2Motion](https://github.com/Mesh2Motion/mesh2motion-app) (commit `342da14`). It is drawn with OpenGL ES 3,
or with plain Canvas drawing and a notice where that is unavailable. Settings → "3D demo figure" switches back to the line figure.

Hands are posed in code too: each guide can set the knuckle bend, finger-joint bend, spread, wrist bend
and tilt, thumb bend and palm direction (`GuideHand`). Desk Relief's hand moves (hook to fist, spread and
clasp, spider press, hook grip) and the whole of both hand routines fill the demo with the figure's hands; nerve glide, prayer and overhead reach show a close-up
beside the figure. A numbered step line under the demo names the pose being shown. Settings → "Hand close-up"
turns the close-up off.

Knee Care's floor moves are drawn side-on (`GuideView.FACING_RIGHT` / `FACING_LEFT`): the camera turns
a quarter round, and a trunk lying down takes the pelvis with it so the figure lies flat.

For new moves, see [docs/animation-sources.md](docs/animation-sources.md): free sources, what each
license allows, and how to add a clip. The [MoveKit exercise database](https://movekit-dev.github.io/exercise-database/)
is the best paid source (clean MP4s need a pack; its watermarked previews must not ship).

## Music

Desk & Mouse Relief, Knee Care, Back Pain Core and the workouts play upbeat house and EDM; yoga and the hand routines play calm loops.
Settings → "Display, sound & language" → "Music style" can override this for every session. The upbeat tracks are CC0 releases
from OpenGameArt; [docs/music-credits.md](docs/music-credits.md) lists each track, artist and source.

## Fonts

Bundled under the SIL Open Font License 1.1: [Inter 4.1](https://github.com/rsms/inter) for English and
[Vazirmatn](https://github.com/rastikerdar/vazirmatn) for Persian.
