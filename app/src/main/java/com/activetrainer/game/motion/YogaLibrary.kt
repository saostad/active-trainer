package com.activetrainer.game.motion

import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.YogaDuration

internal enum class YogaPhase(
    private val enTitle: String,
    private val faTitle: String,
    val accentColor: Int,
) {
    WARM_UP("Warm-Up", "گرم‌کردن", 0xFF38BDF8.toInt()),
    STRENGTH("Standing Strength", "قدرت ایستاده", 0xFF34D399.toInt()),
    BALANCE("Balance & Focus", "تعادل و تمرکز", 0xFFA78BFA.toInt()),
    COOLDOWN("Deep Stretch", "کشش عمیق", 0xFF2DD4BF.toInt());

    val title: String get() = tr(enTitle, faTitle)
}

internal enum class YogaPose(
    private val enTitle: String,
    private val faTitle: String,
    private val enSanskrit: String,
    private val faSanskrit: String,
    val phase: YogaPhase,
    val guide: PoseGuide,
    private val enCue: String,
    private val faCue: String,
    private val enBreatheCue: String,
    private val faBreatheCue: String,
) {
    MOUNTAIN(
        "Mountain", "کوه",
        "Tadasana", "تاداسانا",
        YogaPhase.WARM_UP, YogaGuides.MOUNTAIN,
        "Stand tall with feet together & relax arms by your sides",
        "صاف و کشیده بایست، پاها جفت و دست‌ها رها در کنار بدن",
        "Deep inhale through your nose",
        "دم عمیق از راه بینی",
    ),
    UPWARD_SALUTE(
        "Upward Salute", "سلام به آسمان",
        "Urdhva Hastasana", "اوردوا هاستاسانا",
        YogaPhase.WARM_UP, YogaGuides.UPWARD_SALUTE,
        "Reach both arms straight up toward the sky",
        "هر دو دست را صاف و کشیده به سوی آسمان بالا ببر",
        "Lift tall as you breathe in",
        "با هر دم، بلندتر کش بیا",
    ),
    STAR_STRETCH(
        "Star Stretch", "کشش ستاره",
        "Utthita Tadasana", "اوتیتا تاداسانا",
        YogaPhase.WARM_UP, YogaGuides.STAR_STRETCH,
        "Step feet wide and open arms high into a big star",
        "پاها را باز کن و دست‌ها را مثل یک ستاره بزرگ بالا ببر",
        "Expand your chest & shoulders",
        "قفسه سینه و شانه‌ها را باز کن",
    ),
    SIDE_BEND_LEFT(
        "Crescent Moon · Left", "هلال ماه · چپ",
        "Ardha Chandrasana", "آردا چاندراسانا",
        YogaPhase.WARM_UP, YogaGuides.SIDE_BEND_LEFT,
        "Reach your right arm overhead and lean gently left",
        "دست راست را بالای سر ببر و به‌آرامی به چپ خم شو",
        "Breathe into your right ribs",
        "نفس را در پهلوی راستت جاری کن",
    ),
    SIDE_BEND_RIGHT(
        "Crescent Moon · Right", "هلال ماه · راست",
        "Ardha Chandrasana", "آردا چاندراسانا",
        YogaPhase.WARM_UP, YogaGuides.SIDE_BEND_LEFT.mirrored(),
        "Reach your left arm overhead and lean gently right",
        "دست چپ را بالای سر ببر و به‌آرامی به راست خم شو",
        "Breathe into your left ribs",
        "نفس را در پهلوی چپت جاری کن",
    ),
    CHAIR(
        "Chair Pose", "حرکت صندلی",
        "Utkatasana", "اوتکاتاسانا",
        YogaPhase.STRENGTH, YogaGuides.CHAIR,
        "Bend both knees like sitting back & raise arms high",
        "هر دو زانو را مثل نشستن روی صندلی خم کن و دست‌ها را بالا ببر",
        "Strong legs, steady breath",
        "پاهای قوی، تنفس آرام و منظم",
    ),
    WARRIOR_ONE_LEFT(
        "Warrior I · Left", "جنگجوی ۱ · چپ",
        "Virabhadrasana I", "ویرابادراسانا ۱",
        YogaPhase.STRENGTH, YogaGuides.WARRIOR_ONE_LEFT,
        "Wide stance, bend your left knee & lift both arms",
        "پاها را باز کن، زانوی چپ را خم کن و هر دو دست را بالا ببر",
        "Keep your chest proud",
        "قفسه سینه را باز و استوار نگه دار",
    ),
    WARRIOR_ONE_RIGHT(
        "Warrior I · Right", "جنگجوی ۱ · راست",
        "Virabhadrasana I", "ویرابادراسانا ۱",
        YogaPhase.STRENGTH, YogaGuides.WARRIOR_ONE_LEFT.mirrored(),
        "Wide stance, bend your right knee & lift both arms",
        "پاها را باز کن، زانوی راست را خم کن و هر دو دست را بالا ببر",
        "Square shoulders forward",
        "شانه‌ها را صاف رو به جلو نگه دار",
    ),
    WARRIOR_TWO_LEFT(
        "Warrior II · Left", "جنگجوی ۲ · چپ",
        "Virabhadrasana II", "ویرابادراسانا ۲",
        YogaPhase.STRENGTH, YogaGuides.WARRIOR_TWO_LEFT,
        "Bend your left knee & stretch arms wide horizontally",
        "زانوی چپ را خم کن و دست‌ها را افقی به دو طرف باز کن",
        "Gaze steadily forward",
        "با آرامش و تمرکز به روبه‌رو نگاه کن",
    ),
    WARRIOR_TWO_RIGHT(
        "Warrior II · Right", "جنگجوی ۲ · راست",
        "Virabhadrasana II", "ویرابادراسانا ۲",
        YogaPhase.STRENGTH, YogaGuides.WARRIOR_TWO_LEFT.mirrored(),
        "Bend your right knee & stretch arms wide horizontally",
        "زانوی راست را خم کن و دست‌ها را افقی به دو طرف باز کن",
        "Hold strong & calm",
        "قوی و آرام در حرکت بمان",
    ),
    PEACEFUL_WARRIOR_LEFT(
        "Peaceful Warrior · Left", "جنگجوی آرام · چپ",
        "Viparita Virabhadrasana", "ویپاریتا ویرابادراسانا",
        YogaPhase.STRENGTH, YogaGuides.PEACEFUL_WARRIOR_LEFT,
        "Bend left knee, lift left arm high & reach right hand down",
        "زانوی چپ را خم کن، دست چپ را بالا و دست راست را پایین ببر",
        "Open your front side",
        "پهلوی جلو را کاملاً باز کن",
    ),
    PEACEFUL_WARRIOR_RIGHT(
        "Peaceful Warrior · Right", "جنگجوی آرام · راست",
        "Viparita Virabhadrasana", "ویپاریتا ویرابادراسانا",
        YogaPhase.STRENGTH, YogaGuides.PEACEFUL_WARRIOR_LEFT.mirrored(),
        "Bend right knee, lift right arm high & reach left hand down",
        "زانوی راست را خم کن، دست راست را بالا و دست چپ را پایین ببر",
        "Lengthen & breathe",
        "کشش بگیر و آرام نفس بکش",
    ),
    GODDESS(
        "Goddess Squat", "اسکات الهه",
        "Utkata Konasana", "اوتکاتا کوناسانا",
        YogaPhase.STRENGTH, YogaGuides.GODDESS,
        "Wide knees bent & bend elbows up into cactus arms",
        "پاها را باز و زانوها را خم کن، آرنج‌ها را مثل کاکتوس بالا بگیر",
        "Root through both heels",
        "وزنت را محکم روی پاشنه‌ها بگذار",
    ),
    TRIANGLE_LEFT(
        "Triangle · Left", "مثلث · چپ",
        "Trikonasana", "تریکوناسانا",
        YogaPhase.BALANCE, YogaGuides.TRIANGLE_LEFT,
        "Wide straight legs, reach left arm down & right arm high",
        "پاها باز و صاف، دست چپ را پایین و دست راست را بالا ببر",
        "Stack your shoulders open",
        "شانه‌ها را در یک خط باز نگه دار",
    ),
    TRIANGLE_RIGHT(
        "Triangle · Right", "مثلث · راست",
        "Trikonasana", "تریکوناسانا",
        YogaPhase.BALANCE, YogaGuides.TRIANGLE_LEFT.mirrored(),
        "Wide straight legs, reach right arm down & left arm high",
        "پاها باز و صاف، دست راست را پایین و دست چپ را بالا ببر",
        "Long spine, calm breath",
        "ستون فقرات کشیده، نفس آرام",
    ),
    TREE_LEFT(
        "Tree · Left", "درخت · چپ",
        "Vrksasana", "ورکشاسانا",
        YogaPhase.BALANCE, YogaGuides.TREE_LEFT,
        "Balance on your right leg, lift left foot & bring palms together",
        "روی پای راست تعادل بگیر، پای چپ را بالا بیاور و کف دست‌ها را جفت کن",
        "Find a steady focal point",
        "روی یک نقطه ثابت تمرکز کن",
    ),
    TREE_RIGHT(
        "Tree · Right", "درخت · راست",
        "Vrksasana", "ورکشاسانا",
        YogaPhase.BALANCE, YogaGuides.TREE_LEFT.mirrored(),
        "Balance on your left leg, lift right foot & bring palms together",
        "روی پای چپ تعادل بگیر، پای راست را بالا بیاور و کف دست‌ها را جفت کن",
        "Stand rooted like a tree",
        "مثل یک درخت ریشه‌دار و استوار بایست",
    ),
    STORK_LEFT(
        "Crane Balance · Left", "تعادل لک‌لک · چپ",
        "Eka Pada Pranamasana", "اکا پادا پراناماسانا",
        YogaPhase.BALANCE, YogaGuides.STORK_LEFT,
        "Lift your left knee high with arms stretched out for balance",
        "زانوی چپ را بالا بیاور و دست‌ها را برای تعادل به دو طرف باز کن",
        "Soft shoulders, steady core",
        "شانه‌ها رها، شکم محکم و متعادل",
    ),
    STORK_RIGHT(
        "Crane Balance · Right", "تعادل لک‌لک · راست",
        "Eka Pada Pranamasana", "اکا پادا پراناماسانا",
        YogaPhase.BALANCE, YogaGuides.STORK_LEFT.mirrored(),
        "Lift your right knee high with arms stretched out for balance",
        "زانوی راست را بالا بیاور و دست‌ها را برای تعادل به دو طرف باز کن",
        "Breathe smoothly & balance",
        "آرام نفس بکش و تعادلت را حفظ کن",
    ),
    VICTORY_STAR(
        "Sun Star", "ستاره خورشید",
        "Utthita Tadasana", "اوتیتا تاداسانا",
        YogaPhase.COOLDOWN, YogaGuides.STAR_STRETCH,
        "Open wide and shine your arms up into a calm Sun Star",
        "دست‌ها را باز کن و مثل ستاره خورشید آرام به بالا بکش",
        "Slow, relaxed exhale",
        "بازدم آهسته و آرامش‌بخش",
    ),
    PRAYER_MOUNTAIN(
        "Heart Center", "مرکز قلب",
        "Anjali Mudra", "آنجالی مودرا",
        YogaPhase.COOLDOWN, YogaGuides.PRAYER_MOUNTAIN,
        "Feet together, bring hands calmly to heart center",
        "پاها را جفت کن و دست‌ها را با آرامش جلوی قلبت قرار بده",
        "Rest & celebrate your flow",
        "استراحت کن و از تمرینت لذت ببر",
    );

    val title: String get() = tr(enTitle, faTitle)
    val sanskrit: String get() = tr(enSanskrit, faSanskrit)
    val cue: String get() = tr(enCue, faCue)
    val breatheCue: String get() = tr(enBreatheCue, faBreatheCue)
}

