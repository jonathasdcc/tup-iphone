package com.noop.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.widget.ImageView
import com.noop.NoopApplication
import com.noop.R
import com.noop.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TupWidgetsTest {
    private val app = RuntimeEnvironment.getApplication() as NoopApplication

    @Test fun everyWidgetIsOfferedDrawnAndOpensItsOwnScreen() {
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        for (kind in WidgetKind.entries) {
            val name = ComponentName(app, kind.provider)
            assertNotNull("$kind is missing from the manifest", app.packageManager.getReceiverInfo(name, 0))
            val id = 100 + kind.ordinal
            manager.addBoundWidget(id, AppWidgetProviderInfo().apply { provider = name; minWidth = 340; minHeight = 180 })
            TupWidgets.draw(app, intArrayOf(id))
            val view = manager.getViewFor(id)
            assertNotNull("$kind has no picture", view.findViewById<ImageView>(R.id.tup_widget_picture).drawable)
            view.findViewById<android.view.View>(R.id.tup_widget_root).performClick()
            val open = shadowOf(app).nextStartedActivity
            assertEquals(MainActivity::class.java.name, open.component?.className)
            WidgetTap.open = null
            WidgetTap.read(open)
            assertEquals(kind, WidgetTap.open)
        }
        WidgetTap.open = null
        WidgetTap.read(Intent().putExtra(WidgetTap.EXTRA, "TODAY").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        assertNull(WidgetTap.open)
    }
}
