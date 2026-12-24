package com.noop.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneIphone
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.HealthSigns
import com.noop.analytics.BatteryEstimator
import com.noop.analytics.MorningCheck
import com.noop.ble.LiveState
import com.noop.data.DailyMetric
import com.noop.widget.StressWidgetProducer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The pages of Settings, and the page each one goes back to. */
internal enum class SettingsPage(@StringRes val titleRes: Int, val parent: SettingsPage?) {
    INDEX(R.string.tuup_settings, null),
    TOOLS(R.string.tuup_aj_tools, INDEX),
    STRAP(R.string.tuup_strap, INDEX),
    PROFILE(R.string.tuup_aj_profile, INDEX),
    ZONES(R.string.tuup_aj_zones, PROFILE),
    CYCLE(R.string.tuup_aj_cycle, PROFILE),
    TRAIN(R.string.tuup_gym_s_title, INDEX),
    ALARM(R.string.tuup_alarm, INDEX),
    ALARM_DAYS(R.string.tuup_aj_days_time, ALARM),
    ALERTS(R.string.tuup_aj_alerts, INDEX),
    SITTING(R.string.tuup_aj_sit, ALERTS),
    PERSONAL(R.string.tuup_personal, INDEX),
    LOOK(R.string.tuup_aj_look, PERSONAL),
    DATA(R.string.tuup_aj_data, INDEX),
    ABOUT(R.string.tuup_aj_about, INDEX),
    CREDITS(R.string.tuup_aj_credits, ABOUT),
    ADVANCED(R.string.tuup_aj_adv, INDEX),
    EXPERIMENTS(R.string.tuup_aj_exp, ADVANCED),
    WHOOP5(R.string.tuup_aj_w5, ADVANCED),
}

/** Settings. Opened at [start] by a shortcut from another tab, going back leaves; from the index, it returns there. */
@Composable
internal fun SettingsScreen(
    vm: AppViewModel,
    onNavigate: (String) -> Unit,
    start: SettingsPage = SettingsPage.INDEX,
    unread: Int = 0,
    onOpenUpdates: () -> Unit = {},
    onExit: () -> Unit = {},
) {
    var page by rememberSaveable { mutableStateOf(start) }
    val back = { page.parent.let { if (page == start || it == null) onExit() else page = it } }
    BackHandler(enabled = page != start, onBack = back)
    val live by vm.live.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val sky = remember { NoopPrefs.showDayCycleBackground(context) }
    val behind = remember { NoopPrefs.skyBehindCards(context) }
    val open = { p: SettingsPage -> page = p }
    // Each page keeps where it was scrolled to, so coming back lands where it was left.
    val kept = rememberSaveableStateHolder()
    kept.SaveableStateProvider(page.name) {
        ScreenScaffold(
            title = uiString(page.titleRes),
            leading = { if (page == SettingsPage.INDEX) AvatarButton { page = SettingsPage.PROFILE } else BackButton(back) },
            topBackground = screenBackdropSlot(sky, behind),
            fullBleedBackground = screenBackdropFullBleed(sky, behind),
        ) {
            when (page) {
                SettingsPage.INDEX -> MainPage(vm, live, open, onNavigate)
                SettingsPage.TOOLS -> ToolsPage(onNavigate)
                SettingsPage.STRAP -> StrapPage(vm, live, onNavigate)
                SettingsPage.PROFILE -> ProfilePage(vm, open, onNavigate)
                SettingsPage.ZONES -> ZonesPage()
                SettingsPage.CYCLE -> CyclePage(vm)
                SettingsPage.TRAIN -> TrainSettingsPage()
                SettingsPage.ALARM -> AlarmPage(vm, live, open)
                SettingsPage.ALARM_DAYS -> AlarmDaysPage(vm)
                SettingsPage.ALERTS -> AlertsPage(vm, open)
                SettingsPage.SITTING -> SittingPage()
                SettingsPage.PERSONAL -> PersonalPage(open)
                SettingsPage.LOOK -> LookPage()
                SettingsPage.DATA -> DataPage(vm, onNavigate)
                SettingsPage.ABOUT -> AboutPage(vm, open, unread, onOpenUpdates)
                SettingsPage.CREDITS -> CreditsPage()
                SettingsPage.ADVANCED -> AdvancedPage(vm, open, onNavigate)
                SettingsPage.EXPERIMENTS -> ExperimentsPage(vm)
                SettingsPage.WHOOP5 -> Whoop5Page(vm, live)
            }
        }
    }
}

