package com.activetrainer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.activetrainer.ActiveTrainerApp
import com.activetrainer.game.MuscleExplorer
import com.activetrainer.game.figure.MuscleGroup
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/** Text entry stays on the phone. The TV displays the same filtered list on the shared stage. */
@Composable
internal fun ExplorerControls(app: ActiveTrainerApp) {
    val explorer = app.engine.explorer
    val book = explorer.book
    DisposableEffect(book) {
        app.engine.phoneBusy = book
        onDispose { app.engine.phoneBusy = false }
    }
    if (book) {
        ReferenceBook(app, explorer)
    } else if (explorer.searching) {
        val inputState = rememberTextFieldState(explorer.query)
        LaunchedEffect(inputState) {
            snapshotFlow { inputState.text.toString() }.collect { if (it != explorer.query) explorer.search(it) }
        }
        BoxWithConstraints(Modifier.aspectRatio(16f / 9f)) {
            Row(
                Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset(maxWidth * (842f / 1920), maxHeight * (155f / 1080))
                    .size(maxWidth * (1040f / 1920), maxHeight * (90f / 1080))
                    .background(Color(0xFF1B1F25), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    state = inputState,
                    modifier = Modifier.weight(1f), lineLimits = TextFieldLineLimits.SingleLine, textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(Color.White),
                    decorator = { input ->
                        Box {
                            if (explorer.query.isEmpty()) Text(tr("Search guided exercises", "جست‌وجوی حرکات با مربی"), color = Color.LightGray, fontSize = 13.sp)
                            input()
                        }
                    },
                )
                if (explorer.query.isNotEmpty()) Text("×", Modifier.clickable { inputState.clearText() }.padding(horizontal = 8.dp), color = Color.White)
            }
        }
    }
}

@Composable
private fun ReferenceBook(app: ActiveTrainerApp, explorer: MuscleExplorer) {
    val person = app.trainer.repository.activeProfile
    val choices = explorer.planChoices
    val day = explorer.planDay
    val planned = choices?.manual?.get(day).orEmpty()
    var query by remember { mutableStateOf("") }
    var muscle by remember { mutableStateOf(explorer.group) }
    var gear by remember { mutableStateOf(choices?.gear?.takeIf { it == Gear.DUMBBELLS || it == Gear.GYM }) }
    var onlyPlan by remember { mutableStateOf(explorer.openPlanned) }
    var selected by remember { mutableStateOf<ReferenceExercise?>(null) }
    var rows by remember { mutableStateOf<List<ReferenceExercise>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    fun failed(e: Exception) {
        val message = tr("Cannot open the reference. Reopen the library.", "مرجع باز نشد. کتابخانه را دوباره باز کن.")
        app.notices.error("reference-load", message, "trainer", "read reference exercise data", e)
        error = message
    }
    LaunchedEffect(Unit) {
        try {
            rows = withContext(Dispatchers.IO) {
                ReferenceExercise.read(app.assets.open("exercise-reference.tsv").bufferedReader())
            }
            app.notices.clear("reference-load")
        } catch (e: IOException) {
            failed(e)
        } catch (e: IllegalArgumentException) {
            failed(e)
        }
    }
    val filtered = remember(rows, query, muscle, gear, onlyPlan, planned) {
        rows.orEmpty().filter { move ->
            (if (onlyPlan) move.id in planned else move.matches(gear) && (muscle == null || muscle in move.groups)) &&
                (query.isBlank() || ForgivingSearch.matches("${move.name} ${move.gear} ${move.category} ${move.level} " +
                    move.groups.joinToString(" ") { it.title }, query))
        }
    }
    LaunchedEffect(query, muscle, gear, onlyPlan) { listState.scrollToItem(0) }
    val close = { if (selected != null) selected = null else explorer.book = false }
    BackHandler { close() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp).imePadding()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = close) { Text(tr("Back", "بازگشت")) }
                Text(selected?.name ?: tr("Reference · ${filtered.size}", "مرجع · ${filtered.size}"), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (choices != null && selected == null) FilterChip(selected = onlyPlan, onClick = { onlyPlan = !onlyPlan },
                    label = { Text("${day.title()} · ${planned.size}") })
            }
            val move = selected
            val problem = error ?: explorer.saveError
            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error)
            when {
                move != null -> ReferenceDetails(app, move, person, explorer)
                rows == null -> if (error == null) CircularProgressIndicator()
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                            placeholder = { Text(tr("Search exercises", "جست‌وجوی حرکات"), maxLines = 1) })
                        if (!onlyPlan) {
                            SelectFilter(muscle, MuscleGroup.entries, tr("Muscle", "عضله"), { it.title }) { muscle = it }
                            SelectFilter(gear, Gear.entries, tr("Gear", "وسایل"), { it.title }) { gear = it }
                        }
                    }
                    if (filtered.isEmpty()) Text(tr("No matching exercises", "حرکتی پیدا نشد"), Modifier.padding(16.dp))
                    LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                        items(filtered, key = { it.id }) { row ->
                            Row(Modifier.fillMaxWidth().clickable { selected = row }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.name, style = MaterialTheme.typography.titleMedium)
                                    Text(row.primary.joinToString(" · ") { it.title } + "  ·  ${row.gear}  ·  ${row.level}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(if (row.id in planned) "✓" else "›", color = MaterialTheme.colorScheme.primary)
                            }
                            HorizontalDivider()
                        }
                    }
                    Text(tr("Free Exercise DB · English text · Manual logging only", "Free Exercise DB · متن انگلیسی · فقط ثبت دستی"),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun <T> SelectFilter(selected: T?, options: List<T>, empty: String, label: (T) -> String, change: (T?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 10.dp)) {
            Text((selected?.let(label) ?: empty) + " ▾", maxLines = 1)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(tr("All", "همه")) }, onClick = { change(null); expanded = false })
            options.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) }, onClick = { change(option); expanded = false })
            }
        }
    }
}

