package com.activetrainer.trainer

import com.activetrainer.game.figure.MuscleGroup
import com.activetrainer.i18n.tr
import java.io.BufferedReader

/** Text-only Free Exercise DB entries. Never dispatched to a camera detector. */
internal data class ReferenceExercise(
    val id: String, val name: String, val gear: String, val level: String, val category: String,
    val primary: Set<MuscleGroup>, val secondary: Set<MuscleGroup>, val instructions: List<String>,
) {
    val key get() = "reference:$id"
    val groups = primary + secondary
    fun matches(filter: Gear?) = when (filter) {
        Gear.BODY -> gear == "body only"
        Gear.DUMBBELLS -> gear == "dumbbell"
        Gear.GYM -> gear != "body only" && gear != "dumbbell"
        Gear.SUPPORT -> gear == "body only" && instructions.any { "bench" in it.lowercase() || "wall" in it.lowercase() }
        null -> true
    }

    companion object {
        private fun groups(raw: String) = raw.split(',').filter { it.isNotEmpty() && it != "-" }.map {
            when (it) {
                "traps", "neck" -> MuscleGroup.NECK_TRAPS
                "abductors" -> MuscleGroup.OUTER_HIPS
                "adductors" -> MuscleGroup.INNER_THIGHS
                "quadriceps" -> MuscleGroup.QUADS
                "middle back" -> MuscleGroup.UPPER_BACK
                "abdominals" -> MuscleGroup.ABS
                else -> MuscleGroup.valueOf(it.uppercase().replace(' ', '_'))
            }
        }.toSet()

        fun read(reader: BufferedReader) = reader.useLines { lines ->
            lines.map { line ->
                val f = line.split('\t')
                require(f.size >= 7 && f.take(6).all { it.isNotBlank() })
                ReferenceExercise(f[0], f[1], f[2], f[3], f[4], groups(f[5]), groups(f[6]), f.drop(7))
            }.toList().also { rows -> require(rows.isNotEmpty() && rows.distinctBy { it.id }.size == rows.size) }
        }
    }
}

/** Suggestions use only a weight the person actually reported as comfortable for this exact movement. */
internal fun ReferenceExercise.suggestion(history: List<WorkoutSessionRecord>, profile: UserProfile): String? {
    if (gear != "dumbbell" || profile.heartCare || profile.limitations.isNotEmpty()) return null
    val recent = history.filter { it.profileId == profile.id }.sortedByDescending { it.completedAtMs }
        .firstOrNull { session -> session.exercises.any { it.exerciseId == key } }
    val weight = recent?.exercises?.find { it.exerciseId == key }?.loadKg
    return when {
        weight == null -> tr("Try the lightest pair first. Record only comfortable sets.", "اول سبک‌ترین جفت دمبل را امتحان کن. فقط ست‌های راحت را ثبت کن.")
        recent.rpe != SessionRpe.JUST_RIGHT -> tr("Choose a lighter weight than $weight kg.", "وزنه‌ای سبک‌تر از $weight کیلو انتخاب کن.")
        else -> tr("Last comfortable weight per hand · $weight kg", "پیشنهاد بر اساس آخرین ست راحت · هر دست $weight کیلو")
    }
}
