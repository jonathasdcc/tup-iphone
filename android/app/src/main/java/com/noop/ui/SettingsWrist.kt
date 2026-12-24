package com.noop.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.noop.NoopApplication
import com.noop.R
import com.noop.ble.LiveState
import com.noop.notif.PhoneAlerts
import com.noop.notif.TupNotificationListener
import com.noop.notif.WatchFinder
import com.noop.notif.WristAlerts
import com.noop.notif.WristPrefs
import com.noop.notif.WristRules.Force
import com.noop.notif.WristRules.Rhythm
import com.noop.notif.WristRules.TapAction
import kotlinx.coroutines.delay

// Calls and messages on the strap: what to buzz for, how it feels, and when to stay quiet.

@Composable
internal fun WristPage(vm: AppViewModel, live: LiveState) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var rev by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        // Back from Android's own pages: what was allowed there shows here.
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { PhoneAlerts.follow(context); rev++ } }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    fun change(edit: () -> Unit) { edit(); PhoneAlerts.follow(context); rev++ }
    rev.let { }

    val calls = WristPrefs.calls(context)
    val messages = WristPrefs.messages(context)
    val access = PhoneAlerts.hasAccess(context)
    val phone = PhoneAlerts.hasPhone(context)
    var asking by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(false) }
    val askPhone = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { given ->
        // Refused for good, Android shows nothing: its page of the app is the only way left.
        val closed = given.values.any { !it } && (context as? Activity)?.let { a -> PhoneAlerts.PHONE_PERMISSIONS.none(a::shouldShowRequestPermissionRationale) } == true
        if (closed) openAppPage(context) else if (!access) asking = true
        rev++
    }
    if (asking) AskDialog(uiString(R.string.tuup_wr_ask_title), uiString(R.string.tuup_wr_ask), uiString(R.string.tuup_wr_ask_ok), onDismiss = { asking = false }) {
        asking = false; openAccess(context)
    }
    if (blocked) AskDialog(uiString(R.string.tuup_wr_blocked), uiString(R.string.tuup_wr_blocked_body), uiString(R.string.tuup_wr_ask_ok), onDismiss = { blocked = false }) {
        blocked = false; openAppPage(context)
    }

    SetGroup(
        null,
        {
            SetSwitch(uiString(R.string.tuup_wr_calls), uiString(R.string.tuup_wr_calls_n), calls) { on ->
                change { WristPrefs.setCalls(context, on) }
                if (on && !phone) askPhone.launch(PhoneAlerts.PHONE_PERMISSIONS) else if (on && !access) asking = true
            }
        },
        {
            SetSwitch(uiString(R.string.tuup_wr_msgs), uiString(R.string.tuup_wr_msgs_n), messages) { on ->
                change { WristPrefs.setMessages(context, on) }
                if (on && !access) asking = true
            }
        },
    )
    if (!calls && !messages) return

    val noPhone = calls && !phone
    if (!access || noPhone) SetGroup(
        R.string.tuup_wr_need,
        if (access) null else { {
            SetRow(
                uiString(R.string.tuup_wr_need_access), uiString(R.string.tuup_wr_need_access_n), uiString(R.string.tuup_aj_s_allow), Palette.statusWarning,
                TuupIcons.Warn, Palette.statusWarning,
            ) { asking = true }
        } },
        if (!noPhone) null else { {
            SetRow(
                uiString(R.string.tuup_wr_need_phone), uiString(R.string.tuup_wr_need_phone_n), uiString(R.string.tuup_aj_s_allow), Palette.statusWarning,
                TuupIcons.Warn, Palette.statusWarning,
            ) { askPhone.launch(PhoneAlerts.PHONE_PERMISSIONS) }
        } },
        if (access || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else { {
            SetRow(uiString(R.string.tuup_wr_blocked), uiString(R.string.tuup_wr_blocked_n)) { blocked = true }
        } },
    )

    if (calls) {
        val rhythm = WristPrefs.rhythm(context)
        SetGroup(
            R.string.tuup_wr_call_title,
            { SetChoice(uiString(R.string.tuup_wr_rhythm), uiString(R.string.tuup_wr_rhythm_n, rhythm.taps), Rhythm.entries, rhythm, ::rhythmName) { change { WristPrefs.setRhythm(context, it) } } },
            { SetChoice(uiString(R.string.tuup_wr_force), null, Force.entries, WristPrefs.callForce(context), ::forceName) { change { WristPrefs.setCallForce(context, it) } } },
            { SetChoice(uiString(R.string.tuup_wr_tap), uiString(R.string.tuup_wr_tap_n), TapAction.entries, WristPrefs.tapAction(context), ::tapName) { change { WristPrefs.setTapAction(context, it) } } },
            { CallTest(live) },
        )
    }
    if (messages) {
        var choosing by remember { mutableStateOf(false) }
        if (choosing) AppsDialog { choosing = false; rev++ }
        SetGroup(
            R.string.tuup_wr_msg_title,
            { SetChoice(uiString(R.string.tuup_wr_taps), null, listOf(1, 2, 3), WristPrefs.messageTaps(context), Int::toString) { change { WristPrefs.setMessageTaps(context, it) } } },
            { SetChoice(uiString(R.string.tuup_wr_force), null, Force.entries, WristPrefs.messageForce(context), ::forceName) { change { WristPrefs.setMessageForce(context, it) } } },
            { SetRow(uiString(R.string.tuup_wr_apps), chosenApps(context)) { choosing = true } },
            {
                SetRow(uiString(R.string.tuup_wr_test), uiString(R.string.tuup_wr_test_msg_n), chevron = false, trailing = {
                    TextLink(uiString(R.string.tuup_wr_test_go), Palette.accent) {
                        if (linked(context, live)) (context.applicationContext as NoopApplication).wrist.message(WristPrefs.messageTaps(context), WristPrefs.messageForce(context))
                    }
                })
            },
        )
    }

    val without = WristPrefs.onlyWithoutWatch(context)
    var picking by remember { mutableStateOf(false) }
    if (picking) WatchDialog { picking = false; rev++ }
    SetGroup(
        R.string.tuup_wr_when,
        { SetSwitch(uiString(R.string.tuup_wr_watch), uiString(R.string.tuup_wr_watch_n), without) { change { WristPrefs.setOnlyWithoutWatch(context, it) } } },
        if (!without) null else { { WatchRow(rev) { picking = true } } },
        { SetSwitch(uiString(R.string.tuup_wr_quiet), uiString(R.string.tuup_wr_quiet_n), WristPrefs.respectQuiet(context)) { change { WristPrefs.setRespectQuiet(context, it) } } },
        if (!messages) null else { {
            SetSwitch(uiString(R.string.tuup_wr_locked), uiString(R.string.tuup_wr_locked_n), WristPrefs.onlyLocked(context)) { change { WristPrefs.setOnlyLocked(context, it) } }
        } },
    )
}

