package com.noop.ui

import android.content.Context

/** The night window kept from the old quiet hours; the strap client still reads it for overnight HRV capture. */
internal object NotifPrefs {
    const val QUIET_START = "notif.quietStartMinutes"
    const val QUIET_END = "notif.quietEndMinutes"

    fun getInt(ctx: Context, key: String, default: Int) =
        ctx.applicationContext.getSharedPreferences("noop_notif_prefs", Context.MODE_PRIVATE).getInt(key, default)
}
