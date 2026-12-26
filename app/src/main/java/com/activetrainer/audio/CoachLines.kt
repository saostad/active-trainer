package com.activetrainer.audio

import com.activetrainer.i18n.AppLanguage

/** One recorded sentence of the coach, with its words in each language and its length in each voice. */
class CoachLine(
    override val clipId: String,
    private val en: String,
    private val enMs: Long,
    private val enManMs: Long,
    private val fa: String,
    private val faMs: Long,
    private val faManMs: Long,
) : VoiceClip {
    override fun durationMs(language: AppLanguage): Long = 
        if (language == AppLanguage.PERSIAN) CoachVoice.lasting(faMs, faManMs) else CoachVoice.lasting(enMs, enManMs)

    override fun text(language: AppLanguage): String = if (language == AppLanguage.PERSIAN) fa else en
}

/** Which family of lines a move uses. [key] is its library and name, such as `desk:QUAD_SET`; [variant] is its side or kind. */
class MoveVoice(val key: String, val family: String, val variant: String?)

/** What a line about a move tells: see `tools/voice/coach_moves.txt`. */
enum class MoveLine { WHY, START, DO, WRONG, PAIN, BRIEF }

/** Everything the coach can say, apart from the hand routine's own [HandCoachLine]s. */
object CoachLines {
    private val byId: Map<String, CoachLine> by lazy { CoachLineData.lines().associateBy { it.clipId } }
    private val byMove: Map<String, MoveVoice> by lazy { CoachLineData.moves().associateBy { it.key } }

    val all: Collection<CoachLine> get() = byId.values
    val moves: Collection<MoveVoice> get() = byMove.values

    fun find(id: String): CoachLine? = byId[id]

    fun get(id: String): CoachLine = requireNotNull(byId[id]) { "No voice line $id" }

    fun voiceOf(moveKey: String): MoveVoice? = byMove[moveKey]

    /** [move]'s own wording of [line] if it has one, else the one its family shares, else null. */
    fun of(move: MoveVoice, line: MoveLine): CoachLine? {
        val shared = "${move.family}_${line.name.lowercase()}"
        return move.variant?.let { byId["${shared}_$it"] } ?: byId[shared]
    }
}
