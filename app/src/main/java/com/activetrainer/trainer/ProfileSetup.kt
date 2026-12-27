package com.activetrainer.trainer

import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import java.time.Year
import java.time.YearMonth

/** The pages on which a new profile is made, one question to each. */
enum class SetupStep { NAME, AGE, SEX, PHOTO, LIMITS, HEART, GOAL, LEVEL, TIME }

/** The answers for a new profile so far. The rest can be changed later in the profile itself. */
data class ProfileSetup(
    val name: String = "",
    val age: String = "",
    val sex: BiologicalSex? = null,
    val limitations: Set<PhysicalLimitation> = emptySet(),
    val surgeryMonths: String = "",
    val doctorApproved: Boolean = false,
    val emergencyPhone: String = "",
    val goal: GoalTrack? = null,
    val level: FitnessLevel? = null,
    val minutes: Int = UserProfile(name = "").preferredMinutes,
    val daysPerWeek: Int = UserProfile(name = "").daysPerWeek,
) {
    val heart: Boolean get() = PhysicalLimitation.HEART in limitations

    /** The heart programme sets its own goal, level and time, so its patients are asked about their heart instead. */
    val steps: List<SetupStep>
        get() = SetupStep.entries - if (heart) setOf(SetupStep.GOAL, SetupStep.LEVEL, SetupStep.TIME) else setOf(SetupStep.HEART)

    fun after(step: SetupStep): SetupStep? = steps.getOrNull(steps.indexOf(step) + 1)
    fun before(step: SetupStep): SetupStep? = steps.getOrNull(steps.indexOf(step) - 1)

    /** What has to be put right on this page before the next one, or null. */
    fun problem(step: SetupStep, currentYear: Int = Year.now().value): String? = when (step) {
        SetupStep.NAME -> ProfileValidator.validate(UserProfile(name = name), currentYear)
        SetupStep.AGE -> tr("Enter an age between $MIN_AGE and $MAX_AGE.", "سنی بین ${AppLocale.num(MIN_AGE)} تا ${AppLocale.num(MAX_AGE)} وارد کن.").takeIf { age.toIntOrNull() !in MIN_AGE..MAX_AGE }
        SetupStep.HEART -> ProfileValidator.validate(profile(currentYear), currentYear)
        SetupStep.SEX, SetupStep.PHOTO, SetupStep.LIMITS, SetupStep.GOAL, SetupStep.LEVEL, SetupStep.TIME -> null
    }

    fun profile(currentYear: Int = Year.now().value, currentMonth: YearMonth = YearMonth.now()): UserProfile = UserProfile(
        name = name.trim(),
        birthYear = age.toIntOrNull()?.let { currentYear - it },
        sex = sex ?: BiologicalSex.UNSPECIFIED,
        limitations = limitations,
        fitnessLevel = level?.takeUnless { heart } ?: FitnessLevel.BEGINNER,
        goals = listOf(PersonalGoal(track = goal?.takeUnless { heart } ?: GoalTrack.GENERAL_FITNESS)),
        preferredMinutes = if (heart) HeartPlan.USUAL_MINUTES else minutes,
        daysPerWeek = if (heart) HeartPlan.USUAL_DAYS else daysPerWeek,
        heartSurgery = surgeryMonths.toLongOrNull()?.takeIf { heart }?.let(currentMonth::minusMonths),
        doctorApproved = heart && doctorApproved,
        emergencyPhone = emergencyPhone.takeIf { heart && it.isNotEmpty() },
    )

    companion object {
        const val MIN_AGE = 5
        const val MAX_AGE = 105

        /** What can be dialled of [typed], with Persian digits as plain ones. */
        fun dialled(typed: String): String =
            typed.mapNotNull { c -> if (c.isDigit()) c.digitToInt().digitToChar() else c.takeIf { it in "+*#" } }.joinToString("").take(20)
    }
}
