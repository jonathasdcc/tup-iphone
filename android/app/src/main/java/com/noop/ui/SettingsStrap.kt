package com.noop.ui

import com.noop.analytics.ProfileWeightSync
import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.ble.BackgroundHealth
import com.noop.ble.LiveState
import com.noop.ble.SyncMode
import com.noop.ble.WhoopModel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The strap, and the person wearing it.

@Composable
internal fun StrapPage(vm: AppViewModel, live: LiveState, go: (String) -> Unit) {
    val context = LocalContext.current
    val charging = live.connected && live.charging == true
    val pct = live.batteryPct.takeIf { live.connected }
    val scan = rememberRequestScan { vm.connect() }
    val left = rememberBatteryLeft(vm, live)
    SetCard {
        StrapPicture(Modifier.align(Alignment.CenterHorizontally).width(204.dp), charging = charging)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (live.whoop5Detected) "WHOOP 5.0" else "WHOOP 4.0", style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
            Note(strapState(live), color = if (live.connected) Palette.chargeColor else Palette.textSecondary)
        }
        if (pct != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BatteryCapsule(pct, charging, Modifier.weight(1f))
                Text("${pct.roundToInt()}%", style = NoopType.number(20f), color = Palette.textPrimary)
            }
            if (left != null) Note(left)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NoopButton(
                if (live.scanning) uiString(R.string.tuup_aj_s_scanning) else if (live.connected) uiString(R.string.tuup_aj_s_rescan) else uiString(R.string.tuup_aj_s_connect),
                enabled = !live.scanning, modifier = Modifier.weight(1f), onClick = scan,
            )
            NoopButton(uiString(R.string.tuup_aj_s_disconnect), kind = NoopButtonKind.Secondary, enabled = live.connected || live.bonded, modifier = Modifier.weight(1f)) { vm.disconnect() }
        }
    }
    StrapNow(vm, live)

    var naming by remember { mutableStateOf(false) }
    if (naming) NameDialog(vm, live) { naming = false }
    val sending by vm.hrBroadcast.collectAsStateWithLifecycle()
    val sendStatus by vm.hrBroadcastStatus.collectAsStateWithLifecycle()
    val readers by vm.hrBroadcastSubscribers.collectAsStateWithLifecycle()
    val send = rememberRequestAdvertise { vm.setHrBroadcast(true) }
    val saving = remember { NoopPrefs.powerSaving(context) }
    SetGroup(
        null,
        if (live.whoop5Detected) null else { {
            SetRow(
                uiString(R.string.tuup_aj_s_name), if (live.bonded) null else uiString(R.string.tuup_aj_s_name_off),
                value = live.advertisingName, onClick = if (live.bonded) ({ naming = true }) else null,
            )
        } },
        { SetRow(uiString(R.string.tuup_aj_s_swap)) { go(Destination.Devices.route) } },
        {
            SetSwitch(
                uiString(R.string.tuup_aj_s_send),
                if (sending) sendStatus?.takeIf { it.isNotBlank() }?.let { localLiteral(it) }
                    ?: (if (readers > 0) uiString(R.string.tuup_aj_s_send_on) else uiString(R.string.tuup_aj_s_send_wait))
                else uiString(R.string.tuup_aj_s_send_n),
                sending,
            ) { if (it) send() else vm.setHrBroadcast(false) }
        },
    )
    SetGroup(null, {
        SetRow(
            uiString(R.string.tuup_aj_s_power), uiString(R.string.tuup_aj_s_power_n),
            value = if (saving) uiString(R.string.tuup_aj_s_saving) else uiString(R.string.tuup_aj_s_not_saving),
        ) { go(Destination.PowerSaving.route) }
    })
    BackgroundAllowance()
}