/** Says what Tup sees right now, so the watch can be checked by turning its Bluetooth off and on. */
@Composable
private fun WatchRow(rev: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    var found by remember(rev) { mutableStateOf(WatchFinder.look(context)) }
    LaunchedEffect(rev) { while (true) { delay(2_000L); found = WatchFinder.look(context) } }
    val on = found.state == WatchFinder.State.CONNECTED
    SetRow(
        found.name ?: uiString(R.string.tuup_wr_watch_row),
        uiString(
            when (found.state) {
                WatchFinder.State.CONNECTED -> R.string.tuup_wr_watch_on
                WatchFinder.State.AWAY -> R.string.tuup_wr_watch_away
                WatchFinder.State.NO_WATCH -> R.string.tuup_wr_watch_none
                WatchFinder.State.UNKNOWN -> R.string.tuup_wr_watch_unknown
            },
        ),
        icon = TuupIcons.Strap, tint = if (on) Palette.chargeColor else Palette.textSecondary, onClick = onClick,
    )
}

@Composable
private fun CallTest(live: LiveState) {
    val context = LocalContext.current
    val wrist = remember { (context.applicationContext as NoopApplication).wrist }
    var on by remember { mutableStateOf(false) }
    var felt by remember { mutableStateOf(false) }
    LaunchedEffect(on) { if (on) { delay(TEST_MS); on = false } }
    DisposableEffect(on) {
        if (on) {
            wrist.ended(TEST)
            wrist.ring(TEST, WristAlerts.Ring(WristPrefs.rhythm(context), WristPrefs.callForce(context), TapAction.SILENCE) { felt = true; on = false })
        }
        onDispose { if (on) wrist.ended(TEST) }
    }
    SetRow(
        uiString(R.string.tuup_wr_test),
        uiString(if (on) R.string.tuup_wr_test_on else if (felt) R.string.tuup_wr_test_felt else R.string.tuup_wr_test_call_n),
        chevron = false,
        trailing = {
            TextLink(uiString(if (on) R.string.tuup_wr_test_stop else R.string.tuup_wr_test_go), Palette.accent) {
                if (on) on = false else if (linked(context, live)) { felt = false; on = true }
            }
        },
    )
}

