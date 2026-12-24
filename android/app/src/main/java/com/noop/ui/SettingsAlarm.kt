package com.noop.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.notif.WristPrefs
import com.noop.alarm.WakePlan
import com.noop.ble.LiveState
import java.time.DayOfWeek
import java.util.Locale

// The alarm, and everything the phone and the strap may tell.

@Composable
internal fun AlarmPage(vm: AppViewModel, live: LiveState, open: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val on by vm.smartAlarmEnabled.collectAsStateWithLifecycle()
    val at by vm.smartAlarmMinutes.collectAsStateWithLifecycle()
    val days by vm.smartAlarmWeekdays.collectAsStateWithLifecycle()
    val own by vm.smartAlarmDayOverrides.collectAsStateWithLifecycle()
    val phone by vm.alarmPhoneToo.collectAsStateWithLifecycle()
    val light by vm.alarmLightSleep.collectAsStateWithLifecycle()
    val evening by vm.windDownEnabled.collectAsStateWithLifecycle()
    var exact by remember { mutableStateOf(vm.canScheduleExactAlarms()) }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME && vm.canScheduleExactAlarms() != exact) { exact = vm.canScheduleExactAlarms(); vm.applyAlarm() }
        }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    var picking by remember { mutableStateOf(false) }
    if (picking) TimeDialog(uiString(R.string.tuup_aj_al_time), at, { picking = false; vm.setSmartAlarmMinutes(it) }) { picking = false }
    SetCard {
        SetSwitch(uiString(R.string.tuup_aj_al_wake), uiString(R.string.tuup_aj_al_wake_n), on) { vm.setSmartAlarmEnabled(it) }
        Text(
            minutesClock(at), style = NoopType.number(68f), color = if (on) Palette.textPrimary else Palette.textTertiary, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { picking = true }
                .semantics { contentDescription = uiString(R.string.tuup_aj_al_change, minutesClock(at)) },
        )
        AlarmWeekdayPicker(days) { vm.setSmartAlarmWeekdays(toggledSmartAlarmWeekday(it, days)) }
        val minute by rememberMinute()
        val next = remember(on, at, days, own, minute) { WakePlan.next(context) }
        if (next != null) Text(untilText(next), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
    if (on && phone && !exact) SetGroup(null, {
        SetRow(
            uiString(R.string.tuup_aj_al_exact), uiString(R.string.tuup_aj_al_exact_n),
            value = uiString(R.string.tuup_aj_s_allow), valueColor = Palette.statusWarning, icon = TuupIcons.Warn, tint = Palette.statusWarning,
        ) { requestExactAlarmAccess(context) }
    })
    if (on && !live.connected) SetNote(uiString(R.string.tuup_aj_al_sync))
    SetGroup(null, {
        SetSwitch(uiString(R.string.tuup_aj_al_light), uiString(R.string.tuup_aj_al_light_n), light, enabled = on) { vm.setAlarmLightSleep(it) }
    })
    SetGroup(
        null,
        { SetSwitch(uiString(R.string.tuup_aj_al_phone), uiString(R.string.tuup_aj_al_phone_n), phone, enabled = on) { vm.setAlarmPhoneToo(it) } },
        { SetRow(uiString(SettingsPage.ALARM_DAYS.titleRes), value = if (own.isEmpty()) uiString(R.string.tuup_aj_no) else uiString(R.string.tuup_aj_al_days_n, own.size)) { open(SettingsPage.ALARM_DAYS) } },
    )
    SetGroup(null, { SetSwitch(uiString(R.string.tuup_aj_al_bed), uiString(R.string.tuup_aj_al_bed_n), evening) { vm.setWindDownEnabled(it) } })
    if (live.whoop5Detected) SetNote(uiString(R.string.tuup_aj_al_five))
}

/** "Rings in 7 h 20 min". */
private fun untilText(epochSec: Long): String {
    val min = ((epochSec * 1000L - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1)
    val text = when {
        min < 60 -> "$min min"
        min < 1_440 -> "${min / 60} h" + if (min % 60 > 0) " ${min % 60} min" else ""
        else -> uiString(R.string.tuup_aj_al_in_days, min / 1_440, min % 1_440 / 60)
    }
    return uiString(R.string.tuup_aj_al_in, text)
}

/** Seven days, each with the common time until it gets its own. */
@Composable
internal fun AlarmDaysPage(vm: AppViewModel) {
    val at by vm.smartAlarmMinutes.collectAsStateWithLifecycle()
    val days by vm.smartAlarmWeekdays.collectAsStateWithLifecycle()
    val own by vm.smartAlarmDayOverrides.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<Int?>(null) }
    picking?.let { d -> TimeDialog(smartAlarmWeekdayName(d), own[d] ?: at, { picking = null; vm.setSmartAlarmDayOverride(d, it.takeIf { m -> m != at }) }) { picking = null } }
    SetNote(uiString(R.string.tuup_aj_al_days_note, minutesClock(at)))
    SetGroup(null, *SMART_ALARM_WEEKDAY_ORDER.map<Int, @Composable () -> Unit> { d ->
        {
            val rings = smartAlarmWeekdayIsSelected(d, days)
            SetRow(
                smartAlarmWeekdayName(d), value = if (rings) minutesClock(own[d] ?: at) else uiString(R.string.tuup_aj_al_silent),
                valueColor = if (rings && own[d] != null) Palette.accent else Palette.textSecondary, onClick = if (rings) ({ picking = d }) else null,
            )
        }
    }.toTypedArray())
    if (own.isNotEmpty()) NoopButton(uiString(R.string.tuup_aj_al_same), kind = NoopButtonKind.Secondary, fullWidth = true) { own.keys.toList().forEach { vm.setSmartAlarmDayOverride(it, null) } }
}

// Calendar's day numbers, Monday first.
internal val SMART_ALARM_WEEKDAY_ORDER = listOf(2, 3, 4, 5, 6, 7, 1)

/** An empty set means every day. */
internal fun smartAlarmWeekdayIsSelected(dow: Int, days: Set<Int>): Boolean = days.isEmpty() || dow in days

/** Turns one day on or off. All seven, and none, are both kept as the empty set: every day. */
internal fun toggledSmartAlarmWeekday(dow: Int, days: Set<Int>): Set<Int> {
    val full = SMART_ALARM_WEEKDAY_ORDER.toSet()
    val next = (days.ifEmpty { full }).let { if (dow in it) it - dow else it + dow }
    return if (next == full) emptySet() else next
}

internal fun smartAlarmWeekdayName(dow: Int): String =
    DayOfWeek.of((dow + 5) % 7 + 1).getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()).replaceFirstChar { it.uppercase() }

