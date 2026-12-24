package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.noop.R

/** "7:05": a time of day, kept as minutes from midnight. */
internal fun minutesClock(m: Int): String = Math.floorMod(m, 1_440).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }

/** A small time that opens the clock to change it. */
@Composable
internal fun TimeChip(minutes: Int, accessibilityLabel: String, onPicked: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Text(
        minutesClock(minutes), style = NoopType.number(15f), color = Palette.accent,
        modifier = Modifier.clip(shape).background(Palette.surfaceInset).border(1.dp, Palette.hairline, shape)
            .clickable { open = true }.padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { contentDescription = "$accessibilityLabel, ${minutesClock(minutes)}" },
    )
    if (open) TimeDialog(accessibilityLabel, minutes, { open = false; onPicked(it) }) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(title: String, minutes: Int, onPicked: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = minutes / 60, initialMinute = minutes % 60, is24Hour = true)
    Dialog(onDismissRequest = onDismiss) {
            Column(
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Palette.surfaceOverlay)
                    .border(1.dp, Palette.hairline, RoundedCornerShape(20.dp)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(title, style = NoopType.headline, color = Palette.textPrimary)
                TimePicker(
                    state = state,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = Palette.surfaceInset,
                        clockDialSelectedContentColor = Palette.surfaceBase,
                        clockDialUnselectedContentColor = Palette.textPrimary,
                        selectorColor = Palette.accent,
                        periodSelectorBorderColor = Palette.hairline,
                        timeSelectorSelectedContainerColor = Palette.accentMuted,
                        timeSelectorUnselectedContainerColor = Palette.surfaceInset,
                        timeSelectorSelectedContentColor = Palette.accent,
                        timeSelectorUnselectedContentColor = Palette.textPrimary,
                    ),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text(uiString(R.string.l10n_notifications_settings_screen_cancel_77dfd213), style = NoopType.body, color = Palette.textSecondary)
                    }
                    TextButton(onClick = { onPicked(state.hour * 60 + state.minute) }) {
                        Text(uiString(R.string.l10n_notifications_settings_screen_set_448ab73b), style = NoopType.body, color = Palette.accent)
                    }
                }
            }
    }
}
