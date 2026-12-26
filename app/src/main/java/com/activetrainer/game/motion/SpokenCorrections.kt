package com.activetrainer.game.motion

import com.activetrainer.audio.CoachLines
import com.activetrainer.audio.MoveLine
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
    target.say?.let { return SpokenFault(it) }
    fun side(kind: String) = if (target.eitherSide) SpokenFault(kind, FaultSide.BOTH) else SpokenFault(kind, if (target.angle.screenLeft == mirrored) FaultSide.LEFT else FaultSide.RIGHT)
    return when (target.angle) {
        BodyAngle.LEFT_KNEE, BodyAngle.RIGHT_KNEE, BodyAngle.LEFT_KNEE_BEND, BodyAngle.RIGHT_KNEE_BEND ->
            side(if (tooLarge) "knee_bend" else "knee_straighten")
        BodyAngle.LEFT_ELBOW, BodyAngle.RIGHT_ELBOW -> side(if (tooLarge) "elbow_bend" else "elbow_straighten")
        BodyAngle.LEFT_SHOULDER, BodyAngle.RIGHT_SHOULDER -> side(if (tooLarge) "arm_lower" else "arm_raise")
        BodyAngle.LEFT_THIGH_RAISE, BodyAngle.RIGHT_THIGH_RAISE -> side(if (tooLarge) "thigh_lower" else "thigh_raise")
        BodyAngle.LEFT_FINGERS, BodyAngle.RIGHT_FINGERS -> side(if (tooLarge) "fingers_straighten" else "fingers_fist")
        BodyAngle.LEFT_FINGER_SPREAD, BodyAngle.RIGHT_FINGER_SPREAD -> side(if (tooLarge) "spread_close" else "spread_open")
        BodyAngle.LEFT_WRIST, BodyAngle.RIGHT_WRIST -> side(if (tooLarge) "wrist_ease" else "wrist_bend")
        BodyAngle.LEFT_HIP, BodyAngle.RIGHT_HIP, BodyAngle.SAG -> SpokenFault(FormFault.BODY_LINE)
        BodyAngle.LEFT_KNEE_IN, BodyAngle.RIGHT_KNEE_IN -> SpokenFault(FormFault.KNEES_OUT)
        BodyAngle.TRUNK_FOLD -> SpokenFault(FormFault.TRUNK_FOLD)
        BodyAngle.NECK -> SpokenFault(FormFault.NECK)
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
    /** What should hold all through a rep and is wrong at this moment. */
    val now: FormReport? = null,
    /** Where across the picture they stand, to tell several people apart. */
    val x: Float? = null,
)

/**
 * A sentence about the mistake [kind], or, with no kind, praise for having put one right. [who] is said first when only
 * one of several people makes it. [brief] stands in for a longer [clip] that no longer fits.
 */
internal class Correction(val kind: String?, val clip: VoiceClip, val who: VoiceClip? = null, val brief: VoiceClip = clip, val about: MoveLine? = null)

