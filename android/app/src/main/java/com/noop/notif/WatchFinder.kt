package com.noop.notif

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import com.noop.ui.NoopPrefs

/** Is the person's watch connected to this phone right now? Asked once per alert; nothing listens in between. */
@SuppressLint("MissingPermission")
internal object WatchFinder {
    class Paired(val address: String, val name: String, val looksLikeWatch: Boolean)
    enum class State { NO_WATCH, CONNECTED, AWAY, UNKNOWN }
    class Found(val name: String?, val state: State)

    private val NAME = Regex("watch|gear s|gear sport|gear fit|amazfit|garmin|fitbit|mi band|smart band|galaxy fit", RegexOption.IGNORE_CASE)

    fun looksLikeWatch(name: String?, deviceClass: Int?): Boolean =
        deviceClass == BluetoothClass.Device.WEARABLE_WRIST_WATCH || name != null && NAME.containsMatchIn(name)

    private fun devices(c: Context): List<BluetoothDevice> {
        val strap = NoopPrefs.lastDevice(c)?.first
        return runCatching {
            c.getSystemService(BluetoothManager::class.java).adapter.bondedDevices.orEmpty()
                .filter { !it.address.equals(strap, ignoreCase = true) && it.name?.startsWith("WHOOP", ignoreCase = true) != true }
        }.getOrDefault(emptyList())
    }

    fun paired(c: Context): List<Paired> = devices(c)
        .map { Paired(it.address, it.name ?: it.address, looksLikeWatch(it.name, it.bluetoothClass?.deviceClass)) }
        .sortedWith(compareByDescending<Paired> { it.looksLikeWatch }.thenBy { it.name })

    fun look(c: Context): Found {
        val all = devices(c)
        val picked = WristPrefs.watch(c)
        val mine = all.filter { it.address == picked }
            .ifEmpty { all.filter { looksLikeWatch(it.name, it.bluetoothClass?.deviceClass) } }
        if (mine.isEmpty()) return Found(null, State.NO_WATCH)
        val seen = mine.map { it to connected(c, it) }
        seen.firstOrNull { it.second == true }?.let { return Found(it.first.name, State.CONNECTED) }
        return Found(mine.first().name, if (seen.any { it.second == null }) State.UNKNOWN else State.AWAY)
    }

    /** Null when this phone will not say. Android offers no public call for a watch, which is no headset. */
    private fun connected(c: Context, device: BluetoothDevice): Boolean? {
        val low = runCatching {
            c.getSystemService(BluetoothManager::class.java).getConnectedDevices(BluetoothProfile.GATT).any { it.address == device.address }
        }.getOrDefault(false)
        if (low) return true
        return runCatching { BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as Boolean }.getOrNull()
    }
}
