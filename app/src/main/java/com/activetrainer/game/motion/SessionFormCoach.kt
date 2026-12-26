package com.activetrainer.game.motion

import com.activetrainer.i18n.tr

/** What to draw on one person's body: the checked angles, and which of them are shown without a verdict. */
internal data class AngleReadout(
    val report: FormReport,
    val neutral: Set<AngleTarget>,
    /** The mistakes to show on the body itself. */
    val wrong: List<FormCheckResult> = emptyList(),
)

/**
 * Joint-angle coaching across the exercises of a session (Morning Workout, Desk Relief), for every person in view.
 * Held stretches are judged frame by frame; repeated movements are judged once per rep. It learns each person's
 * standing leg lengths as they move, for the knee-bend and thigh-raise angles.
 */
internal class SessionFormCoach(playerCount: Int, private val config: FormCheckConfig) {
    private val size = playerCount.coerceAtLeast(1)
    private val legs = Array(size) { LegCalibration() }
    private val trackers = Array(size) { RepFormTracker() }
    private val lastRep = arrayOfNulls<FormReport>(size)
    private val holdReports = arrayOfNulls<FormReport>(size)
    private val watches = Array(size) { MoveWatch() }

    /** Reps found right that the session has not been told about yet. */
    private val approved = IntArray(size)
    private var form = ExerciseForm.NONE
    private var settleMs = 0L

    /** Reps judged, and reps with good form, across the session and in the current exercise. */
    val judgedReps = IntArray(size)
    val goodReps = IntArray(size)
    val stepJudgedReps = IntArray(size)
    val stepGoodReps = IntArray(size)

    val checksReps: Boolean get() = form.reps.isNotEmpty()

    /** The current exercise reads fingers or wrists. */
    val usesHands: Boolean get() = form.usesHands

    /** Share of judged reps with good form across the session, or null before any rep was judged. */
    val goodFormShare: Float?
        get() = judgedReps.sum().takeIf { it > 0 }?.let { goodReps.sum().toFloat() / it }

    /** Starts coaching [exercise]'s checks; a rep of the previous exercise still settling is judged first. */
    fun startExercise(exercise: ExerciseForm, tempoMs: Long) {
        for (slot in 0 until size) trackers[slot].finish()?.let { record(slot, it) }
        form = exercise
        settleMs = (tempoMs * SETTLE_SHARE_OF_TEMPO).toLong()
        trackers.forEach { it.reset() }
        stepJudgedReps.fill(0)
        stepGoodReps.fill(0)
        lastRep.fill(null)
        holdReports.fill(null)
        watches.forEach { it.reset() }
        approved.fill(0)
    }

    fun startMove(move: CircuitMove) = startExercise(MoveForms.of(move, config.mirrored), move.moveMs + move.holdMs)

    /**
     * Coaches one frame for [slot]. Returns [update] with its cue naming the joint furthest off, and a held
     * stretch only counted as aligned when its angles are right too. A strict coach lets a rep count only once it has
     * been judged and found right, so it may come a moment after the counter's.
     */
    fun coach(slot: Int, pose: MotionPose?, update: TrackUpdate, dtMs: Long, working: Boolean): TrackUpdate {
        if (slot !in 0 until size) return update
        if (pose != null) legs[slot].observe(pose, dtMs, resting = !working)
        val watch = watches[slot]
        watch.see(pose)
        if (!working) return update
        val pace = form.pace

        if (form.hold.isNotEmpty() || form.reps.isEmpty()) {
            val report = if (form.hold.isEmpty()) null else FormChecker.evaluate(form.hold, pose, config.angleToleranceDegrees, legs[slot])
            holdReports[slot] = report
            if (pace != null) {
                if (watch.observe(dtMs, pose, pace, config, arrived = update.repAdded || update.stretchAligned)) watch.say(FormFault.WATCH_ME)
                if (update.repAdded) watch.repCounted(pace, config)
                watch.observeTimed(dtMs, pose, pace, config)
            }
            val slack = pace != null && config.strict && watch.slacking
            val watched = update.copy(fault = update.fault ?: watch.saying, stretchAligned = update.stretchAligned && !slack)
            val worst = report?.worst ?: return watched
            val shapeClose = update.stretchAligned || (update.stretchStatus?.matchedCount ?: 0) >= NEARLY_LIMBS
            return watched.copy(stretchAligned = false, cue = if (shapeClose) worst.cue(config.mirrored) else update.cue)
        }

        val tracker = trackers[slot]
        tracker.observe(form.reps, pose, config.angleToleranceDegrees, legs[slot], dtMs)?.let { judge(slot, it) }
        if (update.repAdded) {
            tracker.repCounted(update.repSide, settleMs)?.let { judge(slot, it) }
            tracker.rightAlready()?.let { judge(slot, it) }
        }
        if (pace != null) {
            if (watch.observe(dtMs, pose, pace, config, update.repAdded) && !tracker.pending) {
                // Something kept every rep from counting: the joint that fell short, or else it was another move.
                val report = tracker.attempt()
                val lazy = watch.lazy(pace)
                if (!report.allOk) record(slot, report) else if (!lazy) watch.say(FormFault.WATCH_ME)
            }
            if (update.repAdded) watch.repCounted(pace, config)
        }
        val counts = if (config.strict) approved[slot] > 0 else update.repAdded
        if (config.strict && counts) approved[slot]--
        val fault = lastRep[slot]?.worst
        val cue = if (fault == null || pose == null) update.cue else {
            (if (config.strict) tr("Not counted · ", "شمرده نشد · ") else tr("Last rep · ", "تکرار قبلی · ")) + fault.cue(config.mirrored)
        }
        return update.copy(repAdded = counts, cue = cue, fault = update.fault ?: watch.saying)
    }

