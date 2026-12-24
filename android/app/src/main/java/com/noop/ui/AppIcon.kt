package com.noop.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.noop.R

/**
 * The launcher icons to choose from. Each is one `<activity-alias>` in the manifest, and exactly one alias
 * is enabled at a time. ALL_BLACK is what an untouched install gets, although the manifest starts on
 * GREEN_BLACK: the alias names and the one enabled there stay as they always were, so an icon already on
 * somebody's home screen survives the update.
 */
enum class AppIcon(
    private val alias: String,
    @StringRes val label: Int,
    @DrawableRes val background: Int,
    @DrawableRes val mark: Int,
) {
    ALL_BLACK("IconAllBlack", R.string.tuup_icon_all_black, R.drawable.ic_launcher_background_black, R.drawable.ic_launcher_foreground_black),
    BLACK_GREEN("IconNavy", R.string.tuup_icon_black_green, R.drawable.ic_launcher_background_dark, R.drawable.ic_launcher_foreground_dark),
    WHITE_BLACK("IconWhiteBlack", R.string.tuup_icon_white_black, R.drawable.ic_launcher_background_white, R.drawable.ic_launcher_foreground_ink),
    BLACK_WHITE("IconBlackWhite", R.string.tuup_icon_black_white, R.drawable.ic_launcher_background_dark, R.drawable.ic_launcher_foreground_white),
    WHITE_GREEN("IconWhiteGreen", R.string.tuup_icon_white_green, R.drawable.ic_launcher_background_white, R.drawable.ic_launcher_foreground_leaf),
    GREEN_WHITE("IconGreenWhite", R.string.tuup_icon_green_white, R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground_white),
    SILVER_BLACK("IconSilverBlack", R.string.tuup_icon_silver_black, R.drawable.ic_launcher_background_silver, R.drawable.ic_launcher_foreground_ink),
    GREEN_BLACK("IconDefault", R.string.tuup_icon_green_black, R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground);

    internal fun component(context: Context) = ComponentName(context, "com.noop.$alias")

    companion object {
        fun parse(name: String?): AppIcon? = entries.firstOrNull { it.name == name }

        /**
         * Put the chosen icon on the home screen. Done when the app leaves the screen, because some launchers
         * close the app whose icon changes. The new alias is enabled before the others go, so there is
         * never a moment without an icon; repeating it changes nothing.
         */
        fun apply(context: Context) {
            val chosen = NoopPrefs.appIcon(context)
            val pm = context.packageManager
            fun set(icon: AppIcon, enabled: Boolean) {
                val current = pm.getComponentEnabledSetting(icon.component(context))
                val isOn = when (current) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == GREEN_BLACK   // as in the manifest
                    else -> false
                }
                if (isOn == enabled) return
                pm.setComponentEnabledSetting(
                    icon.component(context),
                    if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            // If the first call throws, nothing was disabled and the old icon stays.
            runCatching {
                set(chosen, true)
                entries.forEach { if (it != chosen) set(it, false) }
            }
        }
    }
}

/** Every icon drawn as the launcher draws it, four to a row. */
@Composable
internal fun AppIconPicker() {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(NoopPrefs.appIcon(context)) }
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        AppIcon.entries.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { icon ->
                    AppIconChoice(icon, icon == chosen, Modifier.weight(1f)) {
                        chosen = icon
                        NoopPrefs.setAppIcon(context, icon)
                    }
                }
            }
        }
        Text(uiString(R.string.tuup_icon_hint), style = NoopType.footnote, color = Palette.textSecondary)
    }
}

@Composable
private fun AppIconChoice(icon: AppIcon, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val shape = RoundedCornerShape(30)
    Column(
        modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .widthIn(max = 84.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .border(2.dp, if (selected) Palette.accent else Palette.accent.copy(alpha = 0f), shape)
                .padding(5.dp),
        ) { AppIconImage(icon, Modifier.fillMaxSize()) }
        Text(
            uiString(icon.label),
            style = NoopType.caption,
            color = if (selected) Palette.accent else Palette.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** An icon as a launcher draws it: the middle 72 of the 108 units each layer is drawn in. */
@Composable
internal fun AppIconImage(icon: AppIcon, modifier: Modifier) {
    val shape = RoundedCornerShape(30)
    Box(modifier.clip(shape).border(1.dp, Palette.hairline, shape)) {
        listOf(icon.background, icon.mark).forEach {
            Image(painterResource(it), contentDescription = null, Modifier.fillMaxSize().scale(108f / 72f))
        }
    }
}
