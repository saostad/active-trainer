package com.activetrainer.game.motion

import com.activetrainer.audio.CoachLines
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue

internal enum class FaultSide { LEFT, RIGHT, BOTH }

/** A mistake the coach has a sentence for: `fix_<kind>`, with the person's own side where that matters. */
internal data class SpokenFault(val kind: String, val side: FaultSide? = null) {
    val clipId: String get() = listOfNotNull("fix", kind, side?.name?.lowercase()).joinToString("_")
}

/** The mistake behind a failed check, on the person's own side. */
internal fun FormCheckResult.spokenFault(mirrored: Boolean, seated: Boolean): SpokenFault {
    val tooLarge = verdict == AngleVerdict.TOO_LARGE
    fun side(kind: String) = SpokenFault(kind, if (target.angle.screenLeft == mirrored) FaultSide.LEFT else FaultSide.RIGHT)
    return when (target.angle) {
        BodyAngle.LEFT_KNEE, BodyAngle.RIGHT_KNEE, BodyAngle.LEFT_KNEE_BEND, BodyAngle.RIGHT_KNEE_BEND ->
            side(if (tooLarge) "knee_bend" else "knee_straighten")
        BodyAngle.LEFT_ELBOW, BodyAngle.RIGHT_ELBOW -> side(if (tooLarge) "elbow_bend" else "elbow_straighten")
        BodyAngle.LEFT_SHOULDER, BodyAngle.RIGHT_SHOULDER -> side(if (tooLarge) "arm_lower" else "arm_raise")
        BodyAngle.LEFT_THIGH_RAISE, BodyAngle.RIGHT_THIGH_RAISE -> side(if (tooLarge) "thigh_lower" else "thigh_raise")
        BodyAngle.LEFT_FINGERS, BodyAngle.RIGHT_FINGERS -> side(if (tooLarge) "fingers_straighten" else "fingers_fist")
        BodyAngle.LEFT_FINGER_SPREAD, BodyAngle.RIGHT_FINGER_SPREAD -> side(if (tooLarge) "spread_close" else "spread_open")
        BodyAngle.LEFT_WRIST, BodyAngle.RIGHT_WRIST -> side(if (tooLarge) "wrist_ease" else "wrist_bend")
        BodyAngle.SHOULDER_LINE -> SpokenFault("shoulders_level")
        BodyAngle.TRUNK -> when {
            target.target == 0f -> SpokenFault(if (seated) "trunk_sit_tall" else "trunk_upright")
            tooLarge -> SpokenFault("trunk_ease")
            // The picture's left is the person's left only when it is mirrored.
            (target.target < 0f) == mirrored -> SpokenFault("trunk_lean_left")
            else -> SpokenFault("trunk_lean_right")
        }
    }
}

/** What the camera makes of one person right now, as far as the coach would mention it. */
internal class PersonForm(
    val slot: Int,
    /** The checked angles of a held pose now, or of the last finished rep. */
    val report: FormReport?,
    /** Reps judged and good so far in this move; both stay 0 in a held pose. */
    val judgedReps: Int = 0,
    val goodReps: Int = 0,
    /** Reps counted so far in this move. */
    val countedReps: Int = 0,
    val held: Boolean = false,
    /** The pose, or the move's shape, is right at this moment. */
    val good: Boolean = false,
    /** A mistake the move itself watches for, beyond its angles. */
    val extra: SpokenFault? = null,
)

/** A sentence about the mistake [kind], or, with no kind, praise for having put one right. */
internal class Correction(val kind: String?, val clip: VoiceClip)

/**
 * Picks the one mistake worth saying aloud: the most important that everyone in view shares and that lasted, never
 * the same one too often, and never two in quick succession. Says so when it is put right.
 */
internal class SpokenCorrections(private var config: SpokenCoachConfig) {
    /** How long, or for how many reps in a row, one person has made one mistake. */
    private class Track {
        var ms = 0L
        var missingMs = 0L
        var reps = 0
        var weight = 0f
        val sides = mutableSetOf<FaultSide>()

        /** The move itself watches for this one, rather than an angle check. */
        var own = false
    }

    private val tracks = HashMap<Int, HashMap<String, Track>>()
    private val judged = HashMap<Int, Int>()
    private val counted = HashMap<Int, Int>()
    private val extraNow = HashMap<Int, SpokenFault?>()
    private val said = HashMap<String, Int>()
    private var sinceLastMs = Long.MAX_VALUE / 2
    private var seated = false
    private var correcting: String? = null
    private var correctedMs = 0L

    /** Someone finished a rep without the mistake last mentioned. */
    private var correctedRep = false
    var spokeInStep = false
        private set

    fun configure(config: SpokenCoachConfig) {
        this.config = config
    }

    fun startStep(seated: Boolean) {
        this.seated = seated
        tracks.clear()
        judged.clear()
        counted.clear()
        extraNow.clear()
        said.clear()
        correcting = null
        correctedMs = 0L
        correctedRep = false
        spokeInStep = false
    }

    fun observe(dtMs: Long, people: List<PersonForm>) {
        sinceLastMs += dtMs
        val seen = people.map { it.slot }.toSet()
        tracks.keys.retainAll(seen)
        for (person in people) observe(dtMs, person)
        correcting?.let { kind ->
            val clear = people.isNotEmpty() && people.all { p -> faults(p).none { it.kind == kind } }
            correctedMs = if (clear && people.any { it.held && (it.good || it.report?.measured == true) }) correctedMs + dtMs else 0L
        }
    }

