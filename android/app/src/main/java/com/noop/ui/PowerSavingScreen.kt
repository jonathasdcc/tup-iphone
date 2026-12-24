package com.noop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.noop.R
import com.noop.ui.AppViewModel

/** What the strap may skip to last longer, and from which charge. */
@Composable
fun PowerSavingScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(NoopPrefs.powerSaving(context)) }
    var from by remember { mutableStateOf(NoopPrefs.powerSavingBatteryPct(context)) }
    SkyPage(uiString(R.string.tuup_aj_ps_title), onBack) {
        SetGroup(
            null,
            { SetSwitch(uiString(R.string.tuup_aj_ps_on), uiString(R.string.tuup_aj_ps_on_n), on) { on = it; vm.setPowerSaving(it) } },
            if (!on) null else {
                { SetChoice(uiString(R.string.tuup_aj_ps_from), null, listOf(10, 15, 20, 25, 30, 35), from, { "$it%" }) { from = it; vm.setPowerSavingBatteryPct(it) } }
            },
        )
        if (on) SetGroup(
            null,
            { PrefSwitch(uiString(R.string.tuup_aj_ps_hrv), uiString(R.string.tuup_aj_ps_hrv_n), NoopPrefs::pauseHrvOnPowerSave) { _, v -> vm.setPauseHrvOnPowerSave(v) } },
            { PrefSwitch(uiString(R.string.tuup_aj_ps_less), uiString(R.string.tuup_aj_ps_less_n), NoopPrefs::lowRefresh) { _, v -> vm.setLowRefresh(v) } },
        )
        SetNote(uiString(R.string.tuup_aj_ps_note))
    }
}
