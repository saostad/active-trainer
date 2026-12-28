package com.activetrainer.ui

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AnalysisResolution
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.CameraChoice
import com.activetrainer.settings.CoachVoiceKind
import com.activetrainer.settings.DeskReliefDuration
import com.activetrainer.settings.DiscLean
import com.activetrainer.settings.DiscRelease
import com.activetrainer.settings.DemoCoach
import com.activetrainer.settings.FigureAnatomyStyle
import com.activetrainer.settings.KneeCareDuration
import com.activetrainer.settings.MusicStyle
import com.activetrainer.settings.GamePlaySummary
import com.activetrainer.settings.NumberSpec
import com.activetrainer.settings.PlayStatsRepository
import com.activetrainer.settings.PoseBackend
import com.activetrainer.settings.PoseModel
import com.activetrainer.settings.Processor
import com.activetrainer.settings.SettingSpecs
import com.activetrainer.settings.SettingsRepository
import com.activetrainer.settings.StatsPeriod
import com.activetrainer.settings.WorkoutDuration
import com.activetrainer.settings.YogaDuration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SettingsBackground = Color(0xFF0D182A)
private val SettingsCard = Color(0xFF20324D)
private val SettingsText = Color(0xFFF7FAFF)
private val SettingsHelp = Color(0xFFDAE6F8)
private val SettingsAccent = Color(0xFF9ED4FF)
private val SettingsControl = Color(0xFF405A7E)

private enum class SettingsCategory(
    private val enTitle: String,
    private val faTitle: String,
    private val enDescription: String,
    private val faDescription: String,
) {
    TRAINER(
        "Personal trainer",
        "مربی شخصی",
        "Progression pace, form threshold, rest times, and safety notices",
        "سرعت پیشرفت، حداقل فرم درست، استراحت بین ست‌ها و هشدارهای ایمنی",
    ),
    STATISTICS(
        "Play statistics",
        "آمار بازی‌ها",
        "Plays, total time, and average duration for all games by date range",
        "تعداد بازی، زمان کل و میانگین مدت بازی برای همه بازی‌ها در بازه دلخواه",
    ),
    GESTURES(
        "Hands-free menu",
        "منوی حرکتی بدون لمس",
        "Arm reach, gesture hold time, and how to exit",
        "گستره حرکت دست، زمان نگه داشتن ژست‌ها و روش خروج از بازی",
    ),
    GAMES(
        "Session rules",
        "تنظیمات تمرین‌ها",
        "Hold, move and rest times for each session",
        "زمان حرکت، نگه داشتن و استراحت هر تمرین",
    ),
    CAMERA(
        "Camera & tracking",
        "دوربین و ردیابی بدن",
        "Play zone, camera, and body detection",
        "ناحیه بازی، انتخاب دوربین و تشخیص بدن بازیکنان",
    ),
    DISPLAY(
        "Display, sound & language",
        "نمایش، صدا و زبان",
        "Language, camera picture, skeletons, music, and effects",
        "زبان برنامه، تصویر دوربین، اسکلت بازیکنان، موسیقی و افکت‌های صوتی",
    );

    val title: String get() = tr(enTitle, faTitle)
    val description: String get() = tr(enDescription, faDescription)
}

