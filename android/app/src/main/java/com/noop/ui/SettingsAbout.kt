package com.noop.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.BuildConfig
import com.noop.R
import com.noop.analytics.Baselines
import com.noop.analytics.DayCycleMode
import com.noop.analytics.ShadowPass
import com.noop.ble.PuffinExperiment
import com.noop.ble.SyncMode
import com.noop.ingest.RawSensorExport
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// About the app, help, and what only the curious need.

/** A page of its own over everything, as the older screens expect. */
@Composable
internal fun FullPage(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Palette.surfaceBase) { content() }
    }

@Composable
internal fun AboutPage(vm: AppViewModel, open: (SettingsPage) -> Unit, unread: Int, onOpenUpdates: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf<String?>(null) }
    val close = { reading = null }
    when (reading) {
        "news" -> FullPage(close) { WhatsNewSheet(onClose = close) }
        "scores" -> FullPage(close) { ScoringGuideScreen(onClose = close) }
        "how" -> FullPage(close) { HowNoopWorksScreen(onClose = close) }
        "straps" -> FullPage(close) { WhoopModelComparisonScreen(onClose = close) }
    }
    SetCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIconImage(NoopPrefs.appIcon(context), Modifier.size(72.dp))
            Text("Tup", style = NoopType.title1, color = Palette.textPrimary)
            Note(uiString(R.string.tuup_aj_ab_version, BuildConfig.VERSION_NAME.substringBefore('-')))
        }
    }
    SetGroup(
        null,
        { SetRow(uiString(R.string.tuup_aj_ab_news)) { reading = "news" } },
        { SetRow(uiString(R.string.tuup_aj_ab_inbox), value = if (unread > 0) uiString(R.string.tuup_aj_ab_unread, unread) else null, valueColor = Palette.chargeColor, onClick = onOpenUpdates) },
        { SetRow(uiString(R.string.tuup_aj_ab_scores)) { reading = "scores" } },
        { SetRow(uiString(R.string.tuup_aj_ab_how), uiString(R.string.tuup_aj_ab_how_n)) { reading = "how" } },
        { SetRow(uiString(R.string.tuup_aj_ab_straps), uiString(R.string.tuup_aj_ab_straps_n)) { reading = "straps" } },
        { SetRow(uiString(SettingsPage.CREDITS.titleRes)) { open(SettingsPage.CREDITS) } },
    )
    var sending by remember { mutableStateOf(false) }
    var again by remember { mutableStateOf(false) }
    if (again) AskDialog(
        uiString(R.string.tuup_aj_ab_again),
        uiString(R.string.tuup_aj_ab_again_ask),
        uiString(R.string.tuup_aj_ab_again_ok), onDismiss = { again = false },
    ) {
        again = false
        val edit = NoopPrefs.of(context).edit()
        Baselines.recalibrateRecoveryBaselines(edit, System.currentTimeMillis() / 1000L)
        edit.apply()
        vm.syncNow()
        Toast.makeText(context, uiString(R.string.tuup_aj_ab_again_done), Toast.LENGTH_LONG).show()
    }
    SetGroup(
        R.string.tuup_aj_ab_wrong,
        {
            SetRow(uiString(R.string.tuup_aj_ab_log), uiString(R.string.tuup_aj_ab_log_n), value = if (sending) "…" else null) {
                if (!sending) { sending = true; scope.launch { try { LogExport.shareStrapLog(context, vm.ble.exportLogText()) } finally { sending = false } } }
            }
        },
        {
            SetRow(uiString(R.string.tuup_aj_ab_table), uiString(R.string.tuup_aj_ab_table_n)) {
                scope.launch {
                    val text = withContext(Dispatchers.IO) { ShadowPass.table(vm.repo, vm.activeStrapId, LocalDate.now().toString()) }
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Tup", text))
                    Toast.makeText(context, uiString(R.string.tuup_compare_copied), Toast.LENGTH_SHORT).show()
                }
            }
        },
        { SetRow(uiString(R.string.tuup_aj_ab_again), uiString(R.string.tuup_aj_ab_again_n)) { again = true } },
    )
    SetNote(uiString(R.string.tuup_aj_ab_medical))
}