/** What the strap is doing and what can be asked of it now; without a link, which model to look for and why it may not answer. */
@Composable
private fun StrapNow(vm: AppViewModel, live: LiveState) {
    val linked = live.connected && live.bonded
    SetGroup(
        null,
        {
            val ready = live.bonded && live.historyReady && !live.backfilling
            val chunks = live.syncChunksThisSession.takeIf { live.backfilling && it > 0 }
            SetRow(
                uiString(R.string.tuup_sync), live.lastSyncAt?.let { agoLabel(it) } ?: uiString(R.string.tuup_never),
                value = uiString(if (live.backfilling) R.string.tuup_syncing_now else R.string.tuup_sync_now) + if (chunks != null) " · $chunks" else "",
                valueColor = if (ready) Palette.accent else Palette.textTertiary, chevron = false, onClick = if (ready) ({ vm.syncNow() }) else null,
            )
        },
        {
            SetRow(
                uiString(R.string.tuup_live_buzz), value = uiString(R.string.tuup_buzz),
                valueColor = if (live.bonded) Palette.accent else Palette.textTertiary, chevron = false, onClick = if (live.bonded) ({ vm.buzzStrapOnce() }) else null,
            )
        },
        if (!linked) null else { { SetRow(uiString(R.string.tuup_worn), value = uiString(if (live.worn) R.string.tuup_yes else R.string.tuup_no), chevron = false) } },
    )
    if (linked) return
    val model by vm.selectedModel.collectAsStateWithLifecycle()
    live.statusNote?.let { SetNote(it) }
    SegmentedPillControl(items = WhoopModel.entries.toList(), selection = model, label = { it.displayName }, onSelect = { vm.setSelectedModel(it) })
    // The strap pairs with one host at a time (#130).
    if (model == WhoopModel.WHOOP5_MG) SetNote(uiString(R.string.l10n_live_screen_whoop_5_0_mg_pairs_with_b93143f2))
    ConnectionHelp(vm, Modifier.fillMaxWidth())
}

/** Shown only while Android still puts the app to sleep; once allowed there is nothing to say. */
@Composable
internal fun BackgroundAllowance() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var allowed by remember { mutableStateOf(BackgroundHealth.isBatteryExempt(context)) }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) allowed = BackgroundHealth.isBatteryExempt(context) }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    if (allowed || NoopPrefs.syncMode(context) != SyncMode.AUTO) return
    val autostart = remember { BackgroundHealth.oemAutostartIntent(context) }
    SetGroup(
        null,
        {
            SetRow(
                uiString(R.string.tuup_aj_s_awake), uiString(R.string.tuup_aj_s_awake_n),
                value = uiString(R.string.tuup_aj_s_allow), valueColor = Palette.accent, chevron = false,
                onClick = {
                    runCatching { context.startActivity(BackgroundHealth.batteryExemptionIntent(context)) }
                        .onFailure { runCatching { context.startActivity(BackgroundHealth.appBatterySettingsIntent(context)) } }
                },
            )
        },
        if (autostart == null) null else { {
            SetRow(uiString(R.string.tuup_aj_s_autostart), uiString(R.string.tuup_aj_s_autostart_n)) { runCatching { context.startActivity(autostart) } }
        } },
    )
}

@Composable
private fun NameDialog(vm: AppViewModel, live: LiveState, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(live.advertisingName.orEmpty()) }
    TextDialog(
        uiString(R.string.tuup_aj_s_name), name, uiString(R.string.tuup_aj_s_name_ph), uiString(R.string.tuup_aj_s_save), note = live.renameStatus?.let { localLiteral(it) }, onText = { name = it.take(24) }, onDismiss = onDismiss,
    ) { vm.ble.renameStrap(name); onDismiss() }
}