/**
 * Picks the one mistake worth saying aloud: the most important that lasted, one that everyone in view shares before
 * one person's own, never two in quick succession. One that keeps coming back is met by explaining the move again.
 * Says so when it is put right.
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

    /** The last mistake mentioned has not been put right yet. */
    val waiting: Boolean get() = correcting != null && !putRight
    private val putRight: Boolean get() = correctedMs >= FIXED_MS || correctedRep
    private val places = HashMap<Int, Float>()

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
        places.keys.retainAll(seen)
        for (person in people) person.x?.let { places[person.slot] = it }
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
        if (extra != null) mine.getOrPut(extra.kind) { Track() }.let {
            it.own = true
            if (extraNow[person.slot]?.kind == extra.kind) it.ms += dtMs else it.reps++
            see(it, extra.kind, now, weights)
        }
        extraNow[person.slot] = extra
        // What is wrong all through a rep need not wait for the rep to end.
        val lasting = person.now?.results.orEmpty().map { it.spokenFault(config.mirrored, seated) }
        for (fault in lasting.distinctBy { it.kind }) mine.getOrPut(fault.kind) { Track() }.let {
            it.ms += dtMs
            it.missingMs = 0L
            see(it, fault.kind, lasting, weights(person.now))
        }
        for ((kind, track) in mine) if (kind != extra?.kind && lasting.none { it.kind == kind }) {
            track.missingMs += dtMs
            if (track.missingMs >= FLICKER_MS) track.ms = 0L
        }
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
        track.ms = 0L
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
        val out = weights(person.report)
        person.extra?.let { out[it.kind] = EXTRA_WEIGHT }
        return out
    }

    private fun weights(report: FormReport?): HashMap<String, Float> {
        val out = HashMap<String, Float>()
        for (r in report?.results.orEmpty()) if (!r.ok) {
            val kind = r.spokenFault(config.mirrored, seated).kind
            out[kind] = maxOf(out[kind] ?: 0f, r.excess * importance(r.target.angle))
        }
        return out
    }

    /**
     * What to say now, or null. [moveMistake] is the sentence about the move's own common mistake, [how] the one that
     * explains how to do it.
     */
    fun next(moveMistake: VoiceClip?, how: VoiceClip? = null): Correction? {
        if (!config.corrections) return null
        if (correcting != null && putRight) return Correction(null, VoiceCue.FIXED)
        if (sinceLastMs < config.correctionGapMs || tracks.isEmpty()) return null
        val lasting = tracks.mapValues { (_, mine) -> mine.filter { (kind, track) -> lasting(track) && maySay(kind) } }
        val shared = lasting.values.map { it.keys }.reduce { a, b -> a intersect b }
        val own = shared.maxByOrNull { k -> lasting.values.sumOf { it.getValue(k).weight.toDouble() } }
        if (own != null) return about(own, lasting.values.map { it.getValue(own) }, null, moveMistake, how)
        val (slot, kind) = lasting.flatMap { (slot, mine) -> mine.map { (kind, track) -> Triple(slot, kind, track.weight) } }
            .maxByOrNull { it.third }?.let { it.first to it.second } ?: return null
        return about(kind, listOf(lasting.getValue(slot).getValue(kind)), placeOf(slot), moveMistake, how)
    }

    private fun maySay(kind: String) = config.correctionRepeats == 0 || (said[kind] ?: 0) < config.correctionRepeats

    private fun about(kind: String, tracks: List<Track>, who: VoiceClip?, moveMistake: VoiceClip?, how: VoiceClip?): Correction? {
        if (kind == MOVE_MISTAKE) return moveMistake?.let { Correction(kind, it, who, about = MoveLine.WRONG) }
        val sides = tracks.flatMap { it.sides }.toSet()
        val fault = SpokenFault(kind, if (sides.size > 1) FaultSide.BOTH else sides.firstOrNull())
        val clip = CoachLines.find(fault.clipId) ?: return null
        // Said twice and still wrong: naming the joint does not help, showing the move again may.
        val again = how != null && (said[kind] ?: 0) % EXPLAIN_EVERY == EXPLAIN_EVERY - 1
        return if (again) Correction(kind, how, who, clip, MoveLine.DO) else Correction(kind, clip, who)
    }

    /** Names one of several people by where they stand in the picture. */
    private fun placeOf(slot: Int): VoiceClip? {
        if (places.size < 2 || slot !in places) return null
        val row = places.entries.sortedBy { it.value }.map { it.key }
        return CoachLines.find(if (row.first() == slot) "who_left" else if (row.last() == slot) "who_right" else "who_middle")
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

        /** Every so many times the same mistake is mentioned, the move is explained again instead. */
        private const val EXPLAIN_EVERY = 3
        private const val EXTRA_WEIGHT = 40f

        /** The back comes first, then the knees; the hands last. */
        private fun importance(angle: BodyAngle): Float = when (angle) {
            BodyAngle.TRUNK, BodyAngle.TRUNK_FOLD, BodyAngle.SAG, BodyAngle.LEFT_HIP, BodyAngle.RIGHT_HIP -> 1.5f
            BodyAngle.LEFT_KNEE_IN, BodyAngle.RIGHT_KNEE_IN -> 2f
            BodyAngle.LEFT_KNEE, BodyAngle.RIGHT_KNEE, BodyAngle.LEFT_KNEE_BEND, BodyAngle.RIGHT_KNEE_BEND -> 1.3f
            else -> if (angle.handAngle) 0.7f else 1f
        }
    }
}
