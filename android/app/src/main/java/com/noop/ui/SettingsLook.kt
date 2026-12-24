package com.noop.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.ClockFormatPreference
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// How the app looks.

@Composable
internal fun PersonalPage(open: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    SetCard {
        Text(uiString(R.string.tuup_aj_l_icon), style = NoopType.subhead, color = Palette.textSecondary)
        AppIconPicker()
    }
    var theme by remember { mutableStateOf(AppearancePrefs.mode) }
    SetGroup(null, {
        SetChoice(
            uiString(R.string.tuup_aj_l_theme), uiString(R.string.tuup_aj_l_theme_n), listOf(AppearanceMode.DARK, AppearanceMode.NIGHT, AppearanceMode.LIGHT, AppearanceMode.SYSTEM), theme,
            { when (it) { AppearanceMode.DARK -> uiString(R.string.tuup_aj_l_dark); AppearanceMode.NIGHT -> uiString(R.string.tuup_aj_l_night_mode); AppearanceMode.LIGHT -> uiString(R.string.tuup_aj_l_light); AppearanceMode.SYSTEM -> uiString(R.string.tuup_aj_l_auto) } },
        ) { theme = it; AppearancePrefs.set(context, it) }
    })
    val languages = AppLanguage.entries
    val language = AppLanguagePrefs.selected(context)
    var picking by remember { mutableStateOf(false) }
    if (picking) WheelPickerDialog(
        title = uiString(R.string.settings_choose_language), initialIndex = languages.indexOf(language),
        options = languages.map { if (it == AppLanguage.SYSTEM) uiString(R.string.tuup_aj_l_phone) else it.autonym },
        onConfirm = { picked ->
            picking = false
            if (languages[picked] != language) {
                AppLanguagePrefs.set(context, languages[picked])
                context.hostingActivity()?.recreate()
            }
        },
        onDismiss = { picking = false },
    )
    var units by remember { mutableStateOf(UnitPrefs.system(context) to UnitPrefs.distanceSystem(context)) }
    val spoken = Locale.getDefault().let { l -> l.getDisplayLanguage(l).replaceFirstChar { it.uppercase(l) } }
    SetGroup(
        null,
        // The word is in both languages, so it can be found by someone who cannot read the current one.
        { SetRow(uiString(R.string.tuup_language), value = spoken) { picking = true } },
        {
            SetChoice(uiString(R.string.tuup_aj_l_units), null, listOf(UnitSystem.METRIC, UnitSystem.IMPERIAL), units.first, { if (it == UnitSystem.METRIC) uiString(R.string.tuup_aj_l_metric) else uiString(R.string.tuup_aj_l_imperial) }) {
                NoopPrefs.setUnitSystem(context, it)
                NoopPrefs.setDistanceUnitSystem(context, it)
                units = it to it
            }
        },
    )
    SetGroup(null, {
        SetRow(uiString(SettingsPage.LOOK.titleRes), uiString(R.string.tuup_aj_l_look_n)) { open(SettingsPage.LOOK) }
    })
}