@Composable
internal fun AlarmWeekdayPicker(selected: Set<Int>, onToggle: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        SMART_ALARM_WEEKDAY_ORDER.forEach { d ->
            val on = smartAlarmWeekdayIsSelected(d, selected)
            val name = smartAlarmWeekdayName(d)
            Box(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).background(if (on) (if (Palette.isBlack) Palette.accent else Palette.chargeColor) else Palette.surfaceInset)
                    .toggleable(on, role = Role.Switch) { onToggle(d) }.semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) { Text(name.take(1), style = NoopType.headline, color = if (on) Color(0xFF0B0C0F) else Palette.textSecondary) }
        }
    }
}

/** Android gives this permission only on its own page; there is no window to ask. */
internal fun requestExactAlarmAccess(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val page = Uri.parse("package:${context.packageName}")
    runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

/** How many of the notices are on, for the list outside. */
internal fun alertsOn(vm: AppViewModel): Int {
    val c = vm.getApplication<android.app.Application>()
    return listOf(
        NoopPrefs.morningReportEnabled(c), NoopPrefs.postWorkoutReportEnabled(c), NoopPrefs.strainTargetEnabled(c), NoopPrefs.illnessWatch(c), NoopPrefs.batteryAlerts(c),
        InactivityPrefs.enabled(c), HapticPrefs.enabled(c, HapticPrefs.WORKOUT), BiofeedbackPrefs.autoNudge(c), NoopPrefs.journalReminderEnabled(c),
    ).count { it }
}

/** A switch over a stored choice. */
@Composable
internal fun PrefSwitch(title: String, sub: String?, read: (Context) -> Boolean, write: (Context, Boolean) -> Unit) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(read(context)) }
    SetSwitch(title, sub, on) { on = it; write(context, it) }
}