/** One line of text to fill in. */
@Composable
internal fun TextDialog(
    title: String, text: String, hint: String, ok: String, note: String? = null, onText: (String) -> Unit, onDismiss: () -> Unit, onOk: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = Palette.surfaceOverlay,
    title = { Text(title, style = NoopType.title2, color = Palette.textPrimary) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text, onValueChange = onText, singleLine = true, modifier = Modifier.fillMaxWidth(), textStyle = NoopType.body,
                placeholder = { Text(hint, style = NoopType.body, color = Palette.textTertiary) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Palette.textPrimary, unfocusedTextColor = Palette.textPrimary, cursorColor = Palette.accent,
                    focusedBorderColor = Palette.accent, unfocusedBorderColor = Palette.hairline,
                    focusedContainerColor = Palette.surfaceInset, unfocusedContainerColor = Palette.surfaceInset,
                ),
            )
            if (note != null) Text(note, style = NoopType.footnote, color = Palette.textSecondary)
        }
    },
    confirmButton = { TextButton(onOk, enabled = text.isNotBlank()) { Text(ok, style = NoopType.body, color = Palette.accent) } },
    dismissButton = { TextButton(onDismiss) { Text(uiString(R.string.tuup_aj_cancel), style = NoopType.body, color = Palette.textSecondary) } },
)

/** A question before something that cannot be taken back. */
@Composable
internal fun AskDialog(title: String, body: String, ok: String, danger: Boolean = false, onDismiss: () -> Unit, onOk: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = Palette.surfaceOverlay,
    title = { Text(title, style = NoopType.title2, color = Palette.textPrimary) },
    text = { Text(body, style = NoopType.subhead, color = Palette.textSecondary) },
    confirmButton = { TextButton(onOk) { Text(ok, style = NoopType.body, color = if (danger) Palette.statusCritical else Palette.accent) } },
    dismissButton = { TextButton(onDismiss) { Text(uiString(R.string.tuup_aj_cancel), style = NoopType.body, color = Palette.textSecondary) } },
)

/** The profile, read again after every change here and when Health Connect brings a new weight. */
@Composable
private fun rememberProfile(): Pair<ProfileStore, (() -> Unit) -> Unit> {
    val context = LocalContext.current
    val profile = remember { ProfileStore.from(context) }
    var rev by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val prefs = context.getSharedPreferences(ProfileStore.PREFS, Context.MODE_PRIVATE)
        val watch = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> rev++ }
        prefs.registerOnSharedPreferenceChangeListener(watch)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(watch) }
    }
    rev.let { }
    return profile to { change -> change(); rev++ }
}

/** A figure with less and more beside it. */
@Composable
private fun SetStep(title: String, sub: String? = null, value: String, unit: String? = null, enabled: Boolean = true, less: () -> Unit, more: () -> Unit) =
    SetRow(title, sub, trailing = {
        StepperField(value = value, accessibility = "$title, $value ${unit.orEmpty()}", unit = unit, enabled = enabled, onMinus = less, onPlus = more)
    })

