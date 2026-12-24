package com.noop.notif

/** How a call or a message feels on the wrist. Every buzz is the strap's own fixed pattern, so only its weight and spacing vary. */
internal object WristRules {
    /** [loops] stacked in one buzz: light, medium, strong. */
    enum class Force(val loops: Int, val spacingMs: Long) { LIGHT(1, 650), MEDIUM(2, 1_000), STRONG(3, 1_500) }

    /** A call is a group of buzzes, silence, and again. */
    enum class Rhythm(val taps: Int, val pauseMs: Long) { CALM(2, 3_500), NORMAL(3, 2_500), FAST(4, 1_600) }

    /** What tapping the strap twice does while it rings. */
    enum class TapAction { DECLINE, SILENCE, NOTHING }

    /** The strap is not listening for taps while its own motor runs: the shaking could pass for one. */
    const val TAP_DEAF_MS = 250L

    /** Messages that come together are one buzz. */
    const val MESSAGE_GAP_MS = 30_000L

    /** A buzz for a message that arrived long ago says nothing. */
    const val MESSAGE_WAIT_MS = 20_000L

    /** Longer than any phone rings; the way out when nobody says that the call is over. */
    const val LONGEST_RING_MS = 60_000L

    /** After [MISSES] tries in a row without finding the strap, messages stop looking for it for a while. */
    const val MISSES = 2
    const val AWAY_MS = 10 * 60_000L

    /** What is read of a notification. Never its title, its text or who sent it. */
    data class Note(
        val app: String,
        val key: String,
        val category: String?,
        val whenMs: Long,
        val ongoing: Boolean,
        val service: Boolean,
        val summary: Boolean,
        val autoCancel: Boolean,
        /** It may take the whole screen, as a ringing call does. */
        val fullScreen: Boolean,
        val buttons: Int,
        /** Android's own mark on a call: 1 ringing, 2 in progress, 3 being screened. */
        val callType: Int?,
        val progress: Boolean = false,
    )

    val CALL_APPS = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.instagram.android", "com.facebook.orca",
        "org.thoughtcrime.securesms", "com.microsoft.teams", "us.zoom.videomeetings", "com.google.android.apps.tachyon",
        "com.google.android.apps.meetings", "com.discord",
    )

    fun ringing(n: Note): Boolean {
        if (n.app !in CALL_APPS || n.summary) return false
        n.callType?.takeIf { it != 0 }?.let { return it == 1 }
        return n.category == "call" && (n.fullScreen || n.buttons >= 2 && !n.autoCancel)
    }

    fun message(n: Note): Boolean =
        !n.ongoing && !n.service && !n.summary && !n.progress && n.callType == null && (n.category == null || n.category == "msg")

    /** Tells a new message from the same one shown again, and keeps a burst to one buzz. */
    class MessageGate {
        private val seen = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, Long>) = size > 200
        }
        private var last: Long? = null

        fun isNew(n: Note): Boolean {
            val before = seen[n.key]
            if (before != null && n.whenMs <= before) return false
            seen[n.key] = n.whenMs
            return true
        }

        fun mayBuzz(now: Long): Boolean {
            last?.let { if (now - it in 0 until MESSAGE_GAP_MS) return false }
            last = now
            return true
        }
    }
}
