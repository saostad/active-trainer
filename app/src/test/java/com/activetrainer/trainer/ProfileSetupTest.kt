package com.activetrainer.trainer

import com.activetrainer.trainer.SetupStep.AGE
import com.activetrainer.trainer.SetupStep.GOAL
import com.activetrainer.trainer.SetupStep.HEART
import com.activetrainer.trainer.SetupStep.LEVEL
import com.activetrainer.trainer.SetupStep.LIMITS
import com.activetrainer.trainer.SetupStep.NAME
import com.activetrainer.trainer.SetupStep.PHOTO
import com.activetrainer.trainer.SetupStep.SEX
import com.activetrainer.trainer.SetupStep.TIME
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The pages of a new profile ask what the programme needs, and nothing more. */
class ProfileSetupTest {
    private val now = YearMonth.of(2026, 12)
    private val answers = ProfileSetup(
        name = " Test ", age = "34", sex = BiologicalSex.FEMALE, limitations = setOf(PhysicalLimitation.KNEE_PAIN),
        goal = GoalTrack.SQUATS, level = FitnessLevel.ADVANCED, minutes = 30, daysPerWeek = 4,
    )
    private val heart = answers.copy(limitations = setOf(PhysicalLimitation.HEART), surgeryMonths = "6", doctorApproved = true, emergencyPhone = "115")

    private fun walk(setup: ProfileSetup) = generateSequence(NAME) { setup.after(it) }.toList()

    @Test
    fun `heart patients are asked about their heart instead of a goal, a level and a time`() {
        assertEquals(listOf(NAME, AGE, SEX, PHOTO, LIMITS, GOAL, LEVEL, TIME), walk(answers))
        assertEquals(listOf(NAME, AGE, SEX, PHOTO, LIMITS, HEART), walk(heart))
        assertEquals(LIMITS to LIMITS, answers.before(GOAL) to heart.before(HEART))
        assertNull(answers.before(NAME))
    }

    @Test
    fun `the answers become the profile`() {
        val made = answers.profile(2026, now)
        assertNull(ProfileValidator.validate(made, 2026, now))
        assertEquals("Test" to 1992, made.name to made.birthYear)
        assertEquals(BiologicalSex.FEMALE to FitnessLevel.ADVANCED, made.sex to made.fitnessLevel)
        assertEquals(listOf(GoalTrack.SQUATS), made.goals.map { it.track })
        assertEquals(30 to 4, made.preferredMinutes to made.daysPerWeek)
    }

    @Test
    fun `a heart patient starts gently whatever was answered before`() {
        val made = heart.profile(2026, now)
        assertNull(ProfileValidator.validate(made, 2026, now))
        assertEquals(listOf(GoalTrack.GENERAL_FITNESS) to FitnessLevel.BEGINNER, made.goals.map { it.track } to made.fitnessLevel)
        assertEquals(HeartPlan.USUAL_MINUTES to HeartPlan.USUAL_DAYS, made.preferredMinutes to made.daysPerWeek)
        assertEquals(Triple(YearMonth.of(2026, 6), true, "115"), Triple(made.heartSurgery, made.doctorApproved, made.emergencyPhone))
    }

    @Test
    fun `what was said about the heart is dropped when it turns out not to matter`() {
        val made = heart.copy(limitations = emptySet()).profile(2026, now)
        assertEquals(Triple(null, false, null), Triple(made.heartSurgery, made.doctorApproved, made.emergencyPhone))
    }

    @Test
    fun `a page is not left with an answer that cannot be used`() {
        assertNotNull(ProfileSetup(name = "  ").problem(NAME, 2026))
        assertNull(answers.problem(NAME, 2026))
        for (age in listOf("", "4", "106")) assertNotNull(age, answers.copy(age = age).problem(AGE, 2026))
        assertNull("Persian digits", answers.copy(age = "۶۸").problem(AGE, 2026))
        assertEquals(1958, answers.copy(age = "۶۸").profile(2026, now).birthYear)
        assertNotNull(heart.copy(emergencyPhone = "1").problem(HEART, 2026))
        assertNull(heart.copy(emergencyPhone = "", surgeryMonths = "").problem(HEART, 2026))
    }

    @Test
    fun `a phone number keeps only what can be dialled`() {
        assertEquals("+98912", ProfileSetup.dialled("+۹۸ (912)"))
    }
}
