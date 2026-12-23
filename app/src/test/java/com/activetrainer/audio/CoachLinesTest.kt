package com.activetrainer.audio

import com.activetrainer.game.motion.AngleRule
import com.activetrainer.game.motion.AngleTarget
import com.activetrainer.game.motion.AngleVerdict
import com.activetrainer.game.motion.BodyAngle
import com.activetrainer.game.motion.CircuitMove
import com.activetrainer.game.motion.CircuitPlanner
import com.activetrainer.game.motion.CircuitProgram
import com.activetrainer.game.motion.CoachDemos
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskReliefPlanner
import com.activetrainer.game.motion.FormCheckResult
import com.activetrainer.game.motion.MorningExercise
import com.activetrainer.game.motion.MoveKeys
import com.activetrainer.game.motion.YogaPose
import com.activetrainer.game.motion.moveKey
import com.activetrainer.game.motion.spokenFault
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.KneeCareDuration
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every move can be explained aloud, and every sentence is recorded. */
class CoachLinesTest {
    /** The finger moves have a coach of their own. */
    private val moves = DeskExercise.entries.filter { it !in DeskReliefPlanner.handSet + DeskReliefPlanner.barberSet }.map { it.moveKey } +
        CircuitMove.entries.map { it.moveKey } + MorningExercise.entries.map { it.moveKey } + YogaPose.entries.map { it.moveKey }

    @Test
    fun `every move has a name, a purpose, a way to do it, a common mistake and a short form`() {
        for (key in moves) {
            assertNotNull("$key has no name", MoveKeys.title(key))
            val voice = requireNotNull(CoachLines.voiceOf(key)) { "$key has no voice" }
            for (line in listOf(MoveLine.WHY, MoveLine.DO, MoveLine.WRONG, MoveLine.BRIEF)) {
                assertNotNull("$key has no $line", CoachLines.of(voice, line))
            }
        }
        assertEquals("Voices for moves that no longer exist", emptySet<String>(), CoachLines.moves.map { it.key }.toSet() - moves.toSet())
    }

    @Test
    fun `the knee and back moves also tell where to start and what to do about pain`() {
        val knee = DeskReliefPlanner.buildSchedule(KneeCareDuration.MIN_20, workSeconds = 40, restSeconds = 15).map { it.exercise.moveKey }
        val back = CircuitPlanner.build(CircuitProgram.BACK_CORE, AppSettings()).map { it.move.moveKey }
        assertTrue(knee.isNotEmpty() && back.isNotEmpty())
        for (key in (knee + back).toSet()) for (line in listOf(MoveLine.START, MoveLine.PAIN)) {
            assertNotNull("$key has no $line", CoachLines.of(requireNotNull(CoachLines.voiceOf(key)), line))
        }
    }

    @Test
    fun `every correction the camera can ask for has its own sentence`() {
        for (angle in BodyAngle.entries) for (verdict in listOf(AngleVerdict.TOO_LARGE, AngleVerdict.TOO_SMALL)) {
            for (mirrored in listOf(true, false)) for (seated in listOf(true, false)) for (target in listOf(-20f, 0f, 20f)) {
                val fault = FormCheckResult(AngleTarget(angle, target, AngleRule.NEAR), 0f, verdict, 0f, 10f).spokenFault(mirrored, seated)
                assertNotNull("No line ${fault.clipId}", CoachLines.find(fault.clipId))
            }
        }
    }

    @Test
    fun `every line is recorded in both languages, as long as the coach expects`() {
        for (line in CoachLines.all) for (language in AppLanguage.entries) {
            val file = File("src/main/assets/${line.assetPath(language)}")
            assertTrue("$file is missing", file.isFile)
            assertEquals("$file", oggMs(file).toDouble(), line.durationMs(language).toDouble(), 5.0)
        }
    }

    @Test
    fun `every general cue has its words`() {
        for (cue in VoiceCue.entries) for (language in AppLanguage.entries) assertTrue("$cue", cue.text(language).isNotBlank())
    }

    @Test
    fun `every move can show its mistake, and the mistake looks different`() {
        for (key in moves) {
            val demo = requireNotNull(CoachDemos.of(key)) { "$key has no demonstration" }
            val mistake = requireNotNull(demo.mistake) { "$key has no mistake to show" }
            assertNotEquals("$key shows the same pose twice", mistake.right, mistake.wrong)
        }
    }
}
