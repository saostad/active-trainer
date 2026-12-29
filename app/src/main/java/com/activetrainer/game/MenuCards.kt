package com.activetrainer.game

import com.activetrainer.audio.CoachLines
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.motion.CircuitPlanner
import com.activetrainer.game.motion.CircuitProgram
import com.activetrainer.game.motion.CoachMemory
import com.activetrainer.game.motion.DeskReliefPlanner
import com.activetrainer.game.motion.HandCareSession
import com.activetrainer.game.motion.HandRoutine
import com.activetrainer.game.motion.ReliefProgram
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.SessionRpe
import com.activetrainer.trainer.UserProfile
import java.util.Locale
import kotlin.math.abs

/** What a card stands for on the pages where a raised hand points at cards; [spoken] is said when the hand is on it. */
internal sealed interface MenuCard {
    val title: String
    val spoken: VoiceClip

    data object Explorer : MenuCard {
        override val title get() = tr("Muscle Explorer", "انتخاب عضله")
        override val spoken get() = VoiceCue.GUIDE_EXPLORER
    }

    data class Session(val kind: GameKind) : MenuCard {
        override val title get() = kind.title
        override val spoken get() = kind.spokenName
    }

    /** Names cannot be spoken: the lines are recordings. */
    data class Person(val profile: UserProfile) : MenuCard {
        override val title get() = profile.name
        override val spoken get() = VoiceCue.GUIDE_HOLD
    }

    data object Guest : MenuCard {
        override val title get() = tr("Free training", "تمرین آزاد")
        override val spoken get() = VoiceCue.GUIDE_GUEST
    }

    /** How hard the session was. A heart patient says with [SessionRpe.PAIN] that they felt unwell, too. */
    data class Effort(val rpe: SessionRpe, val heartCare: Boolean) : MenuCard {
        override val title get() = if (rpe == SessionRpe.PAIN && heartCare) tr("Pain, or felt unwell", "درد یا حال بد داشتم") else rpe.label
        override val spoken get() =
            if (rpe == SessionRpe.PAIN && heartCare) VoiceCue.EFFORT_UNWELL else CoachLines.get("effort_${rpe.id}")
    }

    /** Where it hurt. */
    data class Area(val area: PhysicalLimitation) : MenuCard {
        override val title get() =
            if (area == PhysicalLimitation.HEART) tr("Chest pain, racing heart, dizziness or breathlessness", "درد سینه، تپش قلب، سرگیجه یا تنگی نفس") else area.shortLabel
        override val spoken get() = CoachLines.get("area_${area.id}")
    }

    companion object {
        /** Everybody, and at the end the way in for a visitor. */
        fun people(profiles: List<UserProfile>): List<MenuCard> = profiles.map(::Person) + Guest

        fun efforts(heartCare: Boolean): List<MenuCard> = SessionRpe.entries.map { Effort(it, heartCare) }

        /** A heart patient's own signs come first. */
        fun areas(heartCare: Boolean): List<MenuCard> = (if (heartCare) listOf(Area(PhysicalLimitation.HEART)) else emptyList()) + listOf(
            PhysicalLimitation.KNEE_PAIN, PhysicalLimitation.LOWER_BACK_PAIN, PhysicalLimitation.SHOULDER_PAIN,
            PhysicalLimitation.NECK_PAIN, PhysicalLimitation.WRIST_PAIN,
        ).map(::Area)
    }
}

private val Enum<*>.id: String get() = name.lowercase(Locale.ROOT)

internal val GameKind.spokenName: VoiceClip get() = CoachLines.get("session_$id")

/** One sentence about what the session is for. */
internal val GameKind.spokenAbout: VoiceClip get() = CoachLines.get("about_$id")

/** How long the session takes, or null when that is up to the person. */
internal fun GameKind.minutes(s: AppSettings, memory: CoachMemory): Int? = when (this) {
    GameKind.YOGA_TRAINER -> null
    GameKind.YOGA_FLOW -> s.yogaSessionDuration.minutes
    GameKind.MORNING_WORKOUT -> s.workoutDuration.minutes
    GameKind.DESK_RELIEF -> s.deskReliefDuration.minutes
    GameKind.KNEE_CARE -> s.kneeCareDuration.minutes
    GameKind.HAND_CARE -> HandCareSession.minutes(HandRoutine.CARE, s, memory)
    GameKind.BARBER_HANDS -> HandCareSession.minutes(HandRoutine.BARBER, s, memory)
    GameKind.FULL_BODY_BURN -> CircuitPlanner.minutes(CircuitProgram.FULL_BODY_BURN, s)
    GameKind.LOW_IMPACT_CARDIO -> CircuitPlanner.minutes(CircuitProgram.LOW_IMPACT_CARDIO, s)
    GameKind.BACK_CORE -> CircuitPlanner.minutes(CircuitProgram.BACK_CORE, s)
    GameKind.HEART_HEALTH -> CircuitPlanner.minutes(CircuitProgram.HEART_HEALTH, s)
    GameKind.NECK_CARE -> DeskReliefPlanner.careMinutes(ReliefProgram.NECK, s)
    GameKind.DISC_CARE -> DeskReliefPlanner.careMinutes(ReliefProgram.DISC, s)
    GameKind.VEIN_CARE -> DeskReliefPlanner.careMinutes(ReliefProgram.VEINS, s)
    GameKind.BODY_STRETCH -> DeskReliefPlanner.careMinutes(ReliefProgram.STRETCH, s)
    GameKind.ADVANCED_YOGA -> DeskReliefPlanner.careMinutes(ReliefProgram.ADVANCED_YOGA, s)
}

private inline fun <reified E : Enum<E>> E.following(): E = enumValues<E>().let { it[(ordinal + 1) % it.size] }

/** [s] with this session's next length, back to the shortest after the longest; null when it has only one. */
internal fun GameKind.withNextLength(s: AppSettings): AppSettings? = when (this) {
    GameKind.YOGA_FLOW -> s.copy(yogaSessionDuration = s.yogaSessionDuration.following())
    GameKind.MORNING_WORKOUT -> s.copy(workoutDuration = s.workoutDuration.following())
    GameKind.DESK_RELIEF -> s.copy(deskReliefDuration = s.deskReliefDuration.following())
    GameKind.KNEE_CARE -> s.copy(kneeCareDuration = s.kneeCareDuration.following())
    else -> null
}

/** "It takes about … minutes", from the recorded numbers the nearest; null for longer than any of them. */
internal fun spokenMinutes(minutes: Int): VoiceClip? {
    if (minutes > SPOKEN_MINUTES.last() + 2) return null
    return CoachLines.get("minutes_${SPOKEN_MINUTES.minBy { abs(it - minutes) }}")
}

private val SPOKEN_MINUTES = (2..15) + (20..60 step 5)

/** On how many days of this week the person trained. */
internal fun spokenWeek(days: Int): VoiceClip = CoachLines.get("progress_week_${days.coerceIn(0, 7)}")
