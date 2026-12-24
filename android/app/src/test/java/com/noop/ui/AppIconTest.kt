package com.noop.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Two launcher aliases would show two icons; none would leave the app impossible to open. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppIconTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    private fun onHomeScreen(): List<String> = app.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName), 0,
    ).map { it.activityInfo.name }

    @Test fun everyChoiceLeavesExactlyItsOwnIcon() {
        AppIcon.apply(app)
        assertEquals(listOf(AppIcon.ALL_BLACK.component(app).className), onHomeScreen())
        (AppIcon.entries + AppIcon.entries.reversed()).forEach {
            NoopPrefs.setAppIcon(app, it)
            AppIcon.apply(app)
            assertEquals(listOf(it.component(app).className), onHomeScreen())
        }
    }

    @Test fun theOldDarkChoiceIsKept() {
        NoopPrefs.of(app).edit().putBoolean(NoopPrefs.KEY_APP_ICON_NAVY, true).apply()
        assertEquals(AppIcon.BLACK_GREEN, NoopPrefs.appIcon(app))
    }

    @Test fun openingTheAppDoesNotDependOnTheIcon() {
        assertEquals(MainActivity::class.java.name, appLaunchIntent(app).component?.className)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, app.packageManager.getComponentEnabledSetting(appLaunchIntent(app).component!!))
    }
}