internal data class YogaFormFeedback(
    val status: LimbMatchStatus?,
    val alignment: Float,
    val aligned: Boolean,
    val coachingCue: String,
    val form: FormReport = FormReport.EMPTY,
)

/** Joint-angle targets for each yoga pose. Right-side poses mirror the left-side ones. */
internal object YogaFormTargets {
    private val straightKnees = CommonTargets.straightKnees
    private val straightElbows = CommonTargets.straightElbows
    private val armsOverhead = CommonTargets.armsOverhead
    private val armsOut = CommonTargets.armsOut
    private val armsDown = CommonTargets.armsDown
    private val upright = CommonTargets.upright
    private val levelShoulders = CommonTargets.levelShoulders

    /** Front knee of a lunge stance: thigh close to level. */
    private fun frontKnee(angle: BodyAngle) = AngleTarget(angle, 100f, toleranceScale = 1.2f)
    private fun backKnee(angle: BodyAngle) = AngleTarget(angle, CommonTargets.STRAIGHT, AngleRule.AT_LEAST)

    fun forPose(pose: YogaPose): List<AngleTarget> = when (pose) {
        YogaPose.MOUNTAIN -> straightKnees + armsDown + upright + levelShoulders
        YogaPose.UPWARD_SALUTE -> armsOverhead + straightElbows + upright
        YogaPose.STAR_STRETCH, YogaPose.VICTORY_STAR -> listOf(
            AngleTarget(BodyAngle.LEFT_SHOULDER, 135f),
            AngleTarget(BodyAngle.RIGHT_SHOULDER, 135f),
        ) + straightElbows + straightKnees
        YogaPose.SIDE_BEND_LEFT -> CommonTargets.sideBendLeft() + straightKnees
        YogaPose.CHAIR -> armsOverhead + straightElbows + upright
        YogaPose.WARRIOR_ONE_LEFT -> listOf(frontKnee(BodyAngle.LEFT_KNEE), backKnee(BodyAngle.RIGHT_KNEE)) + armsOverhead + upright
        YogaPose.WARRIOR_TWO_LEFT -> listOf(frontKnee(BodyAngle.LEFT_KNEE), backKnee(BodyAngle.RIGHT_KNEE)) + armsOut + upright
        YogaPose.PEACEFUL_WARRIOR_LEFT -> listOf(
            frontKnee(BodyAngle.LEFT_KNEE),
            backKnee(BodyAngle.RIGHT_KNEE),
            AngleTarget(BodyAngle.LEFT_SHOULDER, 170f, AngleRule.AT_LEAST),
        )
        YogaPose.GODDESS -> listOf(
            AngleTarget(BodyAngle.LEFT_KNEE, 100f, toleranceScale = 1.2f),
            AngleTarget(BodyAngle.RIGHT_KNEE, 100f, toleranceScale = 1.2f),
        ) + CommonTargets.cactusElbows + armsOut + upright
        YogaPose.TRIANGLE_LEFT -> straightKnees + armsOut +
            AngleTarget(BodyAngle.TRUNK, -40f, AngleRule.AT_LEAST, toleranceScale = 0.67f)
        YogaPose.TREE_LEFT -> listOf(
            AngleTarget(BodyAngle.LEFT_KNEE, 90f, AngleRule.AT_MOST),
            AngleTarget(BodyAngle.RIGHT_KNEE, CommonTargets.STRAIGHT, AngleRule.AT_LEAST),
        ) + upright
        // The lifted knee comes toward the camera, which the picture cannot measure; check the standing leg and arms.
        YogaPose.STORK_LEFT -> listOf(AngleTarget(BodyAngle.RIGHT_KNEE, CommonTargets.STRAIGHT, AngleRule.AT_LEAST)) + armsOut + straightElbows
        YogaPose.PRAYER_MOUNTAIN -> straightKnees + upright + levelShoulders
        YogaPose.SIDE_BEND_RIGHT -> forPose(YogaPose.SIDE_BEND_LEFT).mirrored()
        YogaPose.WARRIOR_ONE_RIGHT -> forPose(YogaPose.WARRIOR_ONE_LEFT).mirrored()
        YogaPose.WARRIOR_TWO_RIGHT -> forPose(YogaPose.WARRIOR_TWO_LEFT).mirrored()
        YogaPose.PEACEFUL_WARRIOR_RIGHT -> forPose(YogaPose.PEACEFUL_WARRIOR_LEFT).mirrored()
        YogaPose.TRIANGLE_RIGHT -> forPose(YogaPose.TRIANGLE_LEFT).mirrored()
        YogaPose.TREE_RIGHT -> forPose(YogaPose.TREE_LEFT).mirrored()
        YogaPose.STORK_RIGHT -> forPose(YogaPose.STORK_LEFT).mirrored()
    }
}