@Composable
internal fun AlertsPage(vm: AppViewModel, open: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) allowed = NotificationManagerCompat.from(context).areNotificationsEnabled() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    if (!allowed) SetGroup(null, {
        SetRow(
            uiString(R.string.tuup_aj_av_off), uiString(R.string.tuup_aj_av_off_n), value = uiString(R.string.tuup_aj_s_allow), valueColor = Palette.statusWarning,
            icon = TuupIcons.Warn, tint = Palette.statusWarning,
        ) { runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) } }
    })
    SetGroup(
        R.string.tuup_aj_av_phone,
        { PrefSwitch(uiString(R.string.tuup_aj_av_morning), uiString(R.string.tuup_aj_av_morning_n), NoopPrefs::morningReportEnabled, NoopPrefs::setMorningReportEnabled) },
        {
            PrefSwitch(uiString(R.string.tuup_aj_av_workout), uiString(R.string.tuup_aj_av_workout_n), NoopPrefs::postWorkoutReportEnabled) { c, on ->
                // Workouts from before are not news.
                if (on) vm.seedWorkoutReportFrontier()
                NoopPrefs.setPostWorkoutReportEnabled(c, on)
            }
        },
        { PrefSwitch(uiString(R.string.tuup_aj_av_goal), uiString(R.string.tuup_aj_av_goal_n), NoopPrefs::strainTargetEnabled, NoopPrefs::setStrainTargetEnabled) },
        { PrefSwitch(uiString(R.string.tuup_aj_a_ill), uiString(R.string.tuup_aj_av_ill_n), NoopPrefs::illnessWatch) { _, on -> vm.setIllnessWatchEnabled(on) } },
        {
            PrefSwitch(uiString(R.string.tuup_aj_av_batt), uiString(R.string.tuup_aj_av_batt_n), NoopPrefs::batteryAlerts) { _, on ->
                vm.setBatteryAlertsEnabled(on)
                vm.setPredictiveBatteryAlertsEnabled(on)
            }
        },
    )
    SetGroup(
        R.string.tuup_aj_av_strap,
        {
            SetRow(
                uiString(R.string.tuup_wr_title), uiString(R.string.tuup_wr_row_n),
                value = uiString(if (WristPrefs.any(context)) R.string.tuup_wr_on else R.string.tuup_wr_off),
            ) { open(SettingsPage.WRIST) }
        },
        {
            PrefSwitch(
                uiString(SettingsPage.SITTING.titleRes), uiString(R.string.tuup_aj_av_sit_n, InactivityPrefs.thresholdMinutes(context)),
                InactivityPrefs::enabled,
            ) { c, on -> InactivityPrefs.setBool(c, InactivityPrefs.ENABLED, on) }
        },
        { SetRow(uiString(R.string.tuup_aj_av_sit_more), value = if (InactivityPrefs.activeHoursEnabled(context)) "${minutesClock(InactivityPrefs.activeStartMinutes(context))} \u2013 ${minutesClock(InactivityPrefs.activeEndMinutes(context))}" else uiString(R.string.tuup_aj_av_all_day)) { open(SettingsPage.SITTING) } },
        {
            PrefSwitch(uiString(R.string.tuup_aj_av_train), uiString(R.string.tuup_aj_av_train_n), { HapticPrefs.enabled(it, HapticPrefs.WORKOUT) }) { c, on ->
                HapticPrefs.setEnabled(c, HapticPrefs.WORKOUT, on)
                HapticPrefs.setEnabled(c, HapticPrefs.LIVE_SESSION, on)
                vm.setZoneCoaching(on)
                vm.setZoneCoachRecovery(on)
            }
        },
        {
            PrefSwitch(uiString(R.string.tuup_aj_av_stress), uiString(R.string.tuup_aj_av_stress_n), BiofeedbackPrefs::autoNudge) { c, on ->
                BiofeedbackPrefs.setCheckInEnabled(c, on)
                BiofeedbackPrefs.setAutoNudge(c, on)
            }
        },
        { PrefSwitch(uiString(R.string.tuup_aj_av_breath), uiString(R.string.tuup_aj_av_breath_n), { HapticPrefs.enabled(it, HapticPrefs.BREATHING) }) { c, on -> HapticPrefs.setEnabled(c, HapticPrefs.BREATHING, on) } },
        { PrefSwitch(uiString(R.string.tuup_aj_av_inter), uiString(R.string.tuup_aj_av_inter_n), { HapticPrefs.enabled(it, HapticPrefs.INTERVALS) }) { c, on -> HapticPrefs.setEnabled(c, HapticPrefs.INTERVALS, on) } },
    )
    SetGroup(R.string.tuup_aj_av_open, {
        PrefSwitch(uiString(R.string.tuup_aj_av_ask), uiString(R.string.tuup_aj_av_ask_n), NoopPrefs::journalReminderEnabled, NoopPrefs::setJournalReminderEnabled)
    })
}

