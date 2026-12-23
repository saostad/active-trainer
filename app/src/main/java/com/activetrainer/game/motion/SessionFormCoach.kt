package com.activetrainer.game.motion

import com.activetrainer.i18n.tr

/** What to draw on one person's body: the checked angles, and which of them are shown without a verdict. */
internal data class AngleReadout(val report: FormReport, val neutral: Set<AngleTarget>)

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
    }

    /**
     * Coaches one frame for [slot]. Returns [update] with its cue naming the joint furthest off, and a held
     * stretch only counted as aligned when its angles are right too.
     */
    fun coach(slot: Int, pose: MotionPose?, update: TrackUpdate, dtMs: Long, working: Boolean): TrackUpdate {
        if (slot !in 0 until size) return update
        if (pose != null) legs[slot].observe(pose, dtMs)
        if (!working) return update

        if (form.hold.isNotEmpty()) {
            val report = FormChecker.evaluate(form.hold, pose, config.angleToleranceDegrees, legs[slot])
            holdReports[slot] = report
            val worst = report.worst ?: return update
            val shapeClose = update.stretchAligned || (update.stretchStatus?.matchedCount ?: 0) >= 3
            return update.copy(stretchAligned = false, cue = if (shapeClose) worst.cue(config.mirrored) else update.cue)
        }

        if (form.reps.isNotEmpty()) {
            trackers[slot].observe(form.reps, pose, config.angleToleranceDegrees, legs[slot], dtMs)?.let { record(slot, it) }
            if (update.repAdded) trackers[slot].repCounted(update.repSide, settleMs)?.let { record(slot, it) }
            val fault = lastRep[slot]?.worst
            if (fault != null && pose != null) {
                return update.copy(cue = tr("Last rep · ", "تکرار قبلی · ") + fault.cue(config.mirrored))
            }
        }
        return update
    }

    /**
     * What the spoken coach may mention about [slot]. [ownMistake] is for a held shape judged as a whole: being nearly
     * in it but not quite is then the move's own common mistake.
     */
    fun personForm(slot: Int, update: TrackUpdate?, countedReps: Int, held: Boolean, ownMistake: Boolean = false): PersonForm {
        val nearly = held && ownMistake && update?.stretchStatus != null && !update.stretchAligned && update.stretchStatus.matchedCount >= NEARLY_LIMBS
        return PersonForm(
            slot = slot,
            report = if (form.hold.isNotEmpty()) holdReports[slot] else lastRep[slot],
            judgedReps = stepJudgedReps[slot],
            goodReps = stepGoodReps[slot],
            countedReps = countedReps,
            held = held,
            good = update?.stretchAligned == true,
            extra = update?.fault ?: if (nearly) SpokenFault(SpokenCorrections.MOVE_MISTAKE) else null,
        )
    }

    /** The angles to draw on [slot]'s body, or null when the exercise checks none. */
    fun readout(slot: Int): AngleReadout? {
        if (slot !in 0 until size) return null
        if (form.hold.isNotEmpty()) return holdReports[slot]?.let { AngleReadout(it, emptySet()) }
        if (form.reps.isEmpty()) return null
        // Mid-rep values of a peak check are not yet a verdict (a standing knee is not a shallow squat).
        val neutral = form.reps.filter { it.moment == RepMoment.PEAK }.mapTo(HashSet()) { it.target }
        return AngleReadout(trackers[slot].live, neutral)
    }

    private fun record(slot: Int, report: FormReport) {
        if (!report.measured) return
        judgedReps[slot]++
        stepJudgedReps[slot]++
        if (report.allOk) {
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
