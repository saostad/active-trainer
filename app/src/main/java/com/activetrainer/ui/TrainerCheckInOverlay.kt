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
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.settings.PlayStatsRepository
import com.activetrainer.trainer.PendingCheckIn
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.SessionRpe
import com.activetrainer.trainer.TrainerSessionMode

/** Fast 1-tap post-session effort & pain check-in overlay so the coach adapts the next workout. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrainerCheckInOverlay(
    pending: PendingCheckIn,
    heartCare: Boolean,
    onSubmit: (rpe: SessionRpe, painAreas: Set<PhysicalLimitation>, addToLimitations: Boolean) -> Unit,
    onSkip: () -> Unit,
) {
    var selectingPain by remember(pending.record.id) { mutableStateOf(false) }
    var painAreas by remember(pending.record.id) { mutableStateOf<Set<PhysicalLimitation>>(emptySet()) }
    var addToProfile by remember(pending.record.id) { mutableStateOf(true) }

    val painOptions = listOf(
        PhysicalLimitation.KNEE_PAIN,
        PhysicalLimitation.LOWER_BACK_PAIN,
        PhysicalLimitation.SHOULDER_PAIN,
        PhysicalLimitation.NECK_PAIN,
        PhysicalLimitation.WRIST_PAIN,
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xC80B0D10))
            .displayCutoutPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), RoundedCornerShape(24.dp)),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (pending.record.mode == TrainerSessionMode.BASELINE) {
                                tr("Baseline complete", "ارزیابی سطح کامل شد")
                            } else {
                                tr("Session complete", "تمرین کامل شد")
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            tr("How did it feel?", "فشار تمرین امروز چطور بود؟"),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    TextButton(onClick = onSkip) {
                        Text(tr("Skip", "رد کردن"))
                    }
                }

                // Compact metrics strip; a heart patient's session is not about numbers.
                if (!heartCare) Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    CheckInStat(tr("Duration", "مدت"), PlayStatsRepository.formatDuration(pending.record.durationMs))
                    CheckInStat(tr("Reps", "تکرارها"), AppLocale.num(pending.record.totalReps))
                    pending.record.goodFormPercent?.let { pct ->
                        CheckInStat(tr("Good form", "فرم درست"), "${AppLocale.num(pct)}%")
                    }
                }

                if (pending.preliminaryOutcome.adaptationNote.isNotBlank()) {
                    Text(
                        pending.preliminaryOutcome.adaptationNote,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }

                // Single-row 1-tap RPE buttons
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onSubmit(SessionRpe.TOO_EASY, emptySet(), false) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) { Text(SessionRpe.TOO_EASY.label, maxLines = 1) }

                    Button(
                        onClick = { onSubmit(SessionRpe.JUST_RIGHT, emptySet(), false) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) { Text(SessionRpe.JUST_RIGHT.label, maxLines = 1) }

                    OutlinedButton(
                        onClick = { onSubmit(SessionRpe.HARD, emptySet(), false) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) { Text(SessionRpe.HARD.label, maxLines = 1) }

                    OutlinedButton(
                        onClick = { selectingPain = !selectingPain },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) { Text(SessionRpe.PAIN.label, color = MaterialTheme.colorScheme.error, maxLines = 1) }
                }

                if (heartCare) {
                    Button(
                        onClick = { onSubmit(SessionRpe.PAIN, setOf(PhysicalLimitation.HEART), false) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onPrimary),
                        contentPadding = PaddingValues(vertical = 14.dp),
                    ) { Text(tr("Chest pain, racing heart, dizziness or breathlessness", "درد سینه، تپش قلب، سرگیجه یا تنگی نفس داشتم"), textAlign = TextAlign.Center) }
                }

                AnimatedVisibility(visible = selectingPain) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            tr("Where did you feel discomfort?", "در کدام ناحیه درد یا ناراحتی حس کردید؟"),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            painOptions.forEach { lim ->
                                val picked = lim in painAreas
                                TrainerChip(
                                    label = lim.shortLabel,
                                    selected = picked,
                                    selectedColor = MaterialTheme.colorScheme.error,
                                ) {
                                    painAreas = if (picked) painAreas - lim else painAreas + lim
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = addToProfile, onCheckedChange = { addToProfile = it })
                            Text(
                                tr("Save as a protected area in my profile", "به‌عنوان محدودیت در پروفایل ذخیره شود"),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(
                            onClick = { onSubmit(SessionRpe.PAIN, painAreas, addToProfile) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(tr("Save & adapt next workout", "ثبت و تعدیل برنامهٔ بعدی"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckInStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
