package com.activetrainer.settings

import com.activetrainer.i18n.tr
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class GoalSetting(private val enTitle: String, private val faTitle: String, private val defaultRate: Int) {
    YOGA_TRAINER("Yoga for Beginners", "یوگا آموزشی", 6),
    YOGA_FLOW("Intermediate Yoga", "یوگا ساده", 4),
    MORNING_WORKOUT("Morning Workout", "ورزش صبحگاهی", 10),
    DESK_RELIEF("Desk & Mouse Relief", "رفع خستگی میز و ماوس", 8),
    HAND_CARE("Finger & Hand Care", "مراقبت از دست و انگشت", 6),
    KNEE_CARE("Knee Care", "تقویت زانو", 6);

    val title: String get() = tr(enTitle, faTitle)

    fun target(settings: AppSettings): Int = ceil(rate(settings) * settings.roundSeconds / 60.0).toInt()

    internal val spec get() = NumberSpec(
        key = "goal_$name",
        enLabel = enTitle,
        enHelp = "Goal points per minute.",
        min = 1f, max = 60f, step = 1f,
        faLabel = faTitle,
        faHelp = "امتیاز هدف در هر دقیقه.",
        read = { rate(it).toFloat() },
        write = { settings, value -> settings.copy(goalRates = settings.goalRates + (name to value.roundToInt())) },
    )

    private fun rate(settings: AppSettings) = settings.goalRates[name] ?: defaultRate
}