@Composable
internal fun LookPage() {
    val context = LocalContext.current
    var accent by remember { mutableStateOf(AccentPrefs.color) }
    var custom by remember { mutableStateOf(AccentPrefs.customHex) }
    var colors by remember { mutableStateOf(ChartStylePrefs.style) }
    var sky by remember { mutableStateOf(NoopPrefs.showDayCycleBackground(context)) }
    var behind by remember { mutableStateOf(NoopPrefs.skyBehindCards(context)) }
    var opacity by remember { mutableStateOf(NoopPrefs.cardOpacityPercent(context) / 100f) }
    SetGroup(
        R.string.tuup_aj_l_colors,
        {
            SetRow(uiString(R.string.tuup_aj_l_preset), uiString(R.string.tuup_aj_l_preset_n), trailing = {
                ThemePresetDropdown(ThemePreset.matching(accent, colors, sky, (opacity * 100).roundToInt())) { p ->
                    val a = p.accent
                    val c = p.chart
                    if (a != null && c != null) {
                        accent = a; colors = c; sky = p.backdrop; opacity = p.cardOpacity / 100f
                        AccentPrefs.setColor(context, a)
                        ChartStylePrefs.set(context, c)
                        NoopPrefs.setShowDayCycleBackground(context, p.backdrop)
                        NoopPrefs.setCardOpacityPercent(context, p.cardOpacity)
                    }
                }
            })
        },
        {
            Column {
                SetChoice(
                    uiString(R.string.tuup_aj_l_accent), null, listOf(AccentColor.MINT, AccentColor.WHOOP_BLUE, AccentColor.CUSTOM), accent,
                    { when (it) { AccentColor.MINT -> uiString(if (Palette.isBlack) R.string.tuup_aj_l_white else R.string.tuup_aj_l_green); AccentColor.WHOOP_BLUE -> uiString(R.string.tuup_aj_l_blue); else -> uiString(R.string.tuup_aj_l_own) } },
                ) { accent = it; AccentPrefs.setColor(context, it) }
                if (accent == AccentColor.CUSTOM) AccentCustomPicker(custom) { custom = it; AccentPrefs.setCustomHex(context, it) }
            }
        },
        {
            SetChoice(uiString(R.string.tuup_aj_l_chart_colors), null, listOf(ChartStyle.TITANIUM, ChartStyle.CLASSIC), colors, { if (it == ChartStyle.CLASSIC) uiString(R.string.tuup_aj_l_classic) else uiString(R.string.tuup_aj_l_default) }) {
                colors = it; ChartStylePrefs.set(context, it)
            }
        },
    )
    var trend by remember { mutableStateOf(UnitPrefs.trendChartStyle(context)) }
    var night by remember { mutableStateOf(UnitPrefs.sleepChartStyle(context)) }
    SetGroup(
        R.string.tuup_aj_l_charts,
        {
            SetChoice(uiString(R.string.tuup_aj_l_trend), null, listOf(TrendChartStyle.LINE, TrendChartStyle.BAR), trend, { if (it == TrendChartStyle.BAR) uiString(R.string.tuup_aj_l_bars) else uiString(R.string.tuup_aj_l_line) }) {
                trend = it; UnitPrefs.setTrendChartStyle(context, it)
            }
        },
        {
            SetChoice(
                uiString(R.string.tuup_aj_l_night), null, listOf(SleepChartStyle.CLASSIC, SleepChartStyle.FILLED, SleepChartStyle.GARMIN_FILLED, SleepChartStyle.RIBBON), night,
                { when (it) { SleepChartStyle.FILLED -> uiString(R.string.tuup_aj_l_filled); SleepChartStyle.GARMIN_FILLED -> "Garmin"; SleepChartStyle.RIBBON -> uiString(R.string.tuup_aj_l_ribbon); else -> uiString(R.string.tuup_aj_l_classic_one) } },
            ) { night = it; UnitPrefs.setSleepChartStyle(context, it) }
        },
        { PrefSwitch(uiString(R.string.tuup_aj_l_rings), uiString(R.string.tuup_aj_l_rings_n), NoopPrefs::todayRingGauges, NoopPrefs::setTodayRingGauges) },
        {
            var numerals by remember { mutableStateOf(AppearancePrefs.gaugeNumerals) }
            SetChoice(uiString(R.string.tuup_aj_l_numbers), null, listOf(GaugeNumeralStyle.BOLD, GaugeNumeralStyle.SOFT), numerals, { if (it == GaugeNumeralStyle.BOLD) uiString(R.string.tuup_aj_l_strong) else uiString(R.string.tuup_aj_l_soft) }) {
                numerals = it; AppearancePrefs.setGaugeNumerals(context, it)
            }
        },
    )
    SetGroup(
        R.string.tuup_aj_l_back,
        { SetSwitch(uiString(R.string.tuup_aj_l_sky), uiString(R.string.tuup_aj_l_sky_n), sky) { sky = it; NoopPrefs.setShowDayCycleBackground(context, it) } },
        { SetSwitch(uiString(R.string.tuup_aj_l_behind), null, behind && sky, enabled = sky) { behind = it; NoopPrefs.setSkyBehindCards(context, it) } },
        {
            Column(Modifier.padding(vertical = 12.dp)) {
                Row { Text(uiString(R.string.tuup_aj_l_clear), style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f)); Note("${((1f - opacity) * 100).roundToInt()}%") }
                Slider(
                    value = 1f - opacity, onValueChange = { opacity = 1f - it; CardAppearance.opacity = opacity },
                    onValueChangeFinished = { NoopPrefs.setCardOpacityPercent(context, (opacity * 100).toInt()) },
                    colors = SliderDefaults.colors(thumbColor = Palette.accent, activeTrackColor = Palette.accent, inactiveTrackColor = Palette.surfaceInset),
                )
            }
        },
    )
    BackgroundPhoto()
    var clock by remember { mutableStateOf(ClockPrefs.preference(context)) }
    var temperature by remember { mutableStateOf(NoopPrefs.of(context).getString(NoopPrefs.KEY_TEMPERATURE_UNIT, "") ?: "") }
    var skin by remember { mutableStateOf(UnitPrefs.skinTempPreferred(context)) }
    var distance by remember { mutableStateOf(UnitPrefs.distanceSystem(context)) }
    SetGroup(
        R.string.tuup_aj_l_numbers_shown,
        {
            SetChoice(
                uiString(R.string.tuup_aj_l_clock), null, listOf(ClockFormatPreference.SYSTEM, ClockFormatPreference.TWELVE_HOUR, ClockFormatPreference.TWENTY_FOUR_HOUR), clock,
                { when (it) { ClockFormatPreference.TWELVE_HOUR -> uiString(R.string.tuup_aj_l_h12); ClockFormatPreference.TWENTY_FOUR_HOUR -> uiString(R.string.tuup_aj_l_h24); else -> uiString(R.string.tuup_aj_l_phone) } },
            ) { clock = it; ClockPrefs.setPreference(context, it) }
        },
        {
            SetChoice(uiString(R.string.tuup_aj_l_distance), null, listOf(UnitSystem.METRIC, UnitSystem.IMPERIAL), distance, { if (it == UnitSystem.METRIC) "km" else uiString(R.string.tuup_aj_l_miles) }) {
                distance = it; NoopPrefs.setDistanceUnitSystem(context, it)
            }
        },
        {
            SetChoice(
                uiString(R.string.tuup_aj_l_temp), null, listOf("", TemperatureUnit.CELSIUS.raw, TemperatureUnit.FAHRENHEIT.raw), temperature,
                { when (it) { TemperatureUnit.CELSIUS.raw -> "\u00b0C"; TemperatureUnit.FAHRENHEIT.raw -> "\u00b0F"; else -> uiString(R.string.tuup_aj_auto_one) } },
            ) { temperature = it; NoopPrefs.setTemperatureUnit(context, TemperatureUnit.fromRaw(it)) }
        },
        {
            SetChoice(
                uiString(R.string.tuup_aj_l_skin), null, listOf(com.noop.analytics.SkinTempDisplay.Kind.ABSOLUTE, com.noop.analytics.SkinTempDisplay.Kind.DEVIATION), skin,
                { if (it == com.noop.analytics.SkinTempDisplay.Kind.ABSOLUTE) uiString(R.string.tuup_aj_l_degrees) else uiString(R.string.tuup_aj_l_change) },
            ) { skin = it; NoopPrefs.setSkinTempDisplay(context, it) }
        },
    )
    SetGroup(
        null,
        { PrefSwitch(uiString(R.string.tuup_aj_l_still), uiString(R.string.tuup_aj_l_still_n), NoopPrefs::quietMotion, NoopPrefs::setQuietMotion) },
        { SetSwitch(uiString(R.string.tuup_aj_l_coach), uiString(R.string.tuup_aj_l_coach_n), BottomBarStyleStore.coachEnabled) { BottomBarStyleStore.setCoachEnabled(context, it) } },
    )
}