/** What the cards on top say right now, read once each time the page opens. */
private data class Featured(val habit: MorningCheck.Habit?, val missing: Int?, val stress: Double?)

private suspend fun readFeatured(vm: AppViewModel, days: List<DailyMetric>, context: Context): Featured = withContext(Dispatchers.Default) {
    val today = LocalDate.now()
    val journal = mergeJournalEntries(
        vm.repo.journal("my-whoop", "0000-01-01", "9999-12-31"), vm.repo.journal(JOURNAL_DEVICE_ID, "0000-01-01", "9999-12-31"),
    )
    val recovery = days.mapNotNull { d -> d.recovery?.let { d.day to it } }.toMap()
    val best = MorningCheck.habits(journal, recovery, today).filter { abs(it.delta ?: 0.0) >= 1 }.let { found ->
        found.filter { it.delta!! > 0 }.maxByOrNull { it.delta!! } ?: found.firstOrNull()
    }
    val answered = journal.filter { it.day == today.toString() }.map { it.question }
    val curve = StressWidgetProducer.todayCurve(vm.repo, vm.activeStrapId, NoopPrefs.stressPersonalBaseline(context))?.points
    val now = System.currentTimeMillis() / 1000L
    Featured(
        best, MorningCheck.questions.count { it !in answered },
        curve?.filter { it.level != null && it.ts <= now }?.maxByOrNull { it.ts }?.takeIf { now - it.ts < 2 * 3_600 }?.level,
    )
}