/** How strictly joint angles are judged, and whether the picture is mirrored (which decides left from right). */
internal data class FormCheckConfig(
    val angleToleranceDegrees: Float,
    val mirrored: Boolean,
    /** How far down a squat must go to count, as a share of standing height. */
    val squatDepth: Float = AppSettings().squatDepthPercent / 100f,
    /** Only correct reps count. */
    val strict: Boolean = AppSettings().strictCoach,
    /** Standing still for this long in a move, or moving this long without a rep that counts, is worth a word. */
    val idleMs: Long = AppSettings().coachIdleSeconds * 1000L,
    val missedRepMs: Long = AppSettings().coachMissedRepSeconds * 1000L,
    /** A rep done in less than this share of the demonstration's time is rushed; 0 never minds. */
    val fastestRep: Float = AppSettings().fastestRepPercent / 100f,
) {
    companion object {
        fun from(settings: AppSettings) =
            FormCheckConfig(
                settings.formAngleToleranceDegrees, settings.mirrorView, settings.squatDepthPercent / 100f, settings.strictCoach,
                settings.coachIdleSeconds * 1000L, settings.coachMissedRepSeconds * 1000L, settings.fastestRepPercent / 100f,
            )
    }
}

internal object YogaFormCoach {
    fun coach(
        pose: YogaPose,
        motion: MotionPose?,
        tolerance: Float,
        form: FormCheckConfig = FormCheckConfig.from(AppSettings()),
    ): YogaFormFeedback {
        if (motion == null) {
            return YogaFormFeedback(
                null,
                0f,
                false,
                tr("Step into full view with head, hands, and feet visible", "کامل وارد کادر شو تا سر، دست‌ها و پاها دیده شوند"),
            )
        }
        val status = pose.guide.evaluateLimbs(motion, tolerance)
        val report = FormChecker.evaluate(MoveForms.of(pose), motion, form.angleToleranceDegrees)
        val aligned = status.allMatched && report.allOk
        val worst = report.worst
        val cue = when {
            aligned -> tr("Great alignment! ${pose.breatheCue}", "فرم عالیه! ${pose.breatheCue}")
            // Once the overall shape is close, name the one joint that is furthest off, with its angle.
            worst != null && status.matchedCount >= 3 -> worst.cue(form.mirrored)
            !status.leftArm && !status.rightArm -> tr("Adjust both arms to match the guide", "هر دو دستت را مطابق راهنما تنظیم کن")
            !status.leftArm -> tr("Match your left elbow & hand to the guide", "آرنج و دست چپت را مطابق راهنما قرار بده")
            !status.rightArm -> tr("Match your right elbow & hand to the guide", "آرنج و دست راستت را مطابق راهنما قرار بده")
            !status.leftLeg && !status.rightLeg -> tr("Adjust your stance & bend/lift knees to match", "ایستادن و خم یا بالا بردن زانوها را مطابق راهنما تنظیم کن")
            !status.leftLeg -> tr("Check your left knee & foot placement", "جای زانو و پای چپت را تنظیم کن")
            !status.rightLeg -> tr("Check your right knee & foot placement", "جای زانو و پای راستت را تنظیم کن")
            worst != null -> worst.cue(form.mirrored)
            else -> tr("Center your torso upright over your hips", "بالاتنه را صاف و عمود روی لگن نگه دار")
        }
        val alignment = report.score?.let { (status.ratio + it) / 2f } ?: status.ratio
        return YogaFormFeedback(status, alignment, aligned, cue, report)
    }
}

