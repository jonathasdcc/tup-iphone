package com.noop.ble

/**
 * How NOOP gets the strap's data while its own screen is closed.
 *
 * Neither keeps the app running, see [LinkKeeper]. Some WHOOP 4.0 straps bank no heart rate in their history (layout v25),
 * and there the short scheduled connections of AUTO also record the live reading; see [StrapSync].
 */
enum class SyncMode {
    /** Connect on a schedule, drain the strap, let go. No ongoing notification. */
    AUTO,

    /** Only connect while the app is on screen. */
    ON_OPEN;

    companion object {
        fun parse(name: String?): SyncMode = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/**
 * Decides when a drain is finished, from one observation per second.
 *
 * A single idle reading is not enough: between back-to-back offload passes, and between an offload and the
 * scoring pass it triggers, the client is briefly idle with work still to come.
 */
class DrainSettle(
    private val quietSeconds: Int = 8,
    private val neverStartedSeconds: Int = 25,
) {
    /** True once an offload or scoring pass was seen. */
    var sawWork = false
        private set
    private var quiet = 0

    /** Feed one reading; true once the strap has been drained (or never had anything to say). */
    fun observe(busy: Boolean): Boolean {
        if (busy) {
            sawWork = true
            quiet = 0
            return false
        }
        quiet += 1
        return quiet >= if (sawWork) quietSeconds else neverStartedSeconds
    }
}
