package com.activetrainer.pose

import kotlin.math.hypot

/** A hand point in metres around the hand's own centre, as MediaPipe's hand model estimates it (x right, y down, z toward the camera). */
data class HandPoint3(val x: Float, val y: Float, val z: Float)

/**
 * One hand found in a crop around a body's wrist. [points] are the 21 hand landmarks in normalized upright image
 * coordinates, like body landmarks; [world] are the same 21 points in metres, which keep true finger angles however
 * the hand faces the camera.
 */
class HandObservation(
    val points: List<Landmark>,
    val world: List<HandPoint3>,
    val score: Float,
)

/** The hands found for one camera frame, stamped with that frame's [timestampMs]. */
class HandFrame(val timestampMs: Long, val hands: List<HandObservation>)

/** MediaPipe hand landmark indices (21-point topology). */
object HandLandmarks {
    const val COUNT = 21
    const val WRIST = 0
    const val THUMB_CMC = 1
    const val THUMB_TIP = 4
    const val INDEX_MCP = 5
    const val INDEX_TIP = 8
    const val MIDDLE_MCP = 9
    const val RING_MCP = 13
    const val PINKY_MCP = 17
    const val PINKY_TIP = 20

    /** Wrist, then base to tip, for the index, middle, ring and little fingers. */
    val FINGERS = listOf(
        intArrayOf(WRIST, 5, 6, 7, 8),
        intArrayOf(WRIST, 9, 10, 11, 12),
        intArrayOf(WRIST, 13, 14, 15, 16),
        intArrayOf(WRIST, 17, 18, 19, 20),
    )

    val CONNECTIONS = listOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 4,
        0 to 5, 5 to 6, 6 to 7, 7 to 8,
        5 to 9, 9 to 10, 10 to 11, 11 to 12,
        9 to 13, 13 to 14, 14 to 15, 15 to 16,
        13 to 17, 0 to 17, 17 to 18, 18 to 19, 19 to 20,
    )
}

/**
 * The square of the camera picture searched for one hand, in upright pixels. Placed past the wrist along the
 * forearm, where the hand is, and sized from the forearm so it works at any distance from the camera.
 */
data class HandCrop(val left: Float, val top: Float, val side: Float) {
    /** A point given as a share of the crop (0..1) to normalized upright image coordinates. */
    fun toFrame(u: Float, v: Float, frameWidth: Int, frameHeight: Int): Pair<Float, Float> =
        (left + u * side) / frameWidth to (top + v * side) / frameHeight

    companion object {
        /** Share of the forearm length from the wrist to the middle of the hand. */
        const val HAND_CENTRE_PAST_WRIST = 0.35f

        /** A forearm is about this share of the shoulder width, for when the elbow is hidden. */
        const val FOREARM_PER_SHOULDER_WIDTH = 0.8f

        /** Below this many pixels there is too little hand to read the fingers. */
        const val MIN_SIDE_PX = 24f

        /**
         * The crop around [pose]'s wrist at [wristIndex], whose elbow is [elbowIndex], in a frame of
         * [frameWidth]×[frameHeight]. [scale] is the crop side in forearm lengths. Null when the wrist is not seen.
         */
        fun around(
            pose: List<Landmark>,
            wristIndex: Int,
            elbowIndex: Int,
            frameWidth: Int,
            frameHeight: Int,
            scale: Float,
            minVisibility: Float,
        ): HandCrop? {
            fun px(index: Int): Pair<Float, Float>? = pose.getOrNull(index)
                ?.takeIf { it.visibility >= minVisibility && it.x.isFinite() && it.y.isFinite() }
                ?.let { it.x * frameWidth to it.y * frameHeight }

            val (wx, wy) = px(wristIndex) ?: return null
            val elbow = px(elbowIndex)
            var cx = wx
            var cy = wy
            val forearm = if (elbow != null) {
                val dx = wx - elbow.first
                val dy = wy - elbow.second
                val length = hypot(dx, dy)
                cx += dx * HAND_CENTRE_PAST_WRIST
                cy += dy * HAND_CENTRE_PAST_WRIST
                length
            } else {
                val ls = px(PoseLandmarks.LEFT_SHOULDER) ?: return null
                val rs = px(PoseLandmarks.RIGHT_SHOULDER) ?: return null
                hypot(ls.first - rs.first, ls.second - rs.second) * FOREARM_PER_SHOULDER_WIDTH
            }
            val side = forearm * scale
            if (side < MIN_SIDE_PX) return null
            return HandCrop(cx - side / 2f, cy - side / 2f, side)
        }
    }
}

/**
 * Pairs the hands found in a frame with each person's wrists. A hand belongs to the wrist nearest its own wrist
 * point, within [reachForearms] forearm lengths; each hand goes to one wrist only.
 */
object HandMatcher {
    private val WRISTS = intArrayOf(PoseLandmarks.LEFT_WRIST, PoseLandmarks.RIGHT_WRIST)
    private val ELBOWS = intArrayOf(PoseLandmarks.LEFT_ELBOW, PoseLandmarks.RIGHT_ELBOW)

    /** Default reach: a hand's wrist must be within this many forearm lengths of the body's wrist. */
    const val DEFAULT_REACH_FOREARMS = 0.6f

    fun attach(
        players: List<TrackedPlayer>,
        hands: List<HandObservation>,
        aspectRatio: Float,
        reachForearms: Float = DEFAULT_REACH_FOREARMS,
    ): List<TrackedPlayer> {
        if (hands.isEmpty()) return players.map { if (it.hands.isEmpty()) it else it.copy(hands = emptyMap()) }
        data class Candidate(val player: Int, val wrist: Int, val hand: Int, val distance: Float)

        val candidates = ArrayList<Candidate>()
        players.forEachIndexed { pi, player ->
            for (side in WRISTS.indices) {
                val wrist = player.landmarks.getOrNull(WRISTS[side]) ?: continue
                val elbow = player.landmarks.getOrNull(ELBOWS[side])
                val forearm = elbow?.let { hypot((wrist.x - it.x) * aspectRatio, wrist.y - it.y) }
                    ?.takeIf { it > 1e-3f } ?: continue
                hands.forEachIndexed { hi, hand ->
                    val hw = hand.points.getOrNull(HandLandmarks.WRIST) ?: return@forEachIndexed
                    val d = hypot((hw.x - wrist.x) * aspectRatio, hw.y - wrist.y)
                    if (d <= forearm * reachForearms) candidates += Candidate(pi, WRISTS[side], hi, d)
                }
            }
        }
        val usedHands = HashSet<Int>()
        val usedWrists = HashSet<Pair<Int, Int>>()
        val assigned = Array(players.size) { HashMap<Int, HandObservation>() }
        for (c in candidates.sortedBy { it.distance }) {
            if (c.hand in usedHands || (c.player to c.wrist) in usedWrists) continue
            usedHands += c.hand
            usedWrists += c.player to c.wrist
            assigned[c.player][c.wrist] = hands[c.hand]
        }
        return players.mapIndexed { i, p -> if (assigned[i].isEmpty() && p.hands.isEmpty()) p else p.copy(hands = assigned[i]) }
    }
}