/** What the coach may mention about a yoga pose: its joints once the person is about in it, and before that, to look at the figure. */
internal fun personForm(slot: Int, feedback: YogaFormFeedback?, pose: MotionPose?): PersonForm {
    val aligned = feedback?.aligned == true
    val lost = !aligned && (feedback?.status?.matchedCount ?: 0) < 3
    val unexplained = !aligned && feedback?.form?.allOk != false
    return PersonForm(
        slot, feedback?.form.takeUnless { lost }, held = true, good = aligned,
        extra = SpokenFault(FormFault.WATCH_ME).takeIf { lost || unexplained }, x = pose?.hipCenter?.x,
    )
}

internal data class ScheduledYogaStep(
    val index: Int,
    val pose: YogaPose,
    val holdMs: Long,
    val restMs: Long,
    val phase: YogaPhase = pose.phase,
) {
    val totalMs: Long get() = holdMs + restMs
}

internal object YogaSessionPlanner {
    private val trainingOrder = listOf(
        YogaPose.MOUNTAIN,
        YogaPose.UPWARD_SALUTE,
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
        YogaPose.CHAIR,
        YogaPose.WARRIOR_ONE_LEFT,
        YogaPose.WARRIOR_ONE_RIGHT,
        YogaPose.WARRIOR_TWO_LEFT,
        YogaPose.WARRIOR_TWO_RIGHT,
        YogaPose.GODDESS,
        YogaPose.TRIANGLE_LEFT,
        YogaPose.TRIANGLE_RIGHT,
        YogaPose.TREE_LEFT,
        YogaPose.TREE_RIGHT,
        YogaPose.PRAYER_MOUNTAIN,
    )