@Composable
fun SettingsScreen(repo: SettingsRepository, playStats: PlayStatsRepository, onBack: () -> Unit) {
    val s by repo.settings.collectAsStateWithLifecycle()
    val sessions by playStats.sessions.collectAsStateWithLifecycle()
    var category by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var statsPeriod by rememberSaveable { mutableStateOf(StatsPeriod.ONE_WEEK) }
    var customStartDay by rememberSaveable { mutableStateOf(LocalDate.now().minusDays(6).toEpochDay()) }
    var customEndDay by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    var confirmClearStats by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val update: ((AppSettings) -> AppSettings) -> Unit = { error = repo.update(it) }
    val back = {
        confirmClearStats = false
        if (category == null) onBack() else category = null
    }
    BackHandler(onBack = back)

    Column(Modifier.fillMaxSize().background(SettingsBackground).padding(horizontal = 24.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = back) { Text(tr("← Back", "→ بازگشت")) }
            Spacer(Modifier.width(16.dp))
            Text(
                category?.title ?: tr("Settings", "تنظیمات"),
                color = SettingsText,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        key(category, s.language) {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (category == null) {
                    item("language_quick_picker") {
                        ChoiceRow(
                            label = tr("Language / زبان", "زبان / Language"),
                            options = AppLanguage.entries,
                            selected = s.language,
                            name = { it.nativeName },
                        ) { lang -> update { it.copy(language = lang) } }
                    }
                    SettingsCategory.entries.forEach { choice ->
                        item(choice.name) {
                            Surface(
                                onClick = { category = choice },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = SettingsCard,
                                contentColor = SettingsText,
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(choice.title, style = MaterialTheme.typography.titleMedium)
                                        Text(choice.description, color = SettingsText.copy(alpha = 0.78f))
                                    }
                                    Text(tr("›", "‹"), color = SettingsAccent, style = MaterialTheme.typography.headlineSmall)
                                }
                            }
                        }
                    }
                    item {
                        OutlinedButton(onClick = { error = repo.resetToDefaults() }) {
                            Text(tr("Reset to defaults", "بازگردانی به پیش‌فرض"))
                        }
                    }
                }
                if (category == SettingsCategory.TRAINER) {
                    item { Section(tr("Adaptive progression", "پیشرفت هوشمند")) }
                    SettingSpecs.trainer.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    item("trainerShowSafetySubstitutions") {
                        SwitchRow(
                            label = tr("Show safety swap notices", "نمایش توضیح جایگزینی‌های ایمنی"),
                            checked = s.trainerShowSafetySubstitutions,
                            help = tr(
                                "Explains whenever an exercise is replaced to protect a listed limitation or recent pain area.",
                                "هرگاه حرکتی به‌دلیل محدودیت جسمی یا گزارش درد جایگزین شود، دلیل آن را نمایش می‌دهد.",
                            ),
                        ) { v -> update { it.copy(trainerShowSafetySubstitutions = v) } }
                    }
                    item { Section(tr("Heart programme", "برنامهٔ قلب")) }
                    SettingSpecs.heartProgramme.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    item { Section(tr("New profiles", "پروفایل‌های جدید")) }
                    item(SettingSpecs.easierFromAge.key) { NumberRow(SettingSpecs.easierFromAge, s, update) }
                    item { Section(tr("Progress charts", "نمودارهای پیشرفت")) }
                    SettingSpecs.progress.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                }
                if (category == SettingsCategory.STATISTICS) {
                    val zone = ZoneId.systemDefault()
                    val customStart = LocalDate.ofEpochDay(customStartDay)
                    val customEnd = LocalDate.ofEpochDay(customEndDay)
                    val (rangeStartMs, rangeEndMs) = PlayStatsRepository.dateRangeMs(
                        period = statsPeriod,
                        customStart = customStart,
                        customEnd = customEnd,
                        zone = zone,
                    )
                    val summaries = PlayStatsRepository.summarize(sessions, rangeStartMs, rangeEndMs)
                    val totalPlays = summaries.sumOf { it.playCount }
                    val totalMs = summaries.sumOf { it.totalDurationMs }
                    val playedGamesCount = summaries.count { it.playCount > 0 }
                    val maxDurationMs = summaries.maxOfOrNull { it.totalDurationMs }?.coerceAtLeast(1L) ?: 1L

                    item("stats_period") {
                        StatsPeriodSelector(
                            selected = statsPeriod,
                            customStart = customStart,
                            customEnd = customEnd,
                            onPeriodChange = { statsPeriod = it },
                            onCustomStartChange = { picked ->
                                customStartDay = picked.toEpochDay()
                                if (picked.isAfter(customEnd)) customEndDay = picked.toEpochDay()
                            },
                            onCustomEndChange = { picked ->
                                customEndDay = picked.toEpochDay()
                                if (picked.isBefore(customStart)) customStartDay = picked.toEpochDay()
                            },
                        )
                    }
                    item("stats_overview") {
                        StatsOverviewCard(
                            period = statsPeriod,
                            rangeStartMs = rangeStartMs,
                            rangeEndMs = rangeEndMs,
                            totalPlays = totalPlays,
                            totalDurationMs = totalMs,
                            playedGames = playedGamesCount,
                            totalGames = summaries.size,
                            zone = zone,
                        )
                    }
                    item("stats_games_header") {
                        Section(tr("All games (${summaries.size})", "همه بازی‌ها (${AppLocale.num(summaries.size)})"))
                    }
                    items(summaries, key = { "stat_${it.kind.name}" }) { row ->
                        GameStatRow(summary = row, maxDurationMs = maxDurationMs)
                    }
                    item("stats_clear") {
                        SettingCard {
                            if (!confirmClearStats) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        tr("Reset play history", "پاک کردن تاریخچه بازی‌ها"),
                                        modifier = Modifier.weight(1f),
                                        color = SettingsHelp,
                                    )
                                    OutlinedButton(
                                        onClick = { confirmClearStats = true },
                                        enabled = sessions.isNotEmpty(),
                                    ) { Text(tr("Clear statistics", "پاک کردن آمار")) }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        tr("Delete all recorded play history for every game?", "همه سوابق ثبت‌شده برای تمام بازی‌ها حذف شود؟"),
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(onClick = {
                                            playStats.clearAll()
                                            confirmClearStats = false
                                        }) { Text(tr("Confirm clear", "تأیید و حذف")) }
                                        OutlinedButton(onClick = { confirmClearStats = false }) { Text(tr("Cancel", "انصراف")) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (category == SettingsCategory.CAMERA) {
                    item { Section(tr("Camera", "دوربین")) }
                    item { ChoiceRow(tr("Camera", "دوربین"), CameraChoice.entries, s.camera, { it.label }) { v -> update { it.copy(camera = v) } } }
                    item { ChoiceRow(tr("Resolution", "وضوح تصویر"), AnalysisResolution.entries, s.resolution, { it.label }) { v -> update { it.copy(resolution = v) } } }
                    SettingSpecs.power.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Play zone & eye safety", "ناحیه بازی و ایمنی چشم")) }
                    item("pauseWhenTooClose") {
                        SwitchRow(
                            label = tr("Eye-safety pause when too close", "توقف ایمنی چشم هنگام نزدیک شدن زیاد"),
                            checked = s.pauseWhenTooClose,
                            help = if (s.closestDepthPercent > 0) {
                                tr(
                                    "Pauses the game with a step-back warning whenever a kid gets too close to the TV/camera, then resumes automatically once they step back.",
                                    "هرگاه کودک بیش از حد به تلویزیون یا دوربین نزدیک شود، بازی با هشدار عقب رفتن متوقف می‌شود و پس از عقب رفتن به‌طور خودکار ادامه می‌یابد.",
                                )
                            } else {
                                tr(
                                    "Pauses the game with a step-back warning whenever a kid gets too close to the TV/camera, then resumes automatically once they step back. (Currently inactive while Closest distance limit is Off.)",
                                    "هرگاه کودک بیش از حد به تلویزیون یا دوربین نزدیک شود، بازی با هشدار عقب رفتن متوقف می‌شود. (تا زمانی که حداقل فاصله روی خاموش است، غیرفعال است.)",
                                )
                            },
                        ) { v -> update { it.copy(pauseWhenTooClose = v) } }
                    }
                    item("pauseWhenPlayerLeaves") {
                        SwitchRow(
                            label = tr("Auto-pause when player leaves", "توقف خودکار با خروج بازیکن"),
                            checked = s.pauseWhenPlayerLeaves,
                            help = tr(
                                "Pauses the game instead of ending the round when all active players leave the camera view. Step back in and raise one hand to continue right where you left off.",
                                "وقتی همه بازیکنان از کادر دوربین خارج شوند، به‌جای پایان بازی آن را متوقف می‌کند. به کادر برگردید و یک دست را بالا ببرید تا ادامه دهید.",
                            ),
                        ) { v -> update { it.copy(pauseWhenPlayerLeaves = v) } }
                    }
                    item(SettingSpecs.playerLossTolerance.key) { NumberRow(SettingSpecs.playerLossTolerance, s, update) }
                    item("showPlayerDividerLines") {
                        SwitchRow(
                            label = tr("Show player divider lines", "نمایش خطوط جداکننده بازیکنان"),
                            checked = s.showPlayerDividerLines,
                            help = tr(
                                "Draws virtual separating lines between players in all games so each player knows their play area.",
                                "خطوط جداکننده مجازی بین بازیکنان در همه بازی‌ها رسم می‌کند تا هرکس محدوده خود را بداند.",
                            ),
                        ) { v -> update { it.copy(showPlayerDividerLines = v) } }
                    }
                    item("showDepthZoneGuides") {
                        SwitchRow(
                            label = tr("Show depth & play-zone lines", "نمایش خطوط عمق و ناحیه بازی"),
                            checked = s.showDepthZoneGuides,
                            help = tr(
                                "Draws the play-zone floor mat, far detection limit, closest-distance line, side edges, and live step-back alerts.",
                                "کفپوش ناحیه بازی، خط دورترین تشخیص، خط نزدیک‌ترین فاصله، لبه‌های کناری و هشدارهای زنده عقب رفتن را نمایش می‌دهد.",
                            ),
                        ) { v -> update { it.copy(showDepthZoneGuides = v) } }
                    }
                    SettingSpecs.playZone.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Body tracking", "ردیابی بدن")) }
                    item { ChoiceRow(tr("Tracking engine", "موتور ردیابی"), PoseBackend.entries, s.poseBackend, { it.label }) { v -> update { it.copy(poseBackend = v) } } }
                    if (s.poseBackend == PoseBackend.MEDIAPIPE) {
                        item { ChoiceRow(tr("Model", "مدل تشخیص"), PoseModel.entries, s.model, { it.label }) { v -> update { it.copy(model = v) } } }
                    }
                    item { ChoiceRow(tr("Run on", "اجرا روی"), Processor.entries, s.processor, { it.label }) { v -> update { it.copy(processor = v) } } }
                    SettingSpecs.tracking.forEach { spec ->
                        item(spec.key) { NumberRow(spec, s, update) }
                        if (spec.key == "maxPlayers") {
                            item("prioritizeSmallerBodies") {
                                SwitchRow(
                                    label = tr("Prioritize smaller bodies", "اولویت با اندام کوچک‌تر"),
                                    checked = s.prioritizeSmallerBodies,
                                    help = tr(
                                        "Prefer people in the center zone, giving smaller bodies priority first.",
                                        "افراد ناحیه مرکزی با اندام کوچک‌تر را در اولویت قرار می‌دهد.",
                                    ),
                                ) { v -> update { it.copy(prioritizeSmallerBodies = v) } }
                            }
                        }
                    }
                    item { Section(tr("Finger tracking", "ردیابی انگشت")) }
                    item("fingerTracking") {
                        SwitchRow(
                            tr("Track fingers", "ردیابی انگشت‌ها"),
                            s.fingerTracking,
                            tr(
                                "Checks open hands, fists, spread fingers and wrist bends in the exercises that use them.",
                                "باز بودن دست، مشت، باز بودن انگشت‌ها و خم مچ را در تمرین‌هایی که لازم دارند بررسی می‌کند.",
                            ),
                        ) { v -> update { it.copy(fingerTracking = v) } }
                    }
                    if (s.fingerTracking) SettingSpecs.fingers.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                }
                if (category == SettingsCategory.GESTURES) {
                    item("voiceGuide") {
                        SwitchRow(
                            tr("Spoken guide", "راهنمای صوتی"),
                            s.voiceGuide,
                            tr("The coach greets whoever stands in front of the camera and says how to choose.", "مربی به هر کس جلوی دوربین بایستد سلام می‌کند و می‌گوید چطور انتخاب کند."),
                        ) { v -> update { it.copy(voiceGuide = v) } }
                    }
                    if (s.voiceGuide) SettingSpecs.guide.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    SettingSpecs.gestureMenu.forEach { spec ->
                        if (spec.key == "exitHoldSeconds") {
                            item("exitGestureEnabled") {
                                SwitchRow(
                                    tr("Cross arms (X) to exit session", "ضربدری کردن دست‌ها (X) برای خروج"),
                                    s.exitGestureEnabled,
                                ) { v ->
                                    update { it.copy(exitGestureEnabled = v) }
                                }
                            }
                        }
                        item(spec.key) { NumberRow(spec, s, update) }
                    }
                }
                if (category == SettingsCategory.GAMES) {
                    item { Section(tr("All sessions", "همه تمرین‌ها")) }
                    SettingSpecs.round.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    item {
                        SwitchRow(
                            tr("Show joint angles", "نمایش زاویه مفاصل"),
                            s.showJointAngles,
                            tr(
                                "Labels the checked knees, elbows, arms, trunk and hands on your body with their angle.",
                                "زاویه زانو، آرنج، دست، بالاتنه و انگشت‌هایی که بررسی می‌شود روی بدن شما نمایش داده می‌شود.",
                            ),
                        ) { v -> update { it.copy(showJointAngles = v) } }
                    }
                    item {
                        SwitchRow(
                            tr("3D demo figure", "آدمک سه‌بعدی"),
                            s.figure3d,
                            tr(
                                "Shows each move on a shaded 3D figure. Off draws the simple line figure.",
                                "هر حرکت را روی یک آدمک سه‌بعدی نشان می‌دهد. خاموش، آدمک خطی ساده را نشان می‌دهد.",
                            ),
                        ) { v -> update { it.copy(figure3d = v) } }
                    }
                    item {
                        SwitchRow(
                            tr("Hand close-up", "نمای نزدیک دست"),
                            s.handCloseUp,
                            tr(
                                "Hand and finger moves also show the 3D figure's hands up close.",
                                "در حرکت‌های دست و انگشت، دست‌های آدمک سه‌بعدی از نزدیک هم نشان داده می‌شود.",
                            ),
                        ) { v -> update { it.copy(handCloseUp = v) } }
                    }
                    item {
                        ChoiceRow(tr("Coach's look", "ظاهر مربی"), DemoCoach.entries, s.coach, { it.label }) { v -> update { it.copy(coach = v) } }
                    }
                    item {
                        ChoiceRow(
                            tr("Muscle & anatomy view", "نمایش عضلات و آناتومی"),
                            FigureAnatomyStyle.entries,
                            s.anatomyStyle,
                            { it.label },
                        ) { v -> update { it.copy(anatomyStyle = v) } }
                    }


                    item { Section(tr("Coach", "مربی")) }
                    item { SwitchRow(tr("Spoken corrections", "تذکر صوتی فرم"), s.spokenCorrections) { v -> update { it.copy(spokenCorrections = v) } } }
                    item {
                        SwitchRow(
                            tr("Strict coach", "مربی سخت‌گیر"),
                            s.strictCoach,
                            tr("Only correct reps count, and the clock waits until you fix a mistake.",
                                "فقط تکرار درست شمرده می‌شود و زمان می‌ایستد تا ایراد را اصلاح کنی."),
                        ) { v -> update { it.copy(strictCoach = v) } }
                    }
                    if (s.strictCoach) SettingSpecs.strict.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    if (s.spokenCorrections) SettingSpecs.corrections.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    SettingSpecs.voiceCoach.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    item {
                        SwitchRow(
                            tr("Captions", "زیرنویس"),
                            s.handCoachCaptions,
                            tr("Also writes the coach's words on the screen. With the voice coach off, they always show.",
                                "حرف‌های مربی را روی صفحه هم می‌نویسد. وقتی صدای مربی خاموش است، همیشه نشان داده می‌شود."),
                        ) { v -> update { it.copy(handCoachCaptions = v) } }
                    }
                    item { SwitchRow(tr("Right and wrong demo", "نمایش درست و غلط"), s.demoRightWrong) { v -> update { it.copy(demoRightWrong = v) } } }
                    item { SwitchRow(tr("Movement arrows", "فلش جهت حرکت"), s.demoArrows) { v -> update { it.copy(demoArrows = v) } } }
                    item { SwitchRow(tr("Close-up of small moves", "نمای نزدیک حرکت‌های کوچک"), s.demoCloseUp) { v -> update { it.copy(demoCloseUp = v) } } }
                    item {
                        SwitchRow(
                            tr("Pain check", "پرسش درد"),
                            s.painCheck,
                            tr("Asks how much it hurts before and after knee, back, neck, leg and hand sessions.", "قبل و بعد از تمرین زانو، کمر، گردن، پا و دست، میزان درد را می‌پرسد."),
                        ) { v -> update { it.copy(painCheck = v) } }
                    }
                    if (s.painCheck) SettingSpecs.painCheck.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Yoga sessions", "جلسات یوگا")) }
                    item { ChoiceRow(tr("Yoga Flow duration", "مدت یوگا فلو"), YogaDuration.entries, s.yogaSessionDuration, { it.label }) { v -> update { it.copy(yogaSessionDuration = v) } } }
                    SettingSpecs.yogaSessions.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    item { Section(tr("Morning Workout", "ورزش صبحگاهی")) }
                    item { ChoiceRow(tr("Workout duration", "مدت ورزش"), WorkoutDuration.entries, s.workoutDuration, { it.label }) { v -> update { it.copy(workoutDuration = v) } } }
                    SettingSpecs.morningWorkout.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Desk & Mouse Relief", "رفع خستگی میز و ماوس")) }
                    item { ChoiceRow(tr("Relief duration", "مدت تمرین"), DeskReliefDuration.entries, s.deskReliefDuration, { it.label }) { v -> update { it.copy(deskReliefDuration = v) } } }
                    SettingSpecs.deskRelief.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Hand routines", "تمرین‌های دست")) }
                    SettingSpecs.handCare.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Knee Care", "تقویت زانو")) }
                    item { ChoiceRow(tr("Knee session duration", "مدت تمرین زانو"), KneeCareDuration.entries, s.kneeCareDuration, { it.label }) { v -> update { it.copy(kneeCareDuration = v) } } }
                    SettingSpecs.kneeCare.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Full-Body Burn", "تمرین شدید تمام بدن")) }
                    SettingSpecs.fullBodyBurn.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Low-Impact Cardio", "هوازی کم‌فشار")) }
                    SettingSpecs.lowImpactCardio.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Heart Health Cardio", "هوازی سلامت قلب")) }
                    SettingSpecs.heartHealth.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Back Pain Core", "تقویت مرکز بدن برای کمردرد")) }
                    SettingSpecs.backCore.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Neck, lower back & leg veins", "گردن، کمر و رگ‌های پا")) }
                    item { ChoiceRow(tr("Relieve the back on", "رهاسازی کمر روی"), DiscRelease.entries, s.discRelease, { it.label }) { v -> update { it.copy(discRelease = v) } } }
                    item { ChoiceRow(tr("My body leans", "بدنم کج می‌شود"), DiscLean.entries, s.discLean, { it.label }) { v -> update { it.copy(discLean = v) } } }
                    SettingSpecs.care.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Full-Body Stretch", "کشش کل بدن")) }
                    SettingSpecs.stretch.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Advanced Yoga Flow", "یوگا فلو پیشرفته")) }
                    SettingSpecs.advancedYoga.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                }
                if (category == SettingsCategory.DISPLAY) {
                    item("language_display_picker") {
                        ChoiceRow(
                            label = tr("Language", "زبان برنامه"),
                            options = AppLanguage.entries,
                            selected = s.language,
                            name = { it.nativeName },
                        ) { lang -> update { it.copy(language = lang) } }
                    }
                    item { SwitchRow(tr("Large text", "نوشتهٔ درشت"), s.largeText) { v -> update { it.copy(largeText = v) } } }
                    item { SwitchRow(tr("Show camera picture", "نمایش تصویر دوربین"), s.showCameraPicture) { v -> update { it.copy(showCameraPicture = v) } } }
                    if (s.showCameraPicture) {
                        item(SettingSpecs.cameraBrightnessPercent.key) { NumberRow(SettingSpecs.cameraBrightnessPercent, s, update) }
                    }
                    item {
                        SwitchRow(
                            tr("Show player skeletons", "نمایش اسکلت بازیکنان"),
                            s.showSkeleton,
                            tr(
                                "See which players are controlling the game, even with the camera picture off.",
                                "نشان می‌دهد کدام بازیکنان بازی را کنترل می‌کنند، حتی وقتی تصویر دوربین خاموش است.",
                            ),
                        ) { v ->
                            update { it.copy(showSkeleton = v) }
                        }
                    }
                    if (s.showSkeleton) {
                        item {
                            SwitchRow(
                                tr("Only show skeleton on mistakes", "نمایش اسکلت فقط هنگام اشتباه"),
                                s.skeletonOnlyOnMistake,
                                tr(
                                    "During exercises, only draw the skeleton for whoever needs a correction, highlighting the wrong arm, leg or torso in yellow.",
                                    "حین تمرین، اسکلت فقط برای کسی نشان داده می‌شود که حرکت را اشتباه انجام می‌دهد و دست، پا یا بالاتنهٔ اشتباه زرد می‌شود.",
                                ),
                            ) { v ->
                                update { it.copy(skeletonOnlyOnMistake = v) }
                            }
                        }
                        item(SettingSpecs.skeletonOpacityPercent.key) { NumberRow(SettingSpecs.skeletonOpacityPercent, s, update) }
                    }
                    item(SettingSpecs.figurePulseMs.key) { NumberRow(SettingSpecs.figurePulseMs, s, update) }
                    item(SettingSpecs.sceneryOpacityPercent.key) { NumberRow(SettingSpecs.sceneryOpacityPercent, s, update) }
                    item { SwitchRow(tr("Mirror picture (like a mirror)", "تصویر آینه‌ای"), s.mirrorView) { v -> update { it.copy(mirrorView = v) } } }
                    item {
                        SwitchRow(
                            tr("TV sound over HDMI", "صدای تلویزیون از طریق HDMI"),
                            s.preferHdmiAudio,
                            tr("Turn off to use Android’s selected output.", "برای استفاده از خروجی انتخابی اندروید، این گزینه را خاموش کنید."),
                        ) { v -> update { it.copy(preferHdmiAudio = v) } }
                    }
                    item { SwitchRow(tr("Sound effects", "افکت‌های صوتی"), s.soundOn) { v -> update { it.copy(soundOn = v) } } }
                    item { SwitchRow(tr("Background music", "موسیقی پس‌زمینه"), s.musicOn) { v -> update { it.copy(musicOn = v) } } }
                    if (s.musicOn) {
                        item { SwitchRow(tr("Music in the menus", "موسیقی در منوها"), s.menuMusic) { v -> update { it.copy(menuMusic = v) } } }
                        item { ChoiceRow(tr("Music style", "سبک موسیقی"), MusicStyle.entries, s.musicStyle, { it.label }) { v -> update { it.copy(musicStyle = v) } } }
                    }
                    item {
                        SwitchRow(
                            tr("Voice coach (English & Persian)", "صدای مربی (فارسی و انگلیسی)"),
                            s.voiceCoachOn,
                            tr(
                                "Persian voice: tiny-ava by Mehdi Allahyari (OncillaAI), CC BY 4.0. The man's is the same voice, lowered.",
                                "صدای فارسی: tiny-ava از مهدی اللهیاری (OncillaAI)، مجوز CC BY 4.0. صدای مرد همان صداست که بم‌تر شده.",
                            ),
                        ) { v -> update { it.copy(voiceCoachOn = v) } }
                    }
                    item { ChoiceRow(tr("Coach's voice", "صدای مربی"), CoachVoiceKind.entries, s.coachVoice, { it.label }) { v -> update { it.copy(coachVoice = v) } } }
                    SettingSpecs.audio.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        color = SettingsAccent,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 14.dp),
    )
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SettingsCard,
        contentColor = SettingsText,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            content()
        }
    }
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: T?, name: (T) -> String, onSelect: (T) -> Unit) {
    SettingCard {
        Text(label, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(name(option)) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SettingsControl,
                        labelColor = SettingsText,
                        selectedContainerColor = SettingsAccent,
                        selectedLabelColor = SettingsBackground,
                    ),
                )
            }
        }
    }
}