    private fun observe(dtMs: Long, person: PersonForm) {
        val mine = tracks.getOrPut(person.slot) { HashMap() }
        val now = faults(person)
        val weights = weights(person)
        if (person.held) {
            for (fault in now.distinctBy { it.kind }) {
                mine.getOrPut(fault.kind) { Track() }.let {
                    it.ms += dtMs
                    it.missingMs = 0L
                    see(it, fault.kind, now, weights)
                }
            }
            for ((kind, track) in mine) if (now.none { it.kind == kind }) {
                track.missingMs += dtMs
                if (track.missingMs >= FLICKER_MS) track.ms = 0L
            }
            return
        }
        // A move's own mistake shows at one moment of a rep; the checked angles are judged when the rep is over.
        val extra = person.extra
        if (extra != null && extraNow[person.slot] == null) mine.getOrPut(extra.kind) { Track() }.let {
            it.own = true
            it.reps++
            see(it, extra.kind, now, weights)
        }
        extraNow[person.slot] = extra
        if (person.countedReps > (counted[person.slot] ?: 0)) mine.forEach { (kind, track) -> if (track.own) putRight(kind, track) }
        counted[person.slot] = person.countedReps

        if (person.judgedReps == (judged[person.slot] ?: 0)) return
        judged[person.slot] = person.judgedReps
        val inReport = now.filterNot { it == extra }
        for (fault in inReport.distinctBy { it.kind }) mine.getOrPut(fault.kind) { Track() }.let {
            it.reps++
            see(it, fault.kind, inReport, weights)
        }
        for ((kind, track) in mine) if (!track.own && inReport.none { it.kind == kind }) putRight(kind, track)
    }

    /** Someone finished a rep without this mistake. */
    private fun putRight(kind: String, track: Track) {
        track.reps = 0
        if (kind == correcting) correctedRep = true
    }

    private fun see(track: Track, kind: String, now: List<SpokenFault>, weights: Map<String, Float>) {
        track.sides.clear()
        now.filter { it.kind == kind }.mapNotNullTo(track.sides) { it.side }
        track.weight = weights[kind] ?: 0f
    }

    private fun faults(person: PersonForm): List<SpokenFault> =
        listOfNotNull(person.extra) + person.report?.results.orEmpty().filterNot { it.ok }.map { it.spokenFault(config.mirrored, seated) }

    private fun weights(person: PersonForm): Map<String, Float> {
        val out = HashMap<String, Float>()
        person.extra?.let { out[it.kind] = EXTRA_WEIGHT }
        for (r in person.report?.results.orEmpty()) if (!r.ok) {
            val kind = r.spokenFault(config.mirrored, seated).kind
            out[kind] = maxOf(out[kind] ?: 0f, r.excess * importance(r.target.angle))
        }
        return out
    }

    /** What to say now, or null. [moveMistake] is the sentence about the move's own common mistake. */
    fun next(moveMistake: VoiceClip?): Correction? {
        if (!config.corrections) return null
        if (correcting != null && (correctedMs >= FIXED_MS || correctedRep)) return Correction(null, VoiceCue.FIXED)
        if (sinceLastMs < config.correctionGapMs || tracks.isEmpty()) return null
        val shared = tracks.values.map { mine -> mine.filterValues { lasting(it) } }
        val kinds = shared.map { it.keys }.reduce { a, b -> a intersect b }
        val kind = kinds.filter { (said[it] ?: 0) < config.correctionRepeats }.maxByOrNull { k -> shared.sumOf { it.getValue(k).weight.toDouble() } } ?: return null
        if (kind == MOVE_MISTAKE) return moveMistake?.let { Correction(kind, it) }
        val sides = shared.flatMap { it.getValue(kind).sides }.toSet()
        val fault = SpokenFault(kind, if (sides.size > 1) FaultSide.BOTH else sides.firstOrNull())
        return CoachLines.find(fault.clipId)?.let { Correction(kind, it) }
    }

    private fun lasting(track: Track) = track.ms >= config.correctionHoldMs || track.reps >= config.correctionReps

    /** Call when the sentence from [next] is really said. */
    fun spoken(correction: Correction) {
        spokeInStep = true
        correcting = correction.kind
        correctedMs = 0L
        correctedRep = false
        val kind = correction.kind ?: return
        said[kind] = (said[kind] ?: 0) + 1
        sinceLastMs = 0L
        // It takes another run of the mistake before it is mentioned again.
        tracks.values.forEach { it[kind]?.apply { ms = 0L; reps = 0 } }
    }

    internal companion object {
        /** The move's own common mistake, for moves whose shape is judged as a whole. */
        const val MOVE_MISTAKE = "move_mistake"

        /** The camera losing a joint for this long does not end a mistake. */
        private const val FLICKER_MS = 500L
        private const val FIXED_MS = 1_000L
        private const val EXTRA_WEIGHT = 40f

        /** The back comes first, then the knees; the hands last. */
        private fun importance(angle: BodyAngle): Float = when (angle) {
            BodyAngle.TRUNK -> 1.5f
            BodyAngle.LEFT_KNEE, BodyAngle.RIGHT_KNEE, BodyAngle.LEFT_KNEE_BEND, BodyAngle.RIGHT_KNEE_BEND -> 1.3f
            else -> if (angle.handAngle) 0.7f else 1f
        }
    }
}