    private val warmUpPool = listOf(
        YogaPose.MOUNTAIN,
        YogaPose.UPWARD_SALUTE,
        YogaPose.STAR_STRETCH,
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
    )

    private val strengthPool = listOf(
        YogaPose.CHAIR,
        YogaPose.WARRIOR_ONE_LEFT,
        YogaPose.WARRIOR_ONE_RIGHT,
        YogaPose.WARRIOR_TWO_LEFT,
        YogaPose.WARRIOR_TWO_RIGHT,
        YogaPose.PEACEFUL_WARRIOR_LEFT,
        YogaPose.PEACEFUL_WARRIOR_RIGHT,
        YogaPose.GODDESS,
    )

    private val balancePool = listOf(
        YogaPose.TRIANGLE_LEFT,
        YogaPose.TRIANGLE_RIGHT,
        YogaPose.TREE_LEFT,
        YogaPose.TREE_RIGHT,
        YogaPose.STORK_LEFT,
        YogaPose.STORK_RIGHT,
    )

    private val cooldownPool = listOf(
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
        YogaPose.VICTORY_STAR,
        YogaPose.UPWARD_SALUTE,
        YogaPose.PRAYER_MOUNTAIN,
    )

    fun buildTrainingCurriculum(): List<YogaPose> = trainingOrder

