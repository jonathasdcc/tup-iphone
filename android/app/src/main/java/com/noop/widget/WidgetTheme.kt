package com.noop.widget

import android.content.Context
import android.content.res.Configuration
import com.noop.ui.AppearancePrefs
import com.noop.ui.PaletteTokens

/** The widgets follow the app's own appearance setting, black unless chosen otherwise. */
internal object WidgetTheme {

    fun tokens(context: Context): PaletteTokens = AppearancePrefs.stored(context).tokens(
        phoneIsDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES,
    )
}