@Composable
internal fun ProfilePage(vm: AppViewModel, open: (SettingsPage) -> Unit, go: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (profile, change) = rememberProfile()
    val imperial = UnitPrefs.system(context) == UnitSystem.IMPERIAL
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { ProfileAvatarStore.setAvatarFromUri(context, uri) }
            if (!ok) Toast.makeText(context, uiString(R.string.tuup_aj_p_photo_bad), Toast.LENGTH_LONG).show()
        }
    }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    SetCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ProfileAvatar(size = 60.dp)
            Column(Modifier.weight(1f)) {
                Text(uiString(R.string.tuup_aj_p_photo), style = NoopType.body, color = Palette.textPrimary)
                Text(uiString(R.string.tuup_aj_p_photo_n), style = NoopType.footnote, color = Palette.textSecondary)
            }
            NoopButton(if (ProfileAvatarStore.hasAvatar) uiString(R.string.tuup_aj_p_photo_change) else uiString(R.string.tuup_aj_p_photo_pick), kind = NoopButtonKind.Secondary) { choose() }
        }
        if (ProfileAvatarStore.hasAvatar) Text(
            uiString(R.string.tuup_aj_p_photo_drop), style = NoopType.subhead, color = Palette.textSecondary,
            modifier = Modifier.clickable(role = Role.Button) { ProfileAvatarStore.clearAvatar(context) }.padding(vertical = 10.dp),
        )
    }
    val sexes = listOf("male" to uiString(R.string.tuup_aj_p_male), "female" to uiString(R.string.tuup_aj_p_female), "nonbinary" to uiString(R.string.tuup_aj_p_other))
    val fromHealth = profile.useHealthConnectWeight
    SetGroup(
        null,
        { SetStep(uiString(R.string.tuup_aj_p_age), value = "${profile.age}", less = { change { profile.setAge(profile.age - 1) } }, more = { change { profile.setAge(profile.age + 1) } }) },
        { SetChoice(uiString(R.string.tuup_aj_p_sex), uiString(R.string.tuup_aj_p_sex_n), sexes, sexes.firstOrNull { it.first == profile.sex } ?: sexes[0], { it.second }) { change { profile.sex = it.first } } },
        {
            val lb = UnitFormatter.kgToPounds(profile.weightKg)
            fun step(way: Int) = change { if (imperial) profile.weightKg = (lb + way) / UnitFormatter.POUNDS_PER_KILOGRAM else profile.weightKg += way * 0.5 }
            SetStep(
                uiString(R.string.tuup_aj_p_weight), if (fromHealth) profile.healthConnectWeightDay?.let { uiString(R.string.tuup_aj_p_weight_hc, ProfileWeightSync.captionDate(it)) } ?: uiString(R.string.tuup_aj_p_weight_hc_wait) else null,
                if (imperial) "%.0f".format(lb) else "%.1f".format(profile.weightKg), if (imperial) "lb" else "kg", !fromHealth, { step(-1) }, { step(1) },
            )
        },
        {
            val inches = UnitFormatter.cmToInches(profile.heightCm).roundToInt()
            fun step(way: Int) = change { if (imperial) profile.heightCm = (inches + way) * UnitFormatter.CENTIMETERS_PER_INCH else profile.heightCm += way }
            SetStep(uiString(R.string.tuup_aj_p_height), null, if (imperial) "${inches / 12}\u2032 ${inches % 12}\u2033" else "%.0f".format(profile.heightCm), if (imperial) null else "cm", less = { step(-1) }, more = { step(1) })
        },
    )
    val waist = profile.waistCm
    val max = profile.hrMaxOverride
    SetGroup(
        R.string.tuup_aj_p_exact,
        {
            fun step(up: Boolean) = change { profile.waistCm = if (imperial) waistInchesStep(waist, up) else waistCmStep(waist, up) }
            SetStep(
                uiString(R.string.tuup_aj_p_waist), uiString(R.string.tuup_aj_p_waist_n),
                if (waist <= 0) "\u2013" else if (imperial) "${UnitFormatter.cmToInches(waist).roundToInt()}" else "%.0f".format(waist), if (waist <= 0) null else if (imperial) "in" else "cm",
                less = { step(false) }, more = { step(true) },
            )
        },
        {
            // The first tap starts from the figure worked out from the age, not from zero.
            fun step(way: Int) = change { profile.hrMaxOverride = (if (max > 0) max else profile.hrMaxAuto) + way }
            Column {
                SetStep(
                    uiString(R.string.tuup_aj_p_max), if (max > 0) uiString(R.string.tuup_aj_p_max_own) else uiString(R.string.tuup_aj_p_max_n),
                    "${if (max > 0) max else profile.hrMaxAuto}", "bpm", less = { step(-1) }, more = { step(1) },
                )
                if (max > 0) Text(
                    uiString(R.string.tuup_aj_p_max_auto, profile.hrMaxAuto), style = NoopType.subhead, color = Palette.accent,
                    modifier = Modifier.clickable(role = Role.Button) { change { profile.hrMaxOverride = 0 } }.padding(vertical = 10.dp),
                )
            }
        },
        { SetRow(uiString(SettingsPage.ZONES.titleRes), uiString(R.string.tuup_aj_p_zones_n), value = if (profile.hasCustomHrZones) uiString(R.string.tuup_aj_p_zones_own) else uiString(R.string.tuup_aj_auto)) { open(SettingsPage.ZONES) } },
        {
            SetRow(
                uiString(R.string.tuup_aj_p_steps), uiString(R.string.tuup_aj_p_steps_n),
                value = uiString(if (profile.stepsManualCoefficient > 0) R.string.tuup_steps_scale_manual else R.string.tuup_automatic),
            ) { go(Destination.StepsCalibration.route) }
        },
    )
    val hidden by vm.cycleAwarenessHidden.collectAsStateWithLifecycle()
    val tracking by vm.cycleTrackingEnabled.collectAsStateWithLifecycle()
    SetGroup(
        null,
        {
            SetSwitch(uiString(R.string.tuup_aj_p_hc), uiString(R.string.tuup_aj_p_hc_n), fromHealth) { on ->
                change { profile.useHealthConnectWeight = on }
                if (on) scope.launch { HealthConnectWeightSync.syncFromRepository(context, vm.repo); change {} }
            }
        },
        if (!tracking && !cycleOptInApplies(profile.sex)) null else { {
            SetRow(uiString(SettingsPage.CYCLE.titleRes), uiString(R.string.tuup_aj_p_cycle_n), value = uiString(if (tracking && !hidden) R.string.tuup_on else R.string.tuup_off)) { open(SettingsPage.CYCLE) }
        } },
    )
    val streaks by vm.streaks.collectAsStateWithLifecycle()
    SetGroup(null, {
        SetRow(
            uiString(R.string.tuup_aj_p_streak), uiString(R.string.tuup_aj_p_streak_best, streaks.longest),
            value = "${streaks.current}", icon = TuupIcons.Flame, tint = Palette.effortColor,
        )
    })
}