@Composable
private fun MainPage(vm: AppViewModel, live: LiveState, open: (SettingsPage) -> Unit, go: (String) -> Unit) {
    val context = LocalContext.current
    val days by vm.recentDays.collectAsStateWithLifecycle()
    val workouts by vm.workouts.collectAsStateWithLifecycle()
    val alert by vm.healthAlert.collectAsStateWithLifecycle()
    val signs = remember(days) { HealthSigns.latest(days, logicalDayKeyNow()) }
    val healthOff = alert != null || signs.any { it.level != null && it.level != HealthSigns.Level.NORMAL }
    var seen by remember { mutableStateOf<Featured?>(null) }
    LaunchedEffect(Unit) { vm.loadWorkouts() }
    LaunchedEffect(days) { seen = runCatching { readFeatured(vm, days, context) }.getOrNull() ?: seen }

    StrapSummaryCard(live) { open(SettingsPage.STRAP) }

    SetSection(R.string.tuup_aj_sec_body)
    val planned = 7.0
    val forecast = remember(days) { tomorrow(days, planned) }
    TapCard({ go(Destination.Intelligence.route) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (forecast != null) GlowRing((forecast.charge / 100).toFloat(), forecast.charge, Palette.recoveryColor(forecast.charge), 76.dp, 8.dp)
            else TileIcon(TuupIcons.Rings, Palette.chargeColor, size = 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(uiString(R.string.tuup_aj_tomorrow), style = NoopType.headline, color = Palette.textPrimary)
                Text(
                    if (forecast != null) uiString(R.string.tuup_aj_tomorrow_note) else uiString(R.string.tuup_aj_tomorrow_wait),
                    style = NoopType.subhead, color = Palette.textSecondary,
                )
            }
            Chevron()
        }
    }
    val waiting = uiString(R.string.tuup_aj_wait)
    val last = workouts.maxByOrNull { it.startTs }
    val habit = seen?.habit
    val features = listOf<@Composable (Modifier) -> Unit>(
        { m ->
            val points = habit?.delta?.roundToInt()
            FeatureCard(
                m, Icons.Outlined.Lightbulb, Palette.chargeColor, uiString(R.string.tuup_aj_helps), habit?.let { habitName(it.question) } ?: waiting,
                when {
                    points == null -> uiString(R.string.tuup_aj_helps_wait)
                    points > 0 -> uiString(R.string.tuup_aj_helps_up, points)
                    else -> uiString(R.string.tuup_aj_helps_down, -points)
                },
            ) { go(Destination.InsightsHub.route) }
        },
        { m ->
            val left = seen?.missing
            FeatureCard(
                m, Icons.AutoMirrored.Outlined.MenuBook, Palette.restColor, uiString(R.string.tuup_aj_diary),
                if (left == null) "\u2013" else if (left == 0) uiString(R.string.tuup_aj_diary_done) else uiString(R.string.tuup_aj_diary_left, left),
                uiString(R.string.tuup_aj_diary_note),
            ) { go(Destination.Insights.route) }
        },
        { m ->
            val scale = UnitPrefs.effortScale(context)
            FeatureCard(
                m, Icons.Outlined.FitnessCenter, Palette.effortColor, uiString(R.string.tuup_aj_workouts),
                last?.let { "${localLiteral(WorkoutEditing.displaySport(it.sport))}, ${((it.durationS ?: (it.endTs - it.startTs).toDouble()) / 60).roundToInt()} min" }
                    ?: uiString(R.string.tuup_aj_workouts_none),
                last?.let { w ->
                    val day = Instant.ofEpochSecond(w.startTs).atZone(ZoneId.systemDefault()).toLocalDate()
                    listOfNotNull(dayWord(day), w.strain?.let { uiString(R.string.tuup_aj_effort_x, UnitFormatter.effortDisplay(it, scale)) }).joinToString(", ")
                } ?: uiString(R.string.tuup_aj_workouts_note),
            ) { go(Destination.Workouts.route) }
        },
        { m ->
            FeatureCard(
                m, Icons.Outlined.FavoriteBorder, if (healthOff) Palette.statusWarning else Palette.metricRose, uiString(R.string.tuup_aj_health),
                if (signs.none { it.level != null }) waiting else if (healthOff) uiString(R.string.tuup_aj_health_off) else uiString(R.string.tuup_aj_health_ok),
                uiString(R.string.tuup_aj_health_note),
            ) { go(Destination.Health.route) }
        },
        { m ->
            val level = seen?.stress
            FeatureCard(
                m, Icons.Outlined.Spa, Palette.statusWarning, uiString(R.string.tuup_aj_stress),
                if (level == null) uiString(R.string.tuup_aj_stress_none) else if (level < 1) uiString(R.string.tuup_aj_stress_low) else if (level < 2) uiString(R.string.tuup_aj_stress_mid) else uiString(R.string.tuup_aj_stress_high),
                uiString(R.string.tuup_aj_stress_note),
            ) { go(Destination.Stress.route) }
        },
        { m ->
            FeatureCard(
                m, TuupIcons.Breath, Palette.metricCyan, uiString(R.string.tuup_aj_breathe), uiString(R.string.tuup_aj_breathe_calm),
                uiString(R.string.tuup_aj_breathe_note),
            ) { go(Destination.Breathe.route) }
        },
    )
    features.chunked(2).forEach { pair ->
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) { pair.forEach { it(Modifier.weight(1f).fillMaxHeight()) } }
    }
    SetGroup(null, {
        SetRow(uiString(SettingsPage.TOOLS.titleRes), uiString(R.string.tuup_aj_tools_note), icon = Icons.Outlined.GridView) { open(SettingsPage.TOOLS) }
    })

    SetSection(R.string.tuup_aj_sec_you)
    val alarmOn by vm.smartAlarmEnabled.collectAsStateWithLifecycle()
    val alarmAt by vm.smartAlarmMinutes.collectAsStateWithLifecycle()
    val profile = remember { ProfileStore.from(context) }
    val imperial = UnitPrefs.system(context) == UnitSystem.IMPERIAL
    val weight = if (imperial) "${UnitFormatter.kgToPounds(profile.weightKg).roundToInt()} lb" else "${profile.weightKg.roundToInt()} kg"
    val on = alertsOn(vm)
    SetGroup(
        null,
        { SetRow(uiString(SettingsPage.PROFILE.titleRes), value = uiString(R.string.tuup_aj_profile_sum, profile.age, weight), icon = Icons.Outlined.Person, tint = Palette.restColor) { open(SettingsPage.PROFILE) } },
        { SetRow(uiString(SettingsPage.TRAIN.titleRes), value = uiString(if (TrainTab.on) R.string.tuup_on else R.string.tuup_off), icon = Icons.Outlined.FitnessCenter, tint = TrainColors.main) { open(SettingsPage.TRAIN) } },
        { SetRow(uiString(SettingsPage.ALARM.titleRes), value = if (alarmOn) minutesClock(alarmAt) else uiString(R.string.tuup_off), icon = Icons.Outlined.Alarm, tint = Palette.chargeColor) { open(SettingsPage.ALARM) } },
        { SetRow(uiString(SettingsPage.ALERTS.titleRes), value = uiString(R.string.tuup_aj_alerts_on, on), icon = Icons.Outlined.Notifications, tint = Palette.effortColor) { open(SettingsPage.ALERTS) } },
        { SetRow(uiString(SettingsPage.PERSONAL.titleRes), value = uiString(R.string.tuup_aj_personal_sum), icon = Icons.Outlined.Palette, tint = Palette.sleepREM) { open(SettingsPage.PERSONAL) } },
    )
    SetGroup(
        null,
        { SetRow(uiString(R.string.tuup_le_title), value = uiString(R.string.tuup_aj_learn_sum), icon = Icons.Outlined.School, tint = Palette.statusWarning) { go("${Destination.More.route}/learn") } },
        {
            val auto = BackupSyncPrefs.autoEnabled(context) && BackupSyncPrefs.treeUri(context) != null
            SetRow(uiString(SettingsPage.DATA.titleRes), value = if (auto) uiString(R.string.tuup_aj_data_auto) else uiString(R.string.tuup_aj_data_none), valueColor = if (auto) Palette.textSecondary else Palette.statusWarning, icon = Icons.Outlined.CloudUpload, tint = Palette.metricCyan) { open(SettingsPage.DATA) }
        },
        { SetRow(uiString(SettingsPage.ABOUT.titleRes), icon = Icons.Outlined.Info) { open(SettingsPage.ABOUT) } },
        { SetRow(uiString(SettingsPage.ADVANCED.titleRes), icon = Icons.Outlined.Build) { open(SettingsPage.ADVANCED) } },
    )
}