@Composable
internal fun CreditsPage() = SetCard {
    Text(uiString(R.string.tuup_credits_title), style = NoopType.headline, color = Palette.textPrimary)
    val lines = listOf(
        uiString(R.string.tuup_credits_body), "Required Notice: Copyright 2026 NoopApp", "PolyForm Noncommercial 1.0.0 \u00b7 polyformproject.org/licenses/noncommercial/1.0.0",
        "Exercise data by RepDB (repdb.co)", "Body drawing \u00b7 Copyright (c) 2022 ELABBASSI Hicham \u00b7 MIT License",
        "Figtree \u00b7 SIL Open Font License 1.1", uiString(R.string.tuup_not_whoop),
    )
    lines.forEach { Text(it, style = NoopType.subhead, color = Palette.textSecondary) }
    SettingsAttributionRow(repo = "my-whoop", note = "WHOOP 4.0 protocol")
    SettingsAttributionRow(repo = "goose", note = "WHOOP 5.0 protocol")
}

@Composable
internal fun AdvancedPage(vm: AppViewModel, open: (SettingsPage) -> Unit, go: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    SetNote(uiString(R.string.tuup_aj_ad_note))
    val naps by vm.napDetectionEnabled.collectAsStateWithLifecycle()
    var sync by remember { mutableStateOf(NoopPrefs.syncMode(context)) }
    SetGroup(
        R.string.tuup_aj_ad_collect,
        { PrefSwitch(uiString(R.string.tuup_aj_ad_find), uiString(R.string.tuup_aj_ad_find_n), NoopPrefs::autoDetectWorkouts, NoopPrefs::setAutoDetectWorkouts) },
        { SetSwitch(uiString(R.string.tuup_aj_ad_naps), uiString(R.string.tuup_aj_ad_naps_n), naps) { vm.setNapDetectionEnabled(it) } },
        { PrefSwitch(uiString(R.string.tuup_aj_ad_fast), uiString(R.string.tuup_aj_ad_fast_n), NoopPrefs::fastHistorySync) { _, on -> vm.setFastHistorySync(on) } },
        {
            SetChoice(
                uiString(R.string.tuup_aj_ad_sync), uiString(R.string.tuup_aj_ad_sync_n), listOf(SyncMode.AUTO, SyncMode.ON_OPEN), sync,
                { if (it == SyncMode.AUTO) uiString(R.string.tuup_aj_ad_sync_auto) else uiString(R.string.tuup_aj_ad_sync_open) },
            ) { sync = it; vm.setSyncMode(it) }
        },
        { PrefSwitch(uiString(R.string.tuup_aj_ad_screen), null, { NoopPrefs.of(it).getBoolean("workoutKeepScreenOn", false) }) { c, on -> NoopPrefs.of(c).edit().putBoolean("workoutKeepScreenOn", on).apply() } },
    )
    var scale by remember { mutableStateOf(UnitPrefs.effortScale(context)) }
    var window by remember { mutableStateOf(UnitPrefs.hrvWindow(context)) }
    var day by remember { mutableStateOf(NoopPrefs.dayCycleMode(context)) }
    SetGroup(
        R.string.tuup_aj_ad_math,
        { SetChoice(uiString(R.string.tuup_aj_ad_scale), null, listOf(EffortScale.WHOOP, EffortScale.HUNDRED), scale, { if (it == EffortScale.WHOOP) uiString(R.string.tuup_aj_ad_21) else uiString(R.string.tuup_aj_ad_100) }) { scale = it; UnitPrefs.setEffortScale(context, it) } },
        {
            SetChoice(
                uiString(R.string.tuup_aj_ad_hrv), uiString(R.string.tuup_aj_ad_hrv_n), listOf(HrvWindow.WHOLE_NIGHT, HrvWindow.DEEP_SLEEP), window,
                { if (it == HrvWindow.WHOLE_NIGHT) uiString(R.string.tuup_aj_ad_night) else uiString(R.string.tuup_aj_ad_deep) },
            ) {
                window = it
                UnitPrefs.setHrvWindow(context, it)
                // Nights already scored are scored again over the new window.
                NoopPrefs.setAnalyzeWatermark(context, "")
                vm.syncNow()
            }
        },
        { SetChoice(uiString(R.string.tuup_aj_ad_day), null, listOf(DayCycleMode.MIDNIGHT, DayCycleMode.SLEEP_ONSET), day, { if (it == DayCycleMode.MIDNIGHT) uiString(R.string.tuup_aj_ad_midnight) else uiString(R.string.tuup_aj_ad_asleep) }) { day = it; vm.setDayCycleMode(it) } },
    )
    SetGroup(
        R.string.tuup_aj_ad_tech,
        { SetRow(uiString(SettingsPage.EXPERIMENTS.titleRes), uiString(R.string.tuup_aj_ad_exp_n)) { open(SettingsPage.EXPERIMENTS) } },
        { SetRow(uiString(SettingsPage.WHOOP5.titleRes), uiString(R.string.tuup_aj_ad_w5_n)) { open(SettingsPage.WHOOP5) } },
        { SetRow(uiString(R.string.tuup_aj_ad_tests), uiString(R.string.tuup_aj_ad_tests_n)) { go(Destination.TestCentre.route) } },
        { SetRow(uiString(R.string.tuup_aj_ad_raw), uiString(R.string.tuup_aj_ad_raw_n)) { scope.launch { RawSensorExport.export(context, vm.repo, vm.activeStrapId) } } },
        { SetRow(uiString(R.string.tuup_aj_ad_push), uiString(R.string.tuup_aj_ad_push_n)) { go(Destination.SelfHostedPush.route) } },
    )
}

