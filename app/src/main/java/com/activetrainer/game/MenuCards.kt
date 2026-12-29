package com.activetrainer.game

import com.activetrainer.audio.CoachLines
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.motion.CircuitPlanner
import com.activetrainer.game.motion.CircuitProgram
import com.activetrainer.game.motion.CoachMemory
import com.activetrainer.game.motion.CoachStyle
import com.activetrainer.game.motion.SessionScript
import com.activetrainer.game.motion.SpokenCoachConfig
import com.activetrainer.game.motion.YogaSessionPlanner
import com.activetrainer.game.motion.spokenStep
import com.activetrainer.game.motion.wholeMinutes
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

    /** Shared by the TV grid and the phone session picker. */
    sealed interface SessionOption : MenuCard {
        fun contains(kind: GameKind): Boolean
        fun playerLimit(maxPlayers: Int): Int
    }

    data class Session(val kind: GameKind) : SessionOption {
        override fun contains(kind: GameKind) = this.kind == kind
        override fun playerLimit(maxPlayers: Int) = kind.playerLimit(maxPlayers)
        override val title get() = kind.title
        override val spoken get() = kind.spokenName
    }

    /** One card on the main session grid that opens the Yoga level picker. */
    data class YogaGroup(val levels: List<GameKind>) : SessionOption {
        override fun contains(kind: GameKind) = kind in levels
        override fun playerLimit(maxPlayers: Int) = levels.maxOf { it.playerLimit(maxPlayers) }
        val summary get() = levels.joinToString(" · ") { requireNotNull(it.yogaLevel) }
        override val title get() = tr("Yoga", "یوگا")
        override val spoken get() = VoiceCue.GROUP_YOGA
    }

    /** Returns from a sub-menu (such as Yoga levels) to the full session grid. */
    data object Back : MenuCard {
        override val title get() = tr("‹  All sessions", "همه تمرین‌ها  ›")
        override val spoken get() = VoiceCue.GUIDE_ALL_SESSIONS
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
        /**
         * Cards for the main session grid: when two or more yoga levels are available, they collapse into a single
         * [YogaGroup] card at the position of the first yoga session so the user picks Yoga first and then a level.
         */
        fun sessionsForGrid(sessions: List<GameKind>): List<SessionOption> {
            val yoga = sessions.filter { it.isYoga }
            if (yoga.size < 2) return sessions.map(::Session)
            var addedGroup = false
            return buildList {
                for (kind in sessions) {
                    if (kind.isYoga) {
                        if (!addedGroup) {
                            add(YogaGroup(yoga))
                            addedGroup = true
                        }
                    } else {
                        add(Session(kind))
                    }
                }
            }
        }

        /** Only siblings are reachable by swiping a detail page. */
        fun detailSessions(selected: GameKind, sessions: List<GameKind>): List<GameKind> {
            if (sessions.count { it.isYoga } < 2) return sessions
            return sessions.filter { it.isYoga == selected.isYoga }
        }

        /** Cards for the Yoga level picker: the available yoga levels followed by a Back card. */
        fun yogaLevels(sessions: List<GameKind>): List<MenuCard> =
            sessions.filter { it.isYoga }.map(::Session) + Back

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

/** Work plus the actual spoken introductions for this profile. The duration control still selects the base class. */
internal fun GameKind.coachedMinutes(s: AppSettings, memory: CoachMemory): Int? {
    val (style, steps) = when (this) {
        GameKind.YOGA_FLOW -> CoachStyle.YOGA to YogaSessionPlanner.buildFlowSchedule(
            s.yogaSessionDuration, s.yogaFlowHoldSeconds, s.yogaFlowRestSeconds,
        ).map { it.spokenStep() }
        GameKind.ADVANCED_YOGA -> CoachStyle.ADVANCED_YOGA to
            DeskReliefPlanner.careSchedule(ReliefProgram.ADVANCED_YOGA, s).map { it.spokenStep(onFloor = true) }
        else -> return minutes(s, memory)
    }
    return wholeMinutes(SessionScript.write(steps, style, SpokenCoachConfig.from(s), memory).sumOf { it.step.workMs + it.pauseMs })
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