    fun buildFlowSchedule(duration: YogaDuration, holdSeconds: Int, restSeconds: Int): List<ScheduledYogaStep> =
        buildFlowSchedule(duration.minutes * 60, holdSeconds, restSeconds)

    fun buildFlowSchedule(totalSeconds: Int, holdSeconds: Int, restSeconds: Int): List<ScheduledYogaStep> {
        val safeHold = holdSeconds.coerceIn(10, 60)
        val safeRest = restSeconds.coerceIn(2, 15)
        val totalMs = totalSeconds.coerceAtLeast(safeHold + safeRest) * 1000L
        val stepMs = (safeHold + safeRest) * 1000L
        val count = (totalMs / stepMs).toInt().coerceAtLeast(4)

        val warmCount = (count * 0.16f).toInt().coerceAtLeast(1)
        val coolCount = (count * 0.20f).toInt().coerceAtLeast(2)
        val midCount = (count - warmCount - coolCount).coerceAtLeast(1)
        val strengthCount = ((midCount * 0.60f).toInt()).coerceAtLeast(1)
        val balanceCount = (midCount - strengthCount).coerceAtLeast(0)

        val sequence = buildList {
            repeat(warmCount) { add(warmUpPool[it % warmUpPool.size] to YogaPhase.WARM_UP) }
            repeat(strengthCount) { add(strengthPool[it % strengthPool.size] to YogaPhase.STRENGTH) }
            repeat(balanceCount) { add(balancePool[it % balancePool.size] to YogaPhase.BALANCE) }
            repeat(coolCount) { index ->
                val pose = if (index == coolCount - 1) YogaPose.PRAYER_MOUNTAIN
                    else cooldownPool[index % (cooldownPool.size - 1)]
                add(pose to YogaPhase.COOLDOWN)
            }
        }
        val steps = sequence.mapIndexed { index, (pose, phase) ->
            ScheduledYogaStep(index, pose, safeHold * 1000L, safeRest * 1000L, phase)
        }.toMutableList()

        // Adjust final step holdMs slightly so total scheduled duration matches totalMs cleanly
        val usedMs = steps.sumOf { it.totalMs }
        val deltaMs = totalMs - usedMs
        if (deltaMs != 0L && steps.isNotEmpty()) {
            val last = steps.last()
            steps[steps.lastIndex] = last.copy(holdMs = (last.holdMs + deltaMs).coerceAtLeast(5000L))
        }
        return steps
    }
}
