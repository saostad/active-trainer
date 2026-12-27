package com.activetrainer.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.activetrainer.app
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.SelfieCamera
import com.activetrainer.settings.CameraChoice
import com.activetrainer.trainer.BiologicalSex
import com.activetrainer.trainer.FitnessLevel
import com.activetrainer.trainer.GoalTrack
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.ProfileSetup
import com.activetrainer.trainer.ProfileValidator
import com.activetrainer.trainer.SetupStep
import com.activetrainer.trainer.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Makes a new profile, one question to a page; a choice of one answer goes on by itself. [onSave] gets the profile and
 * its photo after the last page and returns what is wrong with it, or null. [cameraState] tells why there is no picture.
 */
@Composable
internal fun ProfileWizard(
    selfie: SelfieCamera,
    cameraState: String,
    onSave: (UserProfile, Bitmap?) -> String?,
    onCancel: () -> Unit,
) {
    var setup by remember { mutableStateOf(ProfileSetup()) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var step by remember { mutableStateOf(SetupStep.NAME) }
    var error by remember { mutableStateOf<String?>(null) }

    fun next() {
        error = setup.problem(step)
        if (error != null) return
        val following = setup.after(step)
        if (following != null) step = following else error = onSave(setup.profile(), photo)
    }

    fun back() {
        error = null
        val previous = setup.before(step)
        if (previous != null) step = previous else onCancel()
    }
    BackHandler(onBack = ::back)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().displayCutoutPadding().padding(horizontal = 24.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(onClick = ::back, modifier = Modifier.heightIn(min = 48.dp)) { Text(tr("← Back", "→ بازگشت"), maxLines = 1) }
                Progress(setup.steps.indexOf(step), setup.steps.size, Modifier.weight(1f))
                val last = setup.after(step) == null
                val answered = when (step) {
                    SetupStep.SEX -> setup.sex != null
                    SetupStep.GOAL -> setup.goal != null
                    SetupStep.LEVEL -> setup.level != null
                    SetupStep.NAME -> setup.name.isNotBlank()
                    SetupStep.AGE -> setup.age.isNotEmpty()
                    SetupStep.PHOTO, SetupStep.LIMITS, SetupStep.HEART, SetupStep.TIME -> true
                }
                Button(onClick = ::next, enabled = answered, modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 120.dp)) {
                    Text(
                        when {
                            last -> tr("Create profile", "ساخت پروفایل")
                            step == SetupStep.PHOTO && photo == null -> tr("Skip", "بدون عکس")
                            step == SetupStep.LIMITS && setup.limitations.isEmpty() -> tr("None", "ندارم")
                            else -> tr("Next", "بعدی")
                        },
                        maxLines = 1,
                    )
                }
            }
            val away = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
            AnimatedContent(
                step, Modifier.fillMaxSize(), label = "step",
                transitionSpec = {
                    val side = if (targetState > initialState) away else -away
                    (slideInHorizontally { side * it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -side * it / 4 } + fadeOut())
                },
            ) { page ->
                Column(
                    Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(top = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // What is wrong takes the question's place, so that the keyboard does not cover the answer.
                    val wrong = error.takeIf { page == step }
                    Text(
                        wrong ?: question(page), color = if (wrong != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
                        style = if (wrong != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                    when (page) {
                        SetupStep.NAME -> Answer(setup.name, KeyboardType.Text, onDone = ::next) {
                            setup = setup.copy(name = it.take(ProfileValidator.MAX_NAME_LENGTH))
                            error = null
                        }
                        SetupStep.AGE -> Answer(setup.age, KeyboardType.Number, onDone = ::next) {
                            setup = setup.copy(age = it.filter(Char::isDigit).take(3))
                            error = null
                        }
                        SetupStep.SEX -> Choices(
                            listOf(BiologicalSex.FEMALE, BiologicalSex.MALE, BiologicalSex.UNSPECIFIED), 3, { it.label }, { it == setup.sex },
                        ) { setup = setup.copy(sex = it); next() }
                        SetupStep.PHOTO -> PhotoPage(selfie, cameraState, photo) { photo = it }
                        SetupStep.LIMITS -> Choices(PhysicalLimitation.entries, 5, { it.label }, { it in setup.limitations }) {
                            setup = setup.copy(limitations = if (it in setup.limitations) setup.limitations - it else setup.limitations + it)
                        }
                        SetupStep.HEART -> HeartPage(setup) { setup = it; error = null }
                        SetupStep.GOAL -> Choices(GoalTrack.entries, 4, { it.title }, { it == setup.goal }) { setup = setup.copy(goal = it); next() }
                        SetupStep.LEVEL -> Choices(FitnessLevel.entries, 3, { it.label }, { it == setup.level }) { setup = setup.copy(level = it); next() }
                        SetupStep.TIME -> {
                            Choices(ProfileValidator.ALLOWED_DURATIONS, 4, { tr("$it min", "${AppLocale.num(it)} دقیقه") }, { it == setup.minutes }) {
                                setup = setup.copy(minutes = it)
                            }
                            Choices(DAYS, DAYS.size, { tr("$it days a week", "${AppLocale.num(it)} روز در هفته") }, { it == setup.daysPerWeek }) {
                                setup = setup.copy(daysPerWeek = it)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val DAYS = listOf(2, 3, 4, 5, 6)

private fun question(step: SetupStep): String = when (step) {
    SetupStep.NAME -> tr("What is your name?", "اسمت چیست؟")
    SetupStep.AGE -> tr("How old are you?", "چند سال داری؟")
    SetupStep.SEX -> tr("What is your sex?", "جنسیتت چیست؟")
    SetupStep.PHOTO -> tr("Take your photo", "عکست را بگیر")
    SetupStep.LIMITS -> tr("Any pain, injury or limits?", "درد، آسیب یا محدودیتی داری؟")
    SetupStep.HEART -> tr("About your heart", "دربارهٔ قلبت")
    SetupStep.GOAL -> tr("What is your goal?", "هدفت چیست؟")
    SetupStep.LEVEL -> tr("How fit are you now?", "الان چقدر آماده‌ای؟")
    SetupStep.TIME -> tr("How much shall we train?", "چقدر تمرین کنیم؟")
}

@Composable
private fun Progress(at: Int, of: Int, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(of) {
            val color = if (it <= at) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(color))
        }
    }
}

/** The one field of a page, with the keyboard open for it. */
@Composable
private fun Answer(value: String, keyboard: KeyboardType, onDone: () -> Unit, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value, onChange, Modifier.widthIn(max = 420.dp).fillMaxWidth().focusRequester(focus), singleLine = true,
        textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, keyboardType = keyboard, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { onDone() }),
    )
}

/** Large answers to tap, [columns] in a row. */
@Composable
private fun <T> Choices(options: List<T>, columns: Int, name: (T) -> String, selected: (T) -> Boolean, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        options.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { option ->
                    val on = selected(option)
                    Surface(
                        selected = on, onClick = { onSelect(option) }, modifier = Modifier.weight(1f).height(84.dp), shape = RoundedCornerShape(18.dp),
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                            Text(name(option), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 3)
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The camera in the round frame the photo will be shown in; either camera, or a picture that is already on the phone. */
@Composable
private fun PhotoPage(selfie: SelfieCamera, cameraState: String, photo: Bitmap?, onPhoto: (Bitmap?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var facing by remember { mutableStateOf(CameraChoice.FRONT) }
    var cropping by remember { mutableStateOf<Pair<Bitmap, PhotoCrop>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val live by selfie.frame.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                cropping = withContext(Dispatchers.Default) { readPicture(context.contentResolver, uri).let { it to faceCrop(context, it) } }
                error = null
            } catch (e: IOException) {
                error = context.photoNotRead(e)
            }
        }
    }
    val taking = photo == null
    DisposableEffect(taking, facing) {
        if (taking) selfie.open(facing)
        onDispose { selfie.close() }
    }
    cropping?.let { (picture, start) ->
        PhotoCropDialog(picture, start, onDone = { onPhoto(it); cropping = null }, onCancel = { cropping = null })
    }

    error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
        val shown = photo ?: live
        val take = { live?.let(onPhoto); Unit }
        Box(
            Modifier.size(220.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
                .clickable(enabled = taking && live != null, onClickLabel = tr("Take photo", "گرفتن عکس"), onClick = take),
            contentAlignment = Alignment.Center,
        ) {
            if (shown != null) Image(remember(shown) { shown.asImageBitmap() }, null, Modifier.fillMaxSize())
            else Text(cameraState, Modifier.padding(20.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.widthIn(min = 200.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val wide = Modifier.widthIn(min = 200.dp).heightIn(min = 52.dp)
            if (taking) {
                Button(onClick = take, enabled = live != null, modifier = wide) { Text(tr("Take photo", "عکس بگیر"), maxLines = 1) }
                OutlinedButton(onClick = { facing = if (facing == CameraChoice.FRONT) CameraChoice.REAR else CameraChoice.FRONT }, modifier = wide) {
                    Text(if (facing == CameraChoice.FRONT) tr("Rear camera", "دوربین پشت") else tr("Front camera", "دوربین جلو"), maxLines = 1)
                }
            } else OutlinedButton(onClick = { onPhoto(null) }, modifier = wide) { Text(tr("Take again", "دوباره بگیر"), maxLines = 1) }
            OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = wide) {
                Text(tr("From gallery", "از گالری"), maxLines = 1)
            }
        }
    }
}

@Composable
private fun HeartPage(setup: ProfileSetup, onChange: (ProfileSetup) -> Unit) {
    Surface(
        checked = setup.doctorApproved, onCheckedChange = { onChange(setup.copy(doctorApproved = it)) },
        shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("A doctor allowed exercise at home", "پزشک اجازهٔ ورزش در خانه داده است"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(checked = setup.doctorApproved, onCheckedChange = null)
        }
    }
    Row(Modifier.widthIn(max = 640.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            setup.surgeryMonths, { onChange(setup.copy(surgeryMonths = it.filter(Char::isDigit).take(3))) }, Modifier.weight(1f), singleLine = true,
            label = { Text(tr("Months since surgery", "چند ماه از عمل گذشته"), maxLines = 1) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            setup.emergencyPhone, { onChange(setup.copy(emergencyPhone = ProfileSetup.dialled(it))) }, Modifier.weight(1f), singleLine = true,
            label = { Text(tr("Emergency phone", "تلفن اضطراری"), maxLines = 1) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
        )
    }
}

/** Reports that a chosen photo could not be opened, and returns what to tell the person. */
internal fun android.content.Context.photoNotRead(e: IOException): String {
    val message = tr("This photo could not be opened. Choose another one.", "این عکس باز نشد. عکس دیگری انتخاب کنید.")
    app.notices.error("profile-photo", message, "profile", "photo could not be read", e)
    return message
}