@Composable
private fun BackgroundPhoto() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val use: (Uri?) -> Unit = { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { BackgroundImageStore.setImageFromUri(context, uri) }
            if (!ok) Toast.makeText(context, uiString(R.string.tuup_aj_p_photo_bad), Toast.LENGTH_LONG).show()
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), use)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), use)
    val has = BackgroundImageStore.hasImage
    SetCard {
        Column {
            Text(uiString(R.string.tuup_aj_l_photo), style = NoopType.body, color = Palette.textPrimary)
            Text(uiString(R.string.tuup_aj_l_photo_n), style = NoopType.footnote, color = Palette.textSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NoopButton(if (has) uiString(R.string.tuup_aj_p_photo_change) else uiString(R.string.tuup_aj_l_gallery), kind = NoopButtonKind.Secondary, modifier = Modifier.weight(1f)) {
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            NoopButton(uiString(R.string.tuup_aj_l_files), kind = NoopButtonKind.Secondary, modifier = Modifier.weight(1f)) { files.launch(arrayOf("image/*")) }
        }
        if (has) {
            SetSwitch(uiString(R.string.tuup_aj_l_photo_on), null, BackgroundImageStore.enabled) { BackgroundImageStore.setEnabled(context, it) }
            SetChoice(uiString(R.string.tuup_aj_l_fit), null, BackgroundFillMode.entries.toList(), BackgroundImageStore.fillMode, ::fillName) { BackgroundImageStore.setFillMode(context, it) }
            if (BackgroundImageStore.recents.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BackgroundImageStore.recents.forEachIndexed { i, r ->
                    BackgroundRecentThumb(BackgroundImageStore.thumbnails.getOrNull(i), r.fillMode, i == 0) { scope.launch { withContext(Dispatchers.IO) { BackgroundImageStore.applyRecent(context, i) } } }
                }
            }
            NoopButton(uiString(R.string.tuup_aj_p_photo_drop), kind = NoopButtonKind.Tertiary, fullWidth = true) { scope.launch { withContext(Dispatchers.IO) { BackgroundImageStore.clearImage(context) } } }
        }
    }
}

internal fun fillName(mode: BackgroundFillMode): String = when (mode) {
    BackgroundFillMode.FILL -> uiString(R.string.tuup_aj_l_fill)
    BackgroundFillMode.FIT -> uiString(R.string.tuup_aj_l_fits)
    BackgroundFillMode.STRETCH -> uiString(R.string.tuup_aj_l_stretch)
    BackgroundFillMode.TILE -> uiString(R.string.tuup_aj_l_tile)
}