@Composable
internal fun ExperimentsPage(vm: AppViewModel) {
    val lab = PuffinExperiment.from(LocalContext.current)
    SetNote(uiString(R.string.tuup_aj_ex_note))
    SetGroup(
        null,
        { PrefSwitch(uiString(R.string.tuup_aj_ex_live), uiString(R.string.tuup_aj_ex_live_n), LiveSessionPrefs::enabled, LiveSessionPrefs::setEnabled) },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_curve), uiString(R.string.tuup_aj_ex_curve_n), NoopPrefs::banisterEffort) { _, on -> vm.setBanisterEffort(on) } },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_stages), uiString(R.string.tuup_aj_ex_stages_n), { lab.experimentalSleepV2 }) { _, on -> lab.experimentalSleepV2 = on } },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_wake), uiString(R.string.tuup_aj_ex_wake_n), { lab.motionAwareWake }) { _, on -> lab.motionAwareWake = on } },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_stress), uiString(R.string.tuup_aj_ex_stress_n), NoopPrefs::stressPersonalBaseline, NoopPrefs::setStressPersonalBaseline) },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_oxygen), uiString(R.string.tuup_aj_ex_oxygen_n), NoopPrefs::spo2CandidateDisplay) { _, on -> vm.setSpo2CandidateDisplay(on) } },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_link), uiString(R.string.tuup_aj_ex_link_n), NoopPrefs::fastLinkPhy) { _, on -> vm.setFastLinkPhy(on) } },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_coach), uiString(R.string.tuup_aj_ex_coach_n), NoopPrefs::coachSignals, NoopPrefs::setCoachSignals) },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_rhythm), uiString(R.string.tuup_aj_ex_rhythm_n), RhythmConsent::isEnabled) { c, on -> NoopPrefs.of(c).edit().putBoolean(RhythmConsent.KEY_ENABLED, on).apply() } },
        { PrefSwitch(uiString(R.string.tuup_aj_ex_water), uiString(R.string.tuup_aj_ex_water_n), NoopPrefs::hydrationTracking, NoopPrefs::setHydrationTracking) },
    )
}