/** "Today", "Yesterday" or the date. */
internal fun dayWord(day: LocalDate): String = when (day) {
    LocalDate.now() -> uiString(R.string.tuup_aj_today)
    LocalDate.now().minusDays(1) -> uiString(R.string.tuup_aj_yesterday)
    else -> dayAndMonth(day)
}

@Composable
private fun FeatureCard(modifier: Modifier, icon: ImageVector, tint: Color, title: String, value: String, note: String, onClick: () -> Unit) {
    TapCard(onClick, modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TileIcon(icon, tint, size = 30.dp)
            Text(title, style = NoopType.subhead, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(value, style = NoopType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        Text(note, style = NoopType.footnote, color = Palette.textSecondary, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ToolsPage(go: (String) -> Unit) {
    fun tool(icon: ImageVector, tint: Color, title: String, sub: String, to: Destination): @Composable () -> Unit =
        { SetRow(title, sub, icon = icon, tint = tint) { go(to.route) } }
    val grey = Palette.textSecondary
    SetGroup(
        R.string.tuup_aj_t_numbers,
        tool(Icons.AutoMirrored.Outlined.ShowChart, Palette.chargeColor, uiString(R.string.tuup_aj_t_explore), uiString(R.string.tuup_aj_t_explore_n), Destination.Explore),
        tool(Icons.AutoMirrored.Outlined.CompareArrows, Palette.restColor, uiString(R.string.tuup_aj_t_compare), uiString(R.string.tuup_aj_t_compare_n), Destination.Compare),
        tool(TuupIcons.Pulse, Palette.metricRose, uiString(R.string.tuup_aj_t_vitals), uiString(R.string.tuup_aj_t_vitals_n), Destination.VitalSigns),
        tool(Icons.Outlined.Hub, grey, uiString(R.string.tuup_aj_t_fused), uiString(R.string.tuup_aj_t_fused_n), Destination.FusedRecord),
    )
    SetGroup(
        R.string.tuup_aj_t_log,
        tool(TuupIcons.Drop, Palette.metricCyan, uiString(R.string.tuup_aj_t_water), uiString(R.string.tuup_aj_t_water_n), Destination.Hydration),
        tool(Icons.Outlined.Science, Palette.statusWarning, uiString(R.string.tuup_aj_t_lab), uiString(R.string.tuup_aj_t_lab_n), Destination.LabBook),
    )
    SetGroup(
        R.string.tuup_aj_t_train,
        tool(Icons.Outlined.Timer, Palette.effortColor, uiString(R.string.tuup_aj_t_intervals), uiString(R.string.tuup_aj_t_intervals_n), Destination.Intervals),
        tool(TuupIcons.Pulse, Palette.sleepREM, uiString(R.string.tuup_aj_t_rhythm), uiString(R.string.tuup_aj_t_rhythm_n), Destination.Rhythm),
        if (!BottomBarStyleStore.coachEnabled) null
        else tool(Icons.Outlined.ChatBubbleOutline, Palette.chargeColor, uiString(R.string.tuup_aj_t_coach), uiString(R.string.tuup_aj_t_coach_n), Destination.Coach),
    )
    SetGroup(
        R.string.tuup_aj_t_look,
        tool(TuupIcons.Strap, grey, uiString(R.string.tuup_aj_t_limits), uiString(R.string.tuup_aj_t_limits_n), Destination.NoopLimitations),
        tool(Icons.Outlined.PhoneIphone, grey, uiString(R.string.tuup_aj_t_apple), uiString(R.string.tuup_aj_t_apple_n), Destination.AppleHealth),
    )
}

/** The strap at a glance: its picture, its charge and when it last sent data. */
@Composable
private fun StrapSummaryCard(live: LiveState, onClick: () -> Unit) {
    val charging = live.connected && live.charging == true
    val pct = live.batteryPct.takeIf { live.connected }
    TapCard(onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StrapPicture(Modifier.width(84.dp), charging = charging)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(uiString(R.string.tuup_strap), style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                    if (pct != null) Text("${pct.roundToInt()}%", style = NoopType.number(24f), color = Palette.textPrimary)
                }
                if (pct != null) BatteryCapsule(pct, charging, Modifier.height(14.dp))
                val ago = live.lastSyncAt?.let { agoText((System.currentTimeMillis() / 1000 - it).coerceAtLeast(0)) }
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = if (live.connected) Palette.chargeColor else Palette.textSecondary)) { append(strapState(live)) }
                        if (ago != null) append(uiString(R.string.tuup_aj_ago, ago))
                    },
                    style = NoopType.footnote, color = Palette.textSecondary,
                )
            }
        }
    }
}

