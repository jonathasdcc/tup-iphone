package com.noop.location

import android.content.Context
import com.noop.ble.WhoopBleClient
import com.noop.testcentre.TestCentre
import com.noop.testcentre.TestDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Feeds [GpsSession] from the phone's GPS while a GPS workout runs and Android hands out positions: with the
 * app on screen, or off screen for as long as [RouteService] shows the workout's notification.
 */
class RouteRecorder(private val context: Context, private val ble: () -> WhoopBleClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val onScreen = MutableStateFlow(false)
    private val held = MutableStateFlow(false)

    /** Call once, from the application. */
    fun install() {
        scope.launch {
            combine(GpsSession.state.map { it.active }, onScreen, held) { active, on, kept -> active && (on || kept) }
                .distinctUntilChanged()
                .collectLatest { record ->
                    GpsSession.workoutsLog =
                        if (record && TestCentre.from(context).active(TestDomain.WORKOUTS)) {
                            { line -> ble().externalLog(line, TestDomain.WORKOUTS) }
                        } else {
                            null
                        }
                    // Fails safe: without the permission or a provider the stream just ends.
                    if (record) runCatching { LocationTracker(context).stream().collect { GpsSession.append(it) } }
                }
        }
    }

    fun setOnScreen(visible: Boolean) { onScreen.value = visible }

    fun keepOffScreen(keep: Boolean) { held.value = keep }
}