    private fun judge(slot: Int, report: FormReport) {
        val complete = form.pace?.let(watches[slot]::lazy) != true
        record(slot, report, complete)
        // What the camera could not see is not held against the person.
        if (report.allOk && complete) approved[slot]++
    }

    /**
     * What the spoken coach may mention about [slot]. [ownMistake] is for a held shape judged as a whole: being nearly
     * in it but not quite is then the move's own common mistake.
     */
    fun personForm(slot: Int, update: TrackUpdate?, countedReps: Int, held: Boolean, ownMistake: Boolean = false): PersonForm {
        val timed = form.pace != null && form.reps.isEmpty()
        val holding = held || (timed && form.hold.isNotEmpty())
        val report = if (form.hold.isNotEmpty()) holdReports[slot] else lastRep[slot]
        // Out of the pose altogether, one joint at a time would never get anybody into it.
        val lost = held && update != null && !update.stretchAligned && (update.stretchStatus?.let { it.matchedCount < NEARLY_LIMBS } ?: (report?.allOk != false))
        val nearly = held && update != null && !update.stretchAligned && !lost && report?.allOk != false
        val extra = update?.fault ?: when {
            lost -> SpokenFault(FormFault.WATCH_ME)
            nearly -> SpokenFault(if (ownMistake) SpokenCorrections.MOVE_MISTAKE else FormFault.WATCH_ME)
            else -> null
        }
        return PersonForm(
            slot = slot,
            report = report.takeUnless { lost },
            judgedReps = stepJudgedReps[slot],
            goodReps = stepGoodReps[slot],
            countedReps = countedReps,
            held = holding,
            good = update?.stretchAligned == true,
            extra = extra,
            now = if (form.reps.isEmpty()) null else trackers[slot].wrongNow,
            x = watches[slot].x,
        )
    }

    /** The angles to draw on [slot]'s body, or null when the exercise checks none. */
    fun readout(slot: Int): AngleReadout? {
        if (slot !in 0 until size) return null
        if (form.hold.isNotEmpty()) return holdReports[slot]?.let { r -> AngleReadout(r, emptySet(), r.results.filterNot { it.ok }) }
        if (form.reps.isEmpty()) return null
        // Mid-rep values of a peak check are not yet a verdict (a standing knee is not a shallow squat).
        val neutral = form.reps.filter { it.moment == RepMoment.PEAK }.mapTo(HashSet()) { it.target }
        // A rep that was wrong stays marked on the body until the next one is judged.
        val wrong = trackers[slot].wrongNow.results + lastRep[slot]?.results.orEmpty().filter { !it.ok && it.target in neutral }
        return AngleReadout(trackers[slot].live, neutral, wrong)
    }

    private fun record(slot: Int, report: FormReport, complete: Boolean = true) {
        if (!report.measured && complete) return
        judgedReps[slot]++
        stepJudgedReps[slot]++
        if (report.allOk && complete) {
            goodReps[slot]++
            stepGoodReps[slot]++
        }
        lastRep[slot] = report
    }

    private companion object {
        /** How long a counted rep keeps collecting, as a share of the exercise's tempo, so it can reach its peak. */
        const val SETTLE_SHARE_OF_TEMPO = 0.6f

        /** With this many of the five body parts in place, someone is in the pose, if not well. */
        const val NEARLY_LIMBS = 3
    }
}