@Composable
internal fun SittingPage() {
    val context = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    fun set(key: String, v: Int) { InactivityPrefs.setInt(context, key, v); rev++ }
    rev.let { }
    @Composable
    fun step(title: String, sub: String?, key: String, now: Int, by: Int, range: IntRange, unit: String?) = SetRow(title, sub, trailing = {
        StepperField("$now", "$title, $now", unit, onMinus = { set(key, (now - by).coerceIn(range)) }, onPlus = { set(key, (now + by).coerceIn(range)) })
    })
    val hours = InactivityPrefs.activeHoursEnabled(context)
    SetGroup(
        null,
        { step(uiString(R.string.tuup_aj_sit_after), uiString(R.string.tuup_aj_sit_after_n), InactivityPrefs.THRESHOLD_MIN, InactivityPrefs.thresholdMinutes(context), 15, 15..120, "min") },
        { step(uiString(R.string.tuup_aj_sit_again), uiString(R.string.tuup_aj_sit_again_n), InactivityPrefs.RENUDGE_MIN, InactivityPrefs.reNudgeMinutes(context), 15, 15..120, "min") },
        { step(uiString(R.string.tuup_aj_sit_buzz), null, InactivityPrefs.BUZZ_LOOPS, InactivityPrefs.buzzLoops(context), 1, 1..4, null) },
    )
    SetGroup(
        null,
        { SetSwitch(uiString(R.string.tuup_aj_sit_hours), null, hours) { InactivityPrefs.setBool(context, InactivityPrefs.ACTIVE_HOURS_ENABLED, it); rev++ } },
        if (!hours) null else { { val t = uiString(R.string.tuup_aj_sit_from); SetRow(t, trailing = { TimeChip(InactivityPrefs.activeStartMinutes(context), t) { set(InactivityPrefs.ACTIVE_START_MIN, it) } }) } },
        if (!hours) null else { { val t = uiString(R.string.tuup_aj_sit_to); SetRow(t, trailing = { TimeChip(InactivityPrefs.activeEndMinutes(context), t) { set(InactivityPrefs.ACTIVE_END_MIN, it) } }) } },
    )
}
