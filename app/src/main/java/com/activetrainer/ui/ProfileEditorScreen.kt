package com.activetrainer.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.CoachVoiceKind
import com.activetrainer.settings.DemoCoach
import com.activetrainer.settings.MusicStyle
import com.activetrainer.settings.PersonalSettings
import com.activetrainer.trainer.AvatarPalette
import com.activetrainer.trainer.BiologicalSex
import com.activetrainer.trainer.FitnessLevel
import com.activetrainer.trainer.GoalTrack
import com.activetrainer.trainer.PersonalGoal
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.ProfileSetup
import com.activetrainer.trainer.ProfileValidator
import com.activetrainer.trainer.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Year
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Everything about a profile, to change it; [ProfileWizard] makes new ones. [everyone] are the settings
 * without anybody's own on top; [onSave] gets a newly picked photo too, and [onTryVoice] lets a coach's voice be heard.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileEditorScreen(
    existing: UserProfile,
    everyone: AppSettings,
    onSave: (UserProfile, Bitmap?) -> String?,
    onTryVoice: (AppSettings) -> Unit,
    onDelete: (String) -> Boolean,
    onCancel: () -> Unit,
) {
    val currentYear = remember { Year.now().value }
    var name by remember(existing.id) { mutableStateOf(existing.name) }
    var avatarColor by remember(existing.id) { mutableIntStateOf(existing.avatarColor) }
    var ageText by remember(existing.id) { mutableStateOf(existing.age(currentYear)?.toString().orEmpty()) }
    var sex by remember(existing.id) { mutableStateOf(existing.sex) }
    var level by remember(existing.id) { mutableStateOf(existing.fitnessLevel) }
    var showBodyMetrics by remember(existing.id) { mutableStateOf(existing.heightCm != null || existing.weightKg != null) }
    var heightText by remember(existing.id) { mutableStateOf(existing.heightCm?.toString().orEmpty()) }
    var weightText by remember(existing.id) { mutableStateOf(existing.weightKg?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }.orEmpty()) }
    var limitations by remember(existing.id) { mutableStateOf(existing.limitations) }
    var selectedGoals by remember(existing.id) {
        mutableStateOf(existing.goals.associateBy { it.track })
    }
    var preferredMinutes by remember(existing.id) { mutableIntStateOf(existing.preferredMinutes) }
    var daysPerWeek by remember(existing.id) { mutableIntStateOf(existing.daysPerWeek) }
    var photo by remember(existing.id) { mutableStateOf(existing.photo) }
    var picked by remember(existing.id) { mutableStateOf<Bitmap?>(null) }
    var cropping by remember { mutableStateOf<Pair<Bitmap, PhotoCrop>?>(null) }
    var style by remember(existing.id) { mutableStateOf(existing.style) }
    val thisMonth = remember { YearMonth.now() }
    var monthsText by remember(existing.id) {
        mutableStateOf(existing.heartSurgery?.let { ChronoUnit.MONTHS.between(it, thisMonth).toString() }.orEmpty())
    }
    var doctorApproved by remember(existing.id) { mutableStateOf(existing.doctorApproved) }
    var emergencyText by remember(existing.id) { mutableStateOf(existing.emergencyPhone.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val heart = PhysicalLimitation.HEART in limitations

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                cropping = withContext(Dispatchers.Default) { readPicture(context.contentResolver, uri).let { it to faceCrop(context, it) } }
                error = null
            } catch (e: IOException) {
                error = context.photoNotRead(e)
            }
        }
    }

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
        val months = monthsText.trim().takeIf { it.isNotEmpty() }?.toLongOrNull()
        val goalsList = selectedGoals.values.toList()
        val draft = existing.copy(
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
            photo = photo,
            style = style,
            // Kept as it was stored unless the number of months was changed.
            heartSurgery = existing.heartSurgery?.takeIf { ChronoUnit.MONTHS.between(it, thisMonth) == months }
                ?: months?.let(thisMonth::minusMonths),
            doctorApproved = heart && doctorApproved,
            heartLevel = if (heart) existing.heartLevel else 1,
            emergencyPhone = emergencyText.trim().takeIf { it.isNotEmpty() },
        )
        error = onSave(draft, picked)
    }

    cropping?.let { (picture, start) ->
        PhotoCropDialog(picture, start, onDone = { picked = it; cropping = null }, onCancel = { cropping = null })
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Delete profile?", "پروفایل حذف شود؟")) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        if (!onDelete(existing.id)) error = tr("Could not delete profile.", "حذف پروفایل ممکن نشد.")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(tr("Delete", "حذف")) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(tr("Cancel", "انصراف")) }
            },
        )
    }

    ProfileForm(onBack = onCancel, action = tr("Save", "ذخیره"), onAction = ::submit, error = error) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("Edit Profile", "ویرایش پروفایل"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { confirmDelete = true }) {
                Text(tr("Delete", "حذف"), color = MaterialTheme.colorScheme.error)
            }
        }
        EditorSections(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            personal = {
                EditorSectionCard(tr("Profile", "مشخصات فردی")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        val shown = existing.copy(name = name, avatarColor = avatarColor, photo = photo)
                        val choose = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        ProfileAvatar(shown, 72.dp, Modifier.clickable(onClickLabel = tr("Choose a photo", "انتخاب عکس"), onClick = choose), picked)
                        FlowRow(
                            Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            OutlinedButton(onClick = choose, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(if (picked == null && photo == null) tr("Add photo", "افزودن عکس") else tr("Change photo", "تغییر عکس"))
                            }
                            if (picked != null || photo != null) {
                                TextButton(onClick = { picked = null; photo = null }) { Text(tr("Remove", "حذف عکس"), maxLines = 1) }
                            }
                        }
                    }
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

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AvatarPalette.COLORS.forEach { colorInt ->
                            val selected = colorInt == avatarColor
                            Box(
                                Modifier.weight(1f).height(48.dp).clickable { avatarColor = colorInt },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(if (selected) 30.dp else 24.dp)
                                        .clip(CircleShape)
                                        .background(Color(colorInt))
                                        .border(if (selected) 2.5.dp else 0.dp, Color.White, CircleShape),
                                )
                            }
                        }
                    }

                    Text(tr("Sex", "جنسیت"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BiologicalSex.entries.forEach { option ->
                            TrainerChip(label = option.label, selected = sex == option) { sex = option }
                        }
                    }

                    if (!heart) Text(tr("Current level", "سطح فعلی آمادگی"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!heart) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = heightText,
                                onValueChange = { heightText = it.filter(Char::isDigit).take(3); error = null },
                                label = { Text(tr("Height (cm)", "قد (سانتی‌متر)")) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = weightText,
                                onValueChange = { weightText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5); error = null },
                                label = { Text(tr("Weight (kg)", "وزن (کیلوگرم)")) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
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

                AnimatedVisibility(visible = heart) {
                    EditorSectionCard(tr("Heart programme", "برنامهٔ قلب")) {
                        Row(
                            Modifier.fillMaxWidth().clickable { doctorApproved = !doctorApproved },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                tr("A doctor allowed exercise at home", "پزشک اجازهٔ ورزش در خانه داده است"),
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                            )
                            Switch(checked = doctorApproved, onCheckedChange = { doctorApproved = it })
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = monthsText,
                                onValueChange = { monthsText = it.filter(Char::isDigit).take(3) },
                                label = { Text(tr("Months since surgery", "ماه‌های بعد از عمل"), maxLines = 1) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = emergencyText,
                                onValueChange = { emergencyText = ProfileSetup.dialled(it); error = null },
                                label = { Text(tr("Emergency phone", "تلفن اضطراری"), maxLines = 1) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            training = {
                if (!heart) EditorSectionCard(tr("Training goals", "اهداف تمرینی")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        GoalTrack.entries.forEach { track ->
                            val active = track in selectedGoals
                            TrainerChip(label = track.title, selected = active) {
                                selectedGoals = if (active) {
                                    if (selectedGoals.size > 1) selectedGoals - track else selectedGoals
                                } else {
                                    val existingGoal = existing.goals.firstOrNull { it.track == track }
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

                val draft = existing.copy(
                    limitations = limitations, birthYear = ageText.toIntOrNull()?.let { currentYear - it },
                )
                MyCoachCard(
                    settings = PersonalSettings.apply(PersonalSettings.suggested(draft, everyone), style),
                    onChange = { before, after -> style = PersonalSettings.choose(style, before, after) },
                    onTryVoice = onTryVoice,
                )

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
            },
        )
    }
}

private val editorPaneGap = 16.dp

/** Each pane needs room for a profile card, including the photo controls and text fields. */
internal fun fitsTwoEditorPanes(width: Dp) = (width - editorPaneGap) / 2 >= 320.dp

/** A single scroll on phones. Keep the two independent panes where both have room. */
@Composable
private fun EditorSections(
    modifier: Modifier,
    personal: @Composable ColumnScope.() -> Unit,
    training: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val spacing = Arrangement.spacedBy(12.dp)
        if (fitsTwoEditorPanes(maxWidth)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(editorPaneGap)) {
                val pane = Modifier.weight(1f).fillMaxHeight()
                Column(pane.verticalScroll(rememberScrollState()), verticalArrangement = spacing, content = personal)
                Column(pane.verticalScroll(rememberScrollState()), verticalArrangement = spacing, content = training)
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = spacing) {
                personal()
                training()
            }
        }
    }
}

/** How the coach looks and sounds for this person, and how easy the app is to read. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyCoachCard(settings: AppSettings, onChange: (AppSettings, AppSettings) -> Unit, onTryVoice: (AppSettings) -> Unit) {
    val change = { after: AppSettings -> onChange(settings, after) }
    val hear = { after: AppSettings -> change(after); onTryVoice(after) }

    @Composable
    fun <T> Choice(label: String, options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) {
        Column(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option -> TrainerChip(name(option), option == selected) { onSelect(option) } }
            }
        }
    }

    @Composable
    fun Toggle(label: String, checked: Boolean, onSet: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().clickable { onSet(!checked) }, verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Switch(checked = checked, onCheckedChange = onSet)
        }
    }

    EditorSectionCard(tr("My coach", "مربی من")) {
        Choice(tr("Look", "ظاهر"), DemoCoach.entries, settings.coach, { it.label }) { change(settings.copy(coach = it)) }
        Choice(tr("Voice", "صدا"), CoachVoiceKind.entries, settings.coachVoice, { it.label }) { hear(settings.copy(coachVoice = it)) }
        val speeds = listOf(75 to tr("Very slow", "خیلی آرام"), 85 to tr("Slow", "آرام"), 100 to tr("Normal", "معمولی"))
        Choice(tr("Speed", "سرعت"), speeds, speeds.firstOrNull { it.first == settings.voiceSpeedPercent }, { it?.second.orEmpty() }) {
            it?.let { (percent, _) -> hear(settings.copy(voiceSpeedPercent = percent)) }
        }
        Choice(tr("Music", "موسیقی"), listOf<MusicStyle?>(null) + MusicStyle.entries, settings.musicStyle.takeIf { settings.musicOn }, { it?.label ?: tr("Off", "خاموش") }) {
            change(if (it == null) settings.copy(musicOn = false) else settings.copy(musicOn = true, musicStyle = it))
        }
        Toggle(tr("Large text", "نوشتهٔ درشت"), settings.largeText) { change(settings.copy(largeText = it)) }
        Toggle(tr("Captions", "زیرنویس"), settings.handCoachCaptions) { change(settings.copy(handCoachCaptions = it)) }
        Toggle(tr("Strict coach", "مربی سخت‌گیر"), settings.strictCoach) { change(settings.copy(strictCoach = it)) }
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
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = selectedColor,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
    )
}
