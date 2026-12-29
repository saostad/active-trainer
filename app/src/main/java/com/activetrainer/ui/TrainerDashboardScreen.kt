package com.activetrainer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.PlayStatsRepository
import com.activetrainer.trainer.AdaptationOutcome
import com.activetrainer.trainer.ExerciseCatalog
import com.activetrainer.trainer.PersonalGoal
import com.activetrainer.trainer.PlannedStepMode
import com.activetrainer.trainer.PlannedWorkout
import com.activetrainer.trainer.TrainingProgress
import com.activetrainer.trainer.UserProfile
import com.activetrainer.trainer.WorkoutSessionRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Personal Trainer home dashboard for the currently loaded profile. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrainerDashboardScreen(
    profile: UserProfile,
    todayPlan: PlannedWorkout,
    onBack: () -> Unit,
    history: List<WorkoutSessionRecord>,
    lastAdaptation: AdaptationOutcome?,
    settings: AppSettings,
    onStartToday: () -> Unit,
    onStartBaseline: () -> Unit,
    onOpenFreeSessions: () -> Unit,
    onSwitchProfile: () -> Unit,
    onEditProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleLanguage: () -> Unit,
    onDismissAdaptation: () -> Unit,
) {
    var showSteps by remember(todayPlan.id) { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top Header
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(tr("← Back", "→ بازگشت"), maxLines = 1)
                }
                ProfileAvatar(profile, 52.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        profile.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = buildList {
                        profile.age()?.let { add(tr("$it yrs", "${AppLocale.num(it)} سال")) }
                        if (!profile.heartCare) add(profile.fitnessLevel.label)
                        add(
                            when (history.size) {
                                0 -> tr("No sessions yet", "هنوز جلسه‌ای ثبت نشده")
                                1 -> tr("1 session", "۱ جلسه")
                                else -> tr("${history.size} sessions", "${AppLocale.num(history.size)} جلسه")
                            },
                        )
                    }.joinToString(" · ")
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                OutlinedButton(onClick = onSwitchProfile, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(tr("Switch", "تغییر کاربر"), maxLines = 1)
                }
                OutlinedButton(onClick = onEditProfile, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(tr("Edit", "ویرایش"), maxLines = 1)
                }
                OutlinedButton(onClick = onOpenSettings, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(tr("Settings", "تنظیمات"), maxLines = 1)
                }
                OutlinedButton(onClick = onToggleLanguage, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(if (settings.language == AppLanguage.PERSIAN) "EN" else "فا", maxLines = 1)
                }
            }

            // Latest Adaptation Takeaway (shown right after finishing a session!)
            if (lastAdaptation != null && lastAdaptation.adaptationNote.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            lastAdaptation.adaptationNote,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissAdaptation) {
                            Text(tr("OK", "باشه"))
                        }
                    }
                }
            }

            // Main 2-column Dashboard
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Left column (56%): Today's Plan Hero + Recent History
                Column(
                    Modifier
                        .weight(1.25f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(22.dp)),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    tr("TODAY'S WORKOUT", "تمرین امروز من"),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    if (todayPlan.steps.isEmpty()) todayPlan.title else tr(
                                        "~${todayPlan.estimatedMinutes} min · ${todayPlan.provenance.source.label}",
                                        "حدود ${AppLocale.num(todayPlan.estimatedMinutes)} دقیقه · ${todayPlan.provenance.source.label}",
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    todayPlan.focusSummary,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                PeopleBadge(1)
                            }

                            if (todayPlan.coachNotes.isNotEmpty()) {
                                todayPlan.coachNotes.forEach { note ->
                                    Text(
                                        "• $note",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                }
                            }

                            if (settings.trainerShowSafetySubstitutions && todayPlan.substitutions.isNotEmpty()) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(WarningColor.copy(alpha = 0.12f))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        tr("Safety adaptations", "تطبیق ایمنی حرکات"),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = WarningColor,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    todayPlan.substitutions.take(3).forEach { sub ->
                                        Text(
                                            sub.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }

                            if (profile.needsDoctor) Text(needsDoctorText(), color = WarningColor, style = MaterialTheme.typography.bodyMedium)

                            // Primary action row
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = if (profile.needsDoctor) onEditProfile else onStartToday,
                                    modifier = Modifier.weight(1.4f),
                                    contentPadding = PaddingValues(vertical = 12.dp),
                                ) {
                                    Text(
                                        if (profile.needsDoctor) tr("Open profile", "باز کردن پروفایل") else if (todayPlan.steps.isEmpty()) todayPlan.title else tr("Start Workout", "شروع تمرین امروز"),
                                        maxLines = 1, fontWeight = FontWeight.Bold,
                                    )
                                }
                                if (!profile.heartCare) OutlinedButton(
                                    onClick = onStartBaseline,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 12.dp),
                                ) {
                                    Text(
                                        if (profile.baselineDone) tr("Re-test", "ارزیابی مجدد") else tr("Baseline", "ارزیابی سطح"),
                                        maxLines = 1,
                                    )
                                }
                                OutlinedButton(
                                    onClick = onOpenFreeSessions,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 12.dp),
                                ) {
                                    Text(tr("Free", "آزاد"), maxLines = 1)
                                }
                            }

                            // Progressive disclosure of step list
                            TextButton(
                                onClick = { showSteps = !showSteps },
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Text(
                                    if (showSteps) tr("Hide exercises ▴", "پنهان کردن حرکات ▴")
                                    else tr("Preview ${todayPlan.steps.size} steps ▾", "مشاهده ${AppLocale.num(todayPlan.steps.size)} گام ▾"),
                                )
                            }
                            AnimatedVisibility(visible = showSteps) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    todayPlan.steps.forEach { step ->
                                        val detail = when (val m = step.mode) {
                                            is PlannedStepMode.RepTarget -> tr(
                                                "Set ${m.setNumber}/${m.totalSets} · ${m.targetReps} reps",
                                                "ست ${AppLocale.num(m.setNumber)}/${AppLocale.num(m.totalSets)} · ${AppLocale.num(m.targetReps)} تکرار",
                                            )
                                            is PlannedStepMode.HoldTarget -> tr(
                                                "Set ${m.setNumber}/${m.totalSets} · ${m.targetSeconds}s",
                                                "ست ${AppLocale.num(m.setNumber)}/${AppLocale.num(m.totalSets)} · ${AppLocale.num(m.targetSeconds)} ث",
                                            )
                                            is PlannedStepMode.TimedWork -> tr("${m.workSeconds}s", "${AppLocale.num(m.workSeconds)} ث")
                                            else -> tr("Max clean", "حداکثر توان")
                                        }
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                step.exercise.title,
                                                modifier = Modifier.weight(1f),
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                detail,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Recent History
                    if (history.isNotEmpty()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    tr("Recent sessions", "جلسات اخیر"),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                history.take(5).forEach { rec ->
                                    SessionHistoryRow(rec)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // Right column (44%): Goal Progress + Charts + Active Limitations
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val today = remember(history) { LocalDate.now() }
                    if (history.isNotEmpty()) {
                        WeeklyChartCard(
                            remember(history, today, settings.progressWeeks, AppLocale.isPersian) {
                                TrainingProgress.weeks(history, settings.progressWeeks, today, TrainingProgress.firstDayOfWeek())
                            },
                            targetDays = profile.daysPerWeek,
                        )
                    }
                    PainChartCard(remember(history, settings.progressSessions) { TrainingProgress.pain(history, settings.progressSessions) })
                    if (!profile.heartCare) profile.goals.forEach { goal ->
                        GoalProgressCard(profile = profile, goal = goal, history = history, sessions = settings.progressSessions)
                    }
                    MoveHistoryCard(remember(history, settings.progressSessions) { TrainingProgress.moves(history, settings.progressSessions) })

                    if (profile.limitations.isNotEmpty()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    tr("Protected areas", "محدودیت‌های فعال"),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    profile.limitations.forEach { lim ->
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f))
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                        ) {
                                            Text(lim.shortLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                                Text(
                                    tr(
                                        "Stop immediately if any move causes sharp pain; this trainer does not replace medical care.",
                                        "در صورت درد تیز تمرین را متوقف کنید؛ این برنامه جایگزین پزشک یا فیزیوتراپ نیست.",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun GoalProgressCard(
    profile: UserProfile,
    goal: PersonalGoal,
    history: List<WorkoutSessionRecord>,
    sessions: Int,
) {
    val ladder = ExerciseCatalog.ladder(goal.track)
    val resolved = ExerciseCatalog.resolveLadderExercise(goal.track, goal.currentLadderStep, profile.limitations)?.first
    val progress = goal.progressFraction(ladder.size)

    // The best set of each of the latest sessions that worked on this goal, oldest first.
    val recentPoints = remember(history, goal.track, sessions) {
        history.asReversed().mapNotNull { rec ->
            val matching = rec.exercises.filter { it.goalTrack == goal.track }
            if (matching.isEmpty()) null
            else if (goal.track.isHoldSeconds) matching.maxOf { it.completedHoldSeconds }
            else matching.maxOf { it.completedReps }
        }.takeLast(sessions)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    goal.track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (goal.track.isNumeric) {
                    Text(
                        tr("Goal: ${goal.track.formatValue(goal.targetValue)}", "هدف: ${goal.track.formatValue(goal.targetValue)}"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (goal.track.isNumeric) {
                val rungText = if (resolved != null && ladder.isNotEmpty()) {
                    tr(
                        "Step ${goal.currentLadderStep + 1}/${ladder.size}: ${resolved.title} · Now ${goal.currentCapacity}/set",
                        "مرحله ${AppLocale.num(goal.currentLadderStep + 1)}/${AppLocale.num(ladder.size)}: ${resolved.title} · الان ${AppLocale.num(goal.currentCapacity)} در ست",
                    )
                } else {
                    tr("Working: ${goal.currentCapacity}/set", "فعلی: ${AppLocale.num(goal.currentCapacity)} در ست")
                }
                Text(rungText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                LinearProgressIndicator(
                    progress = { progress.coerceAtLeast(0.03f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )

                if (recentPoints.size > 1) Sparkline(recentPoints, Modifier.fillMaxWidth().height(40.dp))
            } else {
                Text(
                    tr("Included automatically in your balanced daily plans.", "به‌صورت خودکار در برنامه‌های روزانهٔ شما لحاظ می‌شود."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SessionHistoryRow(rec: WorkoutSessionRecord) {
    val dateLabel = remember(rec.completedAtMs, AppLocale.isPersian) {
        shortDate(Instant.ofEpochMilli(rec.completedAtMs).atZone(ZoneId.systemDefault()).toLocalDate())
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(rec.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (rec.adaptationNote.isNotBlank()) {
                Text(
                    rec.adaptationNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                "$dateLabel · ${PlayStatsRepository.formatDuration(rec.durationMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            val metrics = buildList {
                if (rec.totalReps > 0) add(tr("${rec.totalReps} reps", "${AppLocale.num(rec.totalReps)} تکرار"))
                rec.goodFormPercent?.let { add(tr("$it% form", "${AppLocale.num(it)}٪ فرم")) }
                rec.rpe?.let { add(it.label) }
                if (rec.painBefore != null || rec.painAfter != null) {
                    val (before, after) = listOf(rec.painBefore, rec.painAfter).map { v -> v?.let { AppLocale.num(it) } ?: "–" }
                    add(tr("pain $before to $after", "درد از $before به $after"))
                }
            }.joinToString(" · ")
            if (metrics.isNotEmpty()) {
                Text(metrics, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
