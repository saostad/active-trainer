package com.activetrainer.trainer

import com.activetrainer.game.GameKind
import com.activetrainer.settings.AppSettings
import com.activetrainer.trainer.PhysicalLimitation.HIGH_BLOOD_PRESSURE
import com.activetrainer.trainer.PhysicalLimitation.NO_FLOOR
import com.activetrainer.trainer.PhysicalLimitation.NO_JUMPING
import com.activetrainer.trainer.PhysicalLimitation.POOR_BALANCE
import java.time.YearMonth

/** Which of the free sessions a person can choose from. */
object SuitableSessions {
    /** What keeps someone from taking part in a session as a whole: lying on the floor, jumping, standing on one leg, long hard holds. */
    private fun unsuitableWith(kind: GameKind): Set<PhysicalLimitation> = when (kind) {
        GameKind.YOGA_TRAINER, GameKind.YOGA_FLOW, GameKind.LOW_IMPACT_CARDIO, GameKind.HEART_HEALTH -> setOf(POOR_BALANCE)
        GameKind.MORNING_WORKOUT -> setOf(NO_FLOOR, NO_JUMPING, POOR_BALANCE)
        GameKind.FULL_BODY_BURN -> setOf(NO_FLOOR, NO_JUMPING, POOR_BALANCE, HIGH_BLOOD_PRESSURE)
        GameKind.BACK_CORE -> setOf(NO_FLOOR, HIGH_BLOOD_PRESSURE)
        GameKind.KNEE_CARE, GameKind.NECK_CARE, GameKind.DISC_CARE, GameKind.VEIN_CARE, GameKind.BODY_STRETCH -> setOf(NO_FLOOR)
        GameKind.ADVANCED_YOGA -> setOf(NO_FLOOR, POOR_BALANCE, HIGH_BLOOD_PRESSURE)
        GameKind.DESK_RELIEF, GameKind.HAND_CARE, GameKind.BARBER_HANDS -> emptySet()
    }

    /** A heart patient trains the heart with their own programme only; besides it there are the seated and hand routines. */
    private fun heartSuits(kind: GameKind, profile: UserProfile, settings: AppSettings, now: YearMonth) = when (kind) {
        GameKind.HAND_CARE, GameKind.BARBER_HANDS -> true
        GameKind.DESK_RELIEF -> profile.doctorApproved && HeartPlan.chestHealed(profile, settings, now)
        else -> false
    }

    fun of(profile: UserProfile, settings: AppSettings, now: YearMonth = YearMonth.now()): List<GameKind> = GameKind.entries.filter { kind ->
        unsuitableWith(kind).none { it in profile.limitations } && (!profile.heartCare || heartSuits(kind, profile, settings, now))
    }
}