@Composable
internal fun ZonesPage() {
    val (profile, change) = rememberProfile()
    SetNote(uiString(R.string.tuup_aj_z_note))
    SetGroup(null, {
        SetSwitch(uiString(R.string.tuup_aj_z_own), uiString(R.string.tuup_aj_z_own_n), profile.hasCustomHrZones) { on -> change { profile.setCustomHrZonesEnabled(on) } }
    })
    val names = listOf(uiString(R.string.tuup_aj_z_1), uiString(R.string.tuup_aj_z_2), uiString(R.string.tuup_aj_z_3), uiString(R.string.tuup_aj_z_4), uiString(R.string.tuup_aj_z_5))
    val rows = profile.hrZoneThresholds?.mapIndexed<Int, @Composable () -> Unit> { i, v ->
        { SetStep(uiString(R.string.tuup_aj_z_zone, i + 1), names.getOrNull(i), "$v", "bpm", less = { change { profile.stepHrZoneThreshold(i, up = false) } }, more = { change { profile.stepHrZoneThreshold(i, up = true) } }) }
    }
    if (profile.hasCustomHrZones && rows != null) SetGroup(R.string.tuup_aj_z_starts, *rows.toTypedArray())
}

@Composable
internal fun CyclePage(vm: AppViewModel) {
    val hidden by vm.cycleAwarenessHidden.collectAsStateWithLifecycle()
    val tracking by vm.cycleTrackingEnabled.collectAsStateWithLifecycle()
    SetGroup(
        null,
        { SetSwitch(uiString(R.string.tuup_aj_c_show), uiString(R.string.tuup_aj_c_show_n), !hidden) { vm.setCycleAwarenessHidden(!it) } },
        if (hidden) null else { { SetSwitch(uiString(R.string.tuup_aj_c_track), uiString(R.string.tuup_aj_c_track_n), tracking) { vm.setCycleTrackingEnabled(it) } } },
    )
    SetNote(uiString(R.string.tuup_aj_c_note))
}
