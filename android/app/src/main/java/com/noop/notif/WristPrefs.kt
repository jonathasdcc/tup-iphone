package com.noop.notif

import android.content.Context
import com.noop.notif.WristRules.Force
import com.noop.notif.WristRules.Rhythm
import com.noop.notif.WristRules.TapAction

/** What the person chose for calls and messages on the wrist. Everything is off until turned on. */
internal object WristPrefs {
    private const val APPS = "apps"
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("tup_wrist", Context.MODE_PRIVATE)
    private fun flag(c: Context, key: String, base: Boolean) = p(c).getBoolean(key, base)
    private fun put(c: Context, key: String, v: Boolean) = p(c).edit().putBoolean(key, v).apply()
    private inline fun <reified T : Enum<T>> pick(c: Context, key: String, base: T): T =
        p(c).getString(key, null)?.let { saved -> enumValues<T>().firstOrNull { it.name == saved } } ?: base
    private fun put(c: Context, key: String, v: Enum<*>) = p(c).edit().putString(key, v.name).apply()

    fun calls(c: Context) = flag(c, "calls", false)
    fun setCalls(c: Context, on: Boolean) = put(c, "calls", on)
    fun messages(c: Context) = flag(c, "messages", false)
    fun setMessages(c: Context, on: Boolean) = put(c, "messages", on)
    fun any(c: Context) = calls(c) || messages(c)

    fun rhythm(c: Context) = pick(c, "callRhythm", Rhythm.NORMAL)
    fun setRhythm(c: Context, v: Rhythm) = put(c, "callRhythm", v)
    fun callForce(c: Context) = pick(c, "callForce", Force.MEDIUM)
    fun setCallForce(c: Context, v: Force) = put(c, "callForce", v)
    fun tapAction(c: Context) = pick(c, "callTap", TapAction.DECLINE)
    fun setTapAction(c: Context, v: TapAction) = put(c, "callTap", v)

    fun messageTaps(c: Context) = p(c).getInt("messageTaps", 1).coerceIn(1, 3)
    fun setMessageTaps(c: Context, v: Int) = p(c).edit().putInt("messageTaps", v).apply()
    fun messageForce(c: Context) = pick(c, "messageForce", Force.LIGHT)
    fun setMessageForce(c: Context, v: Force) = put(c, "messageForce", v)

    val WHATSAPP = setOf("com.whatsapp", "com.whatsapp.w4b")
    fun apps(c: Context): Set<String> = p(c).getStringSet(APPS, null)?.toSet() ?: WHATSAPP
    fun setApps(c: Context, v: Set<String>) = p(c).edit().putStringSet(APPS, v).apply()

    fun onlyWithoutWatch(c: Context) = flag(c, "withoutWatch", true)
    fun setOnlyWithoutWatch(c: Context, on: Boolean) = put(c, "withoutWatch", on)
    /** The watch that was picked by hand; null = find it. */
    fun watch(c: Context): String? = p(c).getString("watch", null)
    fun setWatch(c: Context, address: String?) = p(c).edit().putString("watch", address).apply()
    fun respectQuiet(c: Context) = flag(c, "respectQuiet", true)
    fun setRespectQuiet(c: Context, on: Boolean) = put(c, "respectQuiet", on)
    fun onlyLocked(c: Context) = flag(c, "onlyLocked", true)
    fun setOnlyLocked(c: Context, on: Boolean) = put(c, "onlyLocked", on)
}
