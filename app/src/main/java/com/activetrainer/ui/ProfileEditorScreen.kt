package com.activetrainer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.AvatarPalette
import com.activetrainer.trainer.BiologicalSex
import com.activetrainer.trainer.FitnessLevel
import com.activetrainer.trainer.GoalTrack
import com.activetrainer.trainer.PersonalGoal
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.ProfileValidator
import com.activetrainer.trainer.UserProfile
import java.time.Year

/** Landscape-friendly studio screen for creating or editing a Personal Trainer profile. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditorScreen(
    existing: UserProfile?,
    onSave: (UserProfile) -> String?,
    onDelete: ((String) -> Unit)? = null,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)

    val currentYear = remember { Year.now().value }
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var avatarColor by remember(existing?.id) { mutableIntStateOf(existing?.avatarColor ?: AvatarPalette.COLORS.first()) }
    var ageText by remember(existing?.id) { mutableStateOf(existing?.age(currentYear)?.toString().orEmpty()) }
    var sex by remember(existing?.id) { mutableStateOf(existing?.sex ?: BiologicalSex.UNSPECIFIED) }
    var level by remember(existing?.id) { mutableStateOf(existing?.fitnessLevel ?: FitnessLevel.BEGINNER) }
    var showBodyMetrics by remember(existing?.id) { mutableStateOf(existing?.heightCm != null || existing?.weightKg != null) }
    var heightText by remember(existing?.id) { mutableStateOf(existing?.heightCm?.toString().orEmpty()) }
    var weightText by remember(existing?.id) { mutableStateOf(existing?.weightKg?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }.orEmpty()) }
    var limitations by remember(existing?.id) { mutableStateOf(existing?.limitations.orEmpty()) }
    var selectedGoals by remember(existing?.id) {
        mutableStateOf(
            existing?.goals?.associateBy { it.track }
                ?: mapOf(GoalTrack.PUSH_UPS to PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 20)),
        )
    }
    var preferredMinutes by remember(existing?.id) { mutableIntStateOf(existing?.preferredMinutes ?: 15) }
    var daysPerWeek by remember(existing?.id) { mutableIntStateOf(existing?.daysPerWeek ?: 3) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val parsedAge = ageText.trim().takeIf { it.isNotEmpty() }?.let {
            val v = it.toIntOrNull()
            if (v == null || v !in 5..105) {
                error = tr("Enter a valid age between 5 and 105.", "سن معتبر بین ۵ تا ۱۰۵ وارد کنید.")
                return
            }
            v
        }
        val parsedHeight = heightText.trim().takeIf { it.isNotEmpty() }?.let {
            val v = it.toIntOrNull()
            if (v == null) {
                error = tr("Height must be a whole number (cm).", "قد باید عدد صحیح (سانتی‌متر) باشد.")
                return
            }
            v
        }
        val parsedWeight = weightText.trim().takeIf { it.isNotEmpty() }?.let {
            val v = it.toFloatOrNull()
            if (v == null) {
                error = tr("Weight must be a number (kg).", "وزن باید عدد (کیلوگرم) باشد.")
                return
            }
            v
        }
        val goalsList = selectedGoals.values.toList()
        val draft = (existing ?: UserProfile(name = name)).copy(
            name = name.trim(),
            avatarColor = avatarColor,
            birthYear = parsedAge?.let { currentYear - it },
            sex = sex,
            heightCm = parsedHeight,
            weightKg = parsedWeight,
            fitnessLevel = level,
            limitations = limitations,
            goals = goalsList,
            preferredMinutes = preferredMinutes,
            daysPerWeek = daysPerWeek,
        )
        error = onSave(draft)
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Sticky Header
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                    Text(tr("← Back", "→ بازگشت"), maxLines = 1)
                }
                Text(
                    if (existing == null) tr("New Profile", "ساخت پروفایل جدید") else tr("Edit Profile", "ویرایش پروفایل"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (existing != null && onDelete != null) {
                    if (!confirmDelete) {
                        TextButton(onClick = { confirmDelete = true }) {
                            Text(tr("Delete", "حذف"), color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Button(
                            onClick = { onDelete(existing.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text(tr("Confirm delete", "تأیید حذف"), maxLines = 1)
                        }
                    }
                }
                Button(onClick = ::submit, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(tr("Save", "ذخیره"), maxLines = 1)
                }
            }

            error?.let { msg ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f))) {
                    Text(
                        msg,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            // Two-column landscape layout, independently scrollable, zero horizontal overflow.
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Left column: Identity + Physical Limitations
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    EditorSectionCard(tr("Profile", "مشخصات فردی")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it; error = null },
                                label = { Text(tr("Name", "نام")) },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f),
                            )
                            OutlinedTextField(
                                value = ageText,
                                onValueChange = { ageText = it.filter(Char::isDigit).take(3); error = null },
                                label = { Text(tr("Age", "سن")) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(0.7f),
                            )
                        }

                        // Avatar color dots
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            AvatarPalette.COLORS.forEach { colorInt ->
                                val picked = colorInt == avatarColor
                                Box(
                                    Modifier
                                        .size(if (picked) 30.dp else 24.dp)
                                        .clip(CircleShape)
                                        .background(Color(colorInt))
                                        .border(if (picked) 2.5.dp else 0.dp, Color.White, CircleShape)
                                        .clickable { avatarColor = colorInt },
                                )
                            }
                        }

                        Text(tr("Sex", "جنسیت"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            BiologicalSex.entries.forEach { option ->
                                TrainerChip(label = option.label, selected = sex == option) { sex = option }
                            }
                        }

                        Text(tr("Current level", "سطح فعلی آمادگی"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FitnessLevel.entries.forEach { option ->
                                TrainerChip(label = option.label, selected = level == option) { level = option }
                            }
                        }

                        TextButton(
                            onClick = { showBodyMetrics = !showBodyMetrics },
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Text(
                                if (showBodyMetrics) tr("Hide height & weight", "پنهان کردن قد و وزن")
                                else tr("+ Height & weight (optional)", "+ قد و وزن (اختیاری)"),
                            )
                        }
                        AnimatedVisibility(visible = showBodyMetrics) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = heightText,
                                    onValueChange = { heightText = it.filter(Char::isDigit).take(3) },
                                    label = { Text(tr("Height (cm)", "قد (سانتی‌متر)")) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = weightText,
                                    onValueChange = { weightText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5) },
                                    label = { Text(tr("Weight (kg)", "وزن (کیلوگرم)")) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    EditorSectionCard(tr("Physical limits & sensitive joints", "محدودیت‌های جسمی و نواحی حساس")) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PhysicalLimitation.entries.forEach { lim ->
                                val active = lim in limitations
                                TrainerChip(
                                    label = lim.label,
                                    selected = active,
                                    selectedColor = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                ) {
                                    limitations = if (active) limitations - lim else limitations + lim
                                }
                            }
                        }
                    }
                }

                // Right column: Goals, Milestone Targets & Schedule
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    EditorSectionCard(tr("Training goals", "اهداف تمرینی")) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            GoalTrack.entries.forEach { track ->
                                val active = track in selectedGoals
                                TrainerChip(label = track.title, selected = active) {
                                    selectedGoals = if (active) {
                                        if (selectedGoals.size > 1) selectedGoals - track else selectedGoals
                                    } else {
                                        val existingGoal = existing?.goals?.firstOrNull { it.track == track }
                                            ?: PersonalGoal(track = track, targetValue = track.defaultTarget)
                                        selectedGoals + (track to existingGoal)
                                    }
                                    error = null
                                }
                            }
                        }

                        // Inline target selectors for chosen numeric milestone goals (e.g. 20 or 100 push-ups!)
                        selectedGoals.values.filter { it.track.isNumeric }.forEach { goal ->
                            Spacer(Modifier.height(4.dp))
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        tr("${goal.track.title} target", "هدف ${goal.track.title}"),
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        goal.track.formatValue(goal.targetValue),
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    goal.track.presetTargets.forEach { preset ->
                                        TrainerChip(
                                            label = AppLocale.num(preset) + if (goal.track.isHoldSeconds) tr("s", " ث") else "",
                                            selected = goal.targetValue == preset,
                                        ) {
                                            selectedGoals = selectedGoals + (goal.track to goal.copy(targetValue = preset))
                                        }
                                    }
                                    val step = if (goal.track.isHoldSeconds) 15 else 5
                                    OutlinedButton(
                                        onClick = {
                                            val next = (goal.targetValue - step).coerceAtLeast(goal.track.minTarget)
                                            selectedGoals = selectedGoals + (goal.track to goal.copy(targetValue = next))
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(32.dp),
                                    ) { Text("−") }
                                    OutlinedButton(
                                        onClick = {
                                            val next = (goal.targetValue + step).coerceAtMost(goal.track.maxTarget)
                                            selectedGoals = selectedGoals + (goal.track to goal.copy(targetValue = next))
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(32.dp),
                                    ) { Text("+") }
                                }
                            }
                        }
                    }

                    EditorSectionCard(tr("Schedule", "برنامهٔ زمانی")) {
                        Text(tr("Session length", "مدت هر جلسه"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ProfileValidator.ALLOWED_DURATIONS.forEach { mins ->
                                TrainerChip(
                                    label = tr("$mins min", "${AppLocale.num(mins)} دقیقه"),
                                    selected = preferredMinutes == mins,
                                ) { preferredMinutes = mins }
                            }
                        }
                        Text(tr("Days per week", "روز در هفته"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 3, 4, 5, 6).forEach { d ->
                                TrainerChip(
                                    label = tr("$d days", "${AppLocale.num(d)} روز"),
                                    selected = daysPerWeek == d,
                                ) { daysPerWeek = d }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
internal fun TrainerChip(
    label: String,
    selected: Boolean,
    selectedColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = selectedColor,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
    )
}