private const val TEST = "test"
private const val TEST_MS = 20_000L

private fun linked(context: Context, live: LiveState): Boolean {
    if (live.connected && live.bonded) return true
    Toast.makeText(context, uiString(R.string.tuup_wr_test_link), Toast.LENGTH_SHORT).show()
    return false
}

private fun rhythmName(r: Rhythm) = uiString(when (r) { Rhythm.CALM -> R.string.tuup_wr_calm; Rhythm.NORMAL -> R.string.tuup_wr_normal; Rhythm.FAST -> R.string.tuup_wr_fast })
private fun forceName(f: Force) = uiString(when (f) { Force.LIGHT -> R.string.tuup_wr_light; Force.MEDIUM -> R.string.tuup_wr_medium; Force.STRONG -> R.string.tuup_wr_strong })
private fun tapName(t: TapAction) = uiString(when (t) { TapAction.DECLINE -> R.string.tuup_wr_decline; TapAction.SILENCE -> R.string.tuup_wr_silence; TapAction.NOTHING -> R.string.tuup_wr_nothing })

/** The message apps that are on this phone, by their own names. */
private fun messageApps(context: Context): List<Pair<String, String>> {
    val sms = runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
    return (listOf("com.whatsapp", "com.whatsapp.w4b") + listOfNotNull(sms) + listOf("com.instagram.android", "org.telegram.messenger", "com.facebook.orca"))
        .distinct().mapNotNull { id ->
            runCatching { context.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(id, 0)).toString() } }.getOrNull()?.let { id to it }
        }
}

private fun chosenApps(context: Context): String {
    val chosen = WristPrefs.apps(context)
    return messageApps(context).filter { it.first in chosen }.joinToString(", ") { it.second }.ifEmpty { uiString(R.string.tuup_wr_apps_none) }
}

@Composable
private fun AppsDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    val apps = remember { messageApps(context) }
    var chosen by remember { mutableStateOf(WristPrefs.apps(context)) }
    ListDialog(uiString(R.string.tuup_wr_apps), onDone) {
        if (apps.isEmpty()) Text(uiString(R.string.tuup_wr_apps_none), style = NoopType.body, color = Palette.textSecondary)
        apps.forEach { (id, name) ->
            SetSwitch(name, null, id in chosen) { on ->
                chosen = if (on) chosen + id else chosen - id
                WristPrefs.setApps(context, chosen)
            }
        }
    }
}

@Composable
private fun WatchDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    val all = remember { WatchFinder.paired(context) }
    var picked by remember { mutableStateOf(WristPrefs.watch(context)) }
    ListDialog(uiString(R.string.tuup_wr_watch_row), onDone) {
        (listOf<Pair<String?, String>>(null to uiString(R.string.tuup_wr_watch_auto)) + all.map { it.address to it.name }).forEach { (address, name) ->
            val on = picked == address
            Row(
                Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton) { picked = address; WristPrefs.setWatch(context, address) }.heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                if (on) Icon(Icons.Filled.Check, null, tint = Palette.accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun ListDialog(title: String, onDone: () -> Unit, content: @Composable () -> Unit) = AlertDialog(
    onDismissRequest = onDone,
    containerColor = Palette.surfaceOverlay,
    title = { Text(title, style = NoopType.title2, color = Palette.textPrimary) },
    text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
    confirmButton = { TextButton(onDone) { Text(uiString(R.string.tuup_wr_done), style = NoopType.body, color = Palette.accent) } },
)

/** Straight to Tup's own switch where Android has such a page, else to the list. */
private fun openAccess(context: Context) {
    val me = ComponentName(context, TupNotificationListener::class.java).flattenToString()
    val direct = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me)
    val ok = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching { context.startActivity(direct) }.isSuccess
    if (!ok) runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
}

private fun openAppPage(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
}
