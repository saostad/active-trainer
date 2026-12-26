package com.activetrainer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.ForgivingSearch
import com.activetrainer.trainer.MoveHistory
import com.activetrainer.trainer.MoveMeasure
import com.activetrainer.trainer.PainPoint
import com.activetrainer.trainer.PainScale
import com.activetrainer.trainer.PainTrend
import com.activetrainer.trainer.WeekTotals
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** The first day of the week where the user lives: Saturday in Persian, else as the device's region has it. */
internal fun firstDayOfWeek(): DayOfWeek =
    if (AppLocale.isPersian) DayOfWeek.SATURDAY else WeekFields.of(Locale.getDefault()).firstDayOfWeek

internal fun shortDate(date: LocalDate): String =
    AppLocale.digits(date.format(DateTimeFormatter.ofPattern(if (AppLocale.isPersian) "MM/dd" else "MMM d", Locale.US)))

@Composable
private fun ProgressCard(title: String, value: String?, content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                if (value != null) {
                    Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            content()
        }
    }
}

/** Minutes trained in each of the last weeks. Tapping a week shows its numbers in place of this week's. */
@Composable
internal fun WeeklyChartCard(weeks: List<WeekTotals>, targetDays: Int) {
    var chosen by remember(weeks) { mutableIntStateOf(weeks.lastIndex) }
    val week = weeks.getOrNull(chosen) ?: return
    fun words(w: WeekTotals) = tr(
        "${w.minutes} min · ${w.days}/$targetDays days",
        "${AppLocale.num(w.minutes)} دقیقه · ${AppLocale.num(w.days)} از ${AppLocale.num(targetDays)} روز",
    )
    ProgressCard(tr("Weekly training", "تمرین هفتگی"), words(week)) {
        val top = weeks.maxOf { it.minutes }.coerceAtLeast(1)
        val highest = weeks.indexOfLast { it.minutes == top }
        val line = MaterialTheme.colorScheme.outlineVariant
        Row(Modifier.fillMaxWidth()) {
            weeks.forEachIndexed { i, w ->
                ChartColumn(
                    label = shortDate(w.start).takeIf { (weeks.lastIndex - i) % labelStep(weeks.size) == 0 },
                    description = "${shortDate(w.start)}: ${words(w)}",
                    selected = i == chosen,
                    onClick = { chosen = i },
                ) {
                    // The highest week carries its number; the others are read off it, or tapped.
                    Text(
                        AppLocale.num(w.minutes),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (i == highest) MaterialTheme.colorScheme.onSurfaceVariant else Color.Transparent,
                    )
                    Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.BottomCenter) {
                        Canvas(Modifier.fillMaxWidth().height(1.dp)) { drawRect(line) }
                        if (w.minutes > 0) {
                            Box(
                                Modifier
                                    .padding(horizontal = 3.dp)
                                    .widthIn(max = 24.dp)
                                    .fillMaxWidth()
                                    .fillMaxHeight((w.minutes.toFloat() / top).coerceAtLeast(0.04f))
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (i == chosen) 1f else 0.45f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Pain before and after each therapy session, on one 0 to 10 scale, for one kind of session at a time. */
@Composable
internal fun PainChartCard(trends: List<PainTrend>) {
    var kind by remember(trends) { mutableStateOf(trends.firstOrNull()?.kind) }
    val trend = trends.firstOrNull { it.kind == kind } ?: return
    var chosen by remember(trend) { mutableIntStateOf(trend.points.lastIndex) }
    val point = trend.points[chosen]
    fun score(v: Int?) = v?.let { AppLocale.num(it) } ?: "–"
    fun words(p: PainPoint) = tr(
        "${shortDate(p.date)}: ${score(p.before)} before, ${score(p.after)} after",
        "${shortDate(p.date)}: قبل ${score(p.before)}، بعد ${score(p.after)}",
    )
    ProgressCard(tr("Pain", "درد"), words(point)) {
        if (trends.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                trends.forEach { t ->
                    FilterChip(
                        selected = t.kind == trend.kind,
                        onClick = { kind = t.kind },
                        label = { Text(t.kind.title, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
        } else {
            Text(trend.kind.title, style = MaterialTheme.typography.bodyMedium)
        }
        val before = MaterialTheme.colorScheme.onSurfaceVariant
        val after = MaterialTheme.colorScheme.primary
        val surface = MaterialTheme.colorScheme.surface
        val line = MaterialTheme.colorScheme.outlineVariant
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.width(24.dp).height(PAIN_PLOT.dp), verticalArrangement = Arrangement.SpaceBetween) {
                listOf(PainScale.RANGE.last, PainScale.RANGE.last / 2, PainScale.RANGE.first).forEach {
                    Text(AppLocale.num(it), style = MaterialTheme.typography.labelSmall, color = before)
                }
            }
            trend.points.forEachIndexed { i, p ->
                ChartColumn(
                    label = shortDate(p.date).takeIf { (trend.points.lastIndex - i) % labelStep(trend.points.size) == 0 },
                    description = words(p),
                    selected = i == chosen,
                    onClick = { chosen = i },
                ) {
                    Canvas(Modifier.fillMaxWidth().height(PAIN_PLOT.dp)) {
                        // The scale's ends sit half a label in, level with their numbers.
                        val inset = 8.dp.toPx()
                        fun y(v: Int) = size.height - inset - (size.height - 2 * inset) * v / PainScale.RANGE.last
                        listOf(PainScale.RANGE.first, PainScale.RANGE.last / 2, PainScale.RANGE.last).forEach {
                            drawLine(line, Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx())
                        }
                        val x = size.width / 2
                        if (p.before != null && p.after != null) {
                            drawLine(before, Offset(x, y(p.before)), Offset(x, y(p.after)), 2.dp.toPx(), StrokeCap.Round)
                        }
                        p.before?.let { beforeMark(Offset(x, y(it)), before, surface) }
                        p.after?.let { afterMark(Offset(x, y(it)), after, surface) }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.size(14.dp)) { beforeMark(center, before, surface) }
            Text(tr("Before", "قبل"), Modifier.padding(end = 10.dp), style = MaterialTheme.typography.labelMedium)
            Canvas(Modifier.size(14.dp)) { afterMark(center, after, surface) }
            Text(tr("After", "بعد"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            trend.averageChange?.let { change ->
                Text(averageWords(change), style = MaterialTheme.typography.labelMedium, color = before, maxLines = 1)
            }
        }
    }
}

private fun averageWords(change: Float): String {
    val size = AppLocale.digits(String.format(Locale.US, "%.1f", abs(change)))
    return when {
        abs(change) < 0.05f -> tr("No change on average", "به‌طور میانگین بدون تغییر")
        change < 0 -> tr("$size less on average", "به‌طور میانگین $size کمتر")
        else -> tr("$size more on average", "به‌طور میانگین $size بیشتر")
    }
}

/** Each move's latest best set and how its best sets went before that. */
@Composable
internal fun MoveHistoryCard(moves: List<MoveHistory>) {
    if (moves.isEmpty()) return
    var showAll by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    ProgressCard(tr("Exercises", "حرکت‌ها"), null) {
        moves.take(MOVES_AT_FIRST).takeUnless { showAll }?.forEach { MoveHistoryRow(it) }
        AnimatedVisibility(showAll) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(tr("Search", "جستجو")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val found = moves.filter { ForgivingSearch.matches(it.title, query) }
                if (found.isEmpty()) Text(tr("No match", "پیدا نشد"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                found.forEach { MoveHistoryRow(it) }
            }
        }
        if (moves.size > MOVES_AT_FIRST) {
            TextButton(
                onClick = {
                    showAll = !showAll
                    query = ""
                },
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(if (showAll) tr("Show fewer ▴", "نمایش کمتر ▴") else tr("All ${moves.size} ▾", "همهٔ ${AppLocale.num(moves.size)} حرکت ▾"))
            }
        }
    }
}

@Composable
private fun MoveHistoryRow(move: MoveHistory) {
    val last = move.last
    val details = listOfNotNull(
        shortDate(last.date),
        tr("best ${amount(move.best, move.measure)}", "بهترین ${amount(move.best, move.measure)}").takeIf { move.best > last.best },
        last.formPercent?.let { tr("$it% form", "${AppLocale.num(it)}٪ فرم") },
    ).joinToString(" · ")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(move.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (move.points.size > 1) Sparkline(move.points.map { it.best }, Modifier.width(76.dp).height(28.dp))
        Text(
            amount(last.best, move.measure),
            Modifier.widthIn(min = 64.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun amount(value: Int, measure: MoveMeasure): String = when (measure) {
    MoveMeasure.REPS -> tr(if (value == 1) "1 rep" else "$value reps", "${AppLocale.num(value)} تکرار")
    MoveMeasure.HOLD_SECONDS, MoveMeasure.TIME_SECONDS -> tr("$value s", "${AppLocale.num(value)} ثانیه")
}

/** A small line from zero up, in reading direction, with the latest value marked. */
@Composable
internal fun Sparkline(values: List<Int>, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.outline
    val surface = MaterialTheme.colorScheme.surface
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        val top = values.max().coerceAtLeast(1)
        val inset = 6.dp.toPx()
        val points = values.mapIndexed { i, v ->
            val along = if (values.size == 1) 1f else i / (values.size - 1f)
            val x = inset + (size.width - 2 * inset) * (if (rtl) 1f - along else along)
            Offset(x, size.height - inset - (size.height - 2 * inset) * v / top)
        }
        for ((a, b) in points.zipWithNext()) drawLine(quiet, a, b, 2.dp.toPx(), StrokeCap.Round)
        afterMark(points.last(), accent, surface)
    }
}

/** One tappable slot of a chart, as wide as its share, with its date under it. */
@Composable
private fun RowScope.ChartColumn(
    label: String?,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    plot: @Composable () -> Unit,
) {
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        plot()
        Text(
            label ?: "",
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        )
    }
}

private fun DrawScope.beforeMark(at: Offset, color: Color, surface: Color) {
    drawCircle(surface, 6.dp.toPx(), at)
    drawCircle(color, 4.dp.toPx(), at, style = Stroke(2.dp.toPx()))
}

private fun DrawScope.afterMark(at: Offset, color: Color, surface: Color) {
    drawCircle(surface, 6.dp.toPx(), at)
    drawCircle(color, 4.5.dp.toPx(), at)
}

/** Every how many columns a date fits under the chart. */
private fun labelStep(columns: Int): Int = (columns / 4f).roundToInt().coerceAtLeast(1)

private const val PAIN_PLOT = 104
private const val MOVES_AT_FIRST = 4