@Composable
private fun ReferenceDetails(app: ActiveTrainerApp, move: ReferenceExercise, person: UserProfile?, explorer: MuscleExplorer) {
    val history by app.trainer.repository.activeSessions.collectAsStateWithLifecycle()
    val pref = explorer.planChoices
    val day = explorer.planDay
    var weight by remember { mutableStateOf("") }
    var reps by remember { mutableStateOf("") }
    var comfortable by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("${move.gear} · ${move.category} · ${move.level}  /  " + move.primary.joinToString { it.title },
            color = MaterialTheme.colorScheme.primary)
        if (move.secondary.isNotEmpty()) Text(tr("Also works ", "عضلات کمکی · ") + move.secondary.joinToString { it.title })
        if (move.instructions.isEmpty()) Text(tr("No instructions in the source.", "مرجع توضیحی برای این حرکت ندارد."))
        move.instructions.forEachIndexed { i, step -> Text("${i+1}. $step") }
        if (pref != null && person != null && !person.heartCare) {
            HorizontalDivider()
            val manual = pref.manual[day].orEmpty()
            val included = move.id in manual
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Manual set · no camera checks", "ست دستی · بدون بررسی دوربین"), Modifier.weight(1f))
                if (day in pref.days || included) OutlinedButton(onClick = {
                    val ids = if (included) manual - move.id else manual + move.id
                    explorer.update(pref.copy(manual = if (ids.isEmpty()) pref.manual - day else pref.manual + (day to ids)))
                }) { Text((if (included) tr("Remove · ", "حذف از ") else tr("Add · ", "افزودن به ")) + day.title()) }
            }
            move.suggestion(history, person)?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(weight, { weight = it }, Modifier.weight(1f), singleLine = true,
                    label = { Text(if (move.gear == "dumbbell") tr("kg / hand", "کیلو در هر دست") else tr("kg", "کیلو")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(reps, { reps = it }, Modifier.weight(1f), singleLine = true,
                    label = { Text(tr("Reps", "تکرار")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                FilterChip(comfortable, { comfortable = !comfortable }, label = {
                    Text(if (comfortable) tr("Comfortable", "راحت") else tr("Too hard", "سخت"))
                })
                Button(onClick = {
                    val kg = weight.trim().map { it.digitToIntOrNull()?.toString() ?: it.toString() }.joinToString("")
                        .replace('٫', '.').replace(',', '.').toFloatOrNull()
                    val n = reps.trim().toIntOrNull()
                    message = when {
                        n == null || n <= 0 || (weight.isNotBlank() || move.gear == "dumbbell") && (kg == null || !kg.isFinite() || kg <= 0) ->
                            tr("Check reps and weight.", "تکرار و وزنه را بررسی کن.")
                        app.trainer.logReferenceSet(person.id, move, n, kg, comfortable) -> {
                            reps = ""
                            tr("Set recorded", "ست ثبت شد")
                        }
                        else -> tr("Could not record this set. Try again.", "ثبت ست ممکن نشد. دوباره تلاش کن.")
                    }
                }) { Text(tr("Log set", "ثبت ست")) }
            }
            if (message.isNotEmpty()) Text(message)
            history.forEach { s ->
                s.exercises.filter { it.exerciseId == move.key }.forEach { entry ->
                    val date = Instant.ofEpochMilli(s.completedAtMs).atZone(ZoneId.systemDefault()).toLocalDate()
                    Text("$date   ·   ${entry.completedReps}" + tr(" reps", " تکرار") + (entry.loadKg?.let { "   ·   $it kg" } ?: ""))
                }
            }
        }
    }
}