@Composable
private fun NumberRow(spec: NumberSpec, s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    val stored = spec.read(s)
    // Local value while dragging; saved when the finger lifts.
    var dragging by remember(stored) { mutableStateOf(stored) }
    SettingCard {
        Row {
            Text(spec.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(spec.display(dragging), color = SettingsAccent, fontWeight = FontWeight.SemiBold)
        }
        Text(spec.help, color = SettingsHelp, style = MaterialTheme.typography.bodyMedium)
        val slider = remember(spec) { SliderState(dragging, spec.sliderSteps.coerceAtLeast(0), spec.min..spec.max) }
        slider.value = dragging
        Slider(
            state = slider,
            onValueChange = { dragging = spec.snap(it) },
            onValueChangeFinished = { update { cur -> spec.write(cur, dragging) } },
            colors = SliderDefaults.colors(
                thumbColor = SettingsAccent,
                activeTrackColor = SettingsAccent,
                inactiveTrackColor = SettingsControl,
                activeTickColor = SettingsBackground,
                inactiveTickColor = SettingsHelp,
            ),
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, help: String? = null, onChange: (Boolean) -> Unit) {
    SettingCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = SettingsAccent,
                    checkedThumbColor = SettingsBackground,
                    uncheckedTrackColor = SettingsControl,
                    uncheckedThumbColor = SettingsHelp,
                    uncheckedBorderColor = SettingsHelp,
                ),
            )
        }
        if (help != null) {
            Text(help, color = SettingsHelp, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val StatsDateFormatterEn: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
private val StatsDateFormatterFa: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US)

private fun formatStatsDate(date: LocalDate): String =
    if (AppLocale.isPersian) AppLocale.digits(date.format(StatsDateFormatterFa))
    else date.format(StatsDateFormatterEn)

@Composable
private fun StatsPeriodSelector(
    selected: StatsPeriod,
    customStart: LocalDate,
    customEnd: LocalDate,
    onPeriodChange: (StatsPeriod) -> Unit,
    onCustomStartChange: (LocalDate) -> Unit,
    onCustomEndChange: (LocalDate) -> Unit,
) {
    val context = LocalContext.current
    SettingCard {
        Text(tr("Time period", "بازه زمانی"), fontWeight = FontWeight.SemiBold)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatsPeriod.entries.forEach { period ->
                FilterChip(
                    selected = period == selected,
                    onClick = { onPeriodChange(period) },
                    label = { Text(period.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SettingsControl,
                        labelColor = SettingsText,
                        selectedContainerColor = SettingsAccent,
                        selectedLabelColor = SettingsBackground,
                    ),
                )
            }
        }
        if (selected == StatsPeriod.CUSTOM) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        DatePickerDialog(
                            context,
                            { _, y, m, d -> onCustomStartChange(LocalDate.of(y, m + 1, d)) },
                            customStart.year,
                            customStart.monthValue - 1,
                            customStart.dayOfMonth,
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(tr("From: ${formatStatsDate(customStart)}", "از: ${formatStatsDate(customStart)}")) }
                OutlinedButton(
                    onClick = {
                        DatePickerDialog(
                            context,
                            { _, y, m, d -> onCustomEndChange(LocalDate.of(y, m + 1, d)) },
                            customEnd.year,
                            customEnd.monthValue - 1,
                            customEnd.dayOfMonth,
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(tr("To: ${formatStatsDate(customEnd)}", "تا: ${formatStatsDate(customEnd)}")) }
            }
        }
    }
}

@Composable
private fun StatsOverviewCard(
    period: StatsPeriod,
    rangeStartMs: Long?,
    rangeEndMs: Long?,
    totalPlays: Int,
    totalDurationMs: Long,
    playedGames: Int,
    totalGames: Int,
    zone: ZoneId,
) {
    val rangeLabel = if (rangeStartMs == null || rangeEndMs == null) {
        tr("All recorded history", "کل تاریخچه ثبت‌شده")
    } else {
        val startDate = Instant.ofEpochMilli(rangeStartMs).atZone(zone).toLocalDate()
        val endDate = Instant.ofEpochMilli(rangeEndMs).atZone(zone).toLocalDate()
        if (startDate == endDate) {
            "${period.label} · ${formatStatsDate(startDate)}"
        } else {
            "${period.label} · ${formatStatsDate(startDate)} – ${formatStatsDate(endDate)}"
        }
    }
    val avgMs = if (totalPlays > 0) totalDurationMs / totalPlays else 0L
    SettingCard {
        Text(rangeLabel, color = SettingsAccent, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatMetric(tr("Total plays", "تعداد کل بازی"), AppLocale.num(totalPlays), Modifier.weight(1f))
            StatMetric(tr("Total time", "زمان کل"), PlayStatsRepository.formatDuration(totalDurationMs), Modifier.weight(1f))
            StatMetric(tr("Average", "میانگین"), PlayStatsRepository.formatAverage(avgMs), Modifier.weight(1f))
            StatMetric(
                tr("Games played", "بازی‌های انجام‌شده"),
                "${AppLocale.num(playedGames)} / ${AppLocale.num(totalGames)}",
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = SettingsHelp, style = MaterialTheme.typography.labelMedium)
        Text(value, color = SettingsText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GameStatRow(summary: GamePlaySummary, maxDurationMs: Long) {
    val played = summary.playCount > 0
    val barFraction = if (played) {
        (summary.totalDurationMs.toFloat() / maxDurationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f
    SettingCard {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    summary.kind.title,
                    color = if (played) SettingsText else SettingsText.copy(alpha = 0.55f),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    summary.kind.category,
                    color = SettingsHelp.copy(alpha = if (played) 0.8f else 0.45f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val playsText = if (AppLocale.isPersian) {
                    "${AppLocale.num(summary.playCount)} بار"
                } else {
                    val playsWord = if (summary.playCount == 1) "play" else "plays"
                    "${summary.playCount} $playsWord"
                }
                Text(
                    "$playsText · ${PlayStatsRepository.formatDuration(summary.totalDurationMs)}",
                    color = if (played) SettingsAccent else SettingsHelp.copy(alpha = 0.5f),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (played) PlayStatsRepository.formatAverage(summary.averageDurationMs)
                    else tr("Not played in period", "در این بازه بازی نشده"),
                    color = SettingsHelp.copy(alpha = if (played) 0.85f else 0.45f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (played) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(SettingsControl),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(barFraction)
                        .fillMaxHeight()
                        .background(Color(summary.kind.accentColor)),
                )
            }
        }
    }
}