internal fun strapState(live: LiveState): String = when {
    live.connected && live.charging == true -> uiString(R.string.apple_strap_charging)
    live.connected -> uiString(R.string.tuup_connected)
    live.scanning -> uiString(R.string.tuup_aj_scanning)
    // Between visits the strap is let go on purpose; "disconnected" would read as something broken.
    else -> uiString(R.string.tuup_aj_resting)
}

/** "2 min", "3 h", "2 d": short enough to sit beside another figure. */
internal fun agoText(seconds: Long): String = when {
    seconds < 3_600 -> "${(seconds / 60).coerceAtLeast(1)} min"
    seconds < 86_400 -> "${seconds / 3_600} h"
    else -> "${seconds / 86_400} d"
}

/** How long the charge lasts, from the readings the strap has banked. Null while charging or too soon to say. */
@Composable
internal fun rememberBatteryLeft(vm: AppViewModel, live: LiveState): String? {
    val context = LocalContext.current
    val whoop5 = live.whoop5Detected
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(live.connected, live.batteryPct, whoop5, live.charging) {
        text = if (!live.connected || live.charging == true) null else runCatching {
            val now = System.currentTimeMillis() / 1000
            val samples = vm.repo.batterySamples(vm.activeStrapId, now - 14L * 86_400, now, limit = 2_000).mapNotNull { s -> s.soc?.let { s.ts to it } }
            val hours = BatteryEstimator.estimate(samples, if (whoop5) BatteryEstimator.ratedLifeHoursWhoop5 else BatteryEstimator.ratedLifeHoursWhoop4)?.hoursRemaining
            when {
                hours == null || !hours.isFinite() || hours <= 0 -> null
                hours < 48 -> context.resources.getQuantityString(R.plurals.today_strap_hours_left, hours.roundToInt(), hours.roundToInt())
                else -> (hours / 24).roundToInt().let { context.resources.getQuantityString(R.plurals.today_strap_days_left, it, it) }
            }
        }.getOrNull()
    }
    return text
}

@Composable
internal fun AvatarButton(onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)) { ProfileAvatar(size = 34.dp) }
}

@Composable
internal fun BackButton(onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowLeft, uiString(R.string.l10n_onboarding_screen_back_b52b36b7),
            tint = Palette.textPrimary, modifier = Modifier.size(24.dp),
        )
    }
}
