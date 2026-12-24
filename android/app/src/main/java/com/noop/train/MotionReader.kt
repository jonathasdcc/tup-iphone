package com.noop.train

/** One second of wrist movement: 25 readings of six numbers, gravity units first, then turn rate. */
class MotionSecond(val second: Long, val values: FloatArray) {
    val size: Int get() = values.size / MotionReader.CHANNELS
}

/**
 * Reads the live movement packets of the WHOOP 4.0 (docs/PROTOCOL_SENSORS.md, type 43): one second each,
 * 100 readings a second from the accelerometer and the gyroscope. Four are averaged into one, because arms do
 * not move at 100 times a second.
 */
object MotionReader {
    const val RATE = 25
    const val CHANNELS = 6
    const val PACKET_TYPE = 43
    /** Declared length of the movement variant. The optical one declares 1,928 and is of no use here. */
    private val MOTION_LENGTH = 1920..1926
    private const val HEADER = 4
    private const val SECOND_AT = 15
    private val AXES = intArrayOf(89, 289, 489, 692, 892, 1092)
    private const val SAMPLES = 100
    private const val EACH = SAMPLES / RATE
    private const val ACCEL_UNIT = 1f / 4096f
    private const val GYRO_UNIT = 2000f / 32768f

    fun isMotion(frame: ByteArray): Boolean = frame.size > HEADER && (frame[HEADER].toInt() and 0xFF) == PACKET_TYPE

    fun read(frame: ByteArray): MotionSecond? {
        if (!isMotion(frame)) return null
        val declared = (frame[1].toInt() and 0xFF) or ((frame[2].toInt() and 0xFF) shl 8)
        if (declared !in MOTION_LENGTH || frame.size < AXES.last() + SAMPLES * 2) return null
        val out = FloatArray(RATE * CHANNELS)
        for (axis in 0 until CHANNELS) {
            val unit = if (axis < 3) ACCEL_UNIT else GYRO_UNIT
            for (i in 0 until RATE) {
                var sum = 0
                for (k in 0 until EACH) sum += i16(frame, AXES[axis] + (i * EACH + k) * 2)
                out[i * CHANNELS + axis] = sum.toFloat() / EACH * unit
            }
        }
        return MotionSecond(u32(frame, SECOND_AT), out)
    }

    private fun i16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or (b[at + 1].toInt() shl 8)
    private fun u32(b: ByteArray, at: Int): Long =
        (0..3).fold(0L) { v, i -> v or ((b[at + i].toLong() and 0xFF) shl (8 * i)) }
}

/** The movement since the last set, kept in memory only. Written from the Bluetooth thread, read when a set ends. */
class MotionBuffer(private val keepSeconds: Int = 240) {
    private val seconds = ArrayDeque<Pair<Long, MotionSecond>>()

    @Synchronized fun add(second: MotionSecond, nowMs: Long) {
        seconds.addLast(nowMs to second)
        while (seconds.size > keepSeconds) seconds.removeFirst()
    }

    @Synchronized fun clear() = seconds.clear()
    @Synchronized fun lastAt(): Long = seconds.lastOrNull()?.first ?: 0L

    /** Everything that arrived from [fromMs] on, lost seconds filled with stillness. Null when most of it is missing. */
    @Synchronized fun since(fromMs: Long): FloatArray? {
        val got = seconds.filter { it.first >= fromMs }.map { it.second }
        if (got.size < 4) return null
        val out = ArrayList<FloatArray>()
        var previous: MotionSecond? = null
        var missing = 0
        for (s in got) {
            val gap = previous?.let { (s.second - it.second - 1).coerceIn(0, 30).toInt() } ?: 0
            missing += gap
            previous?.let { p ->
                val still = p.values.copyOfRange(p.values.size - MotionReader.CHANNELS, p.values.size)
                repeat(gap) { out += FloatArray(p.values.size) { i -> still[i % MotionReader.CHANNELS] } }
            }
            out += s.values
            previous = s
        }
        if (missing > got.size / 3) return null
        val all = FloatArray(out.sumOf { it.size })
        var at = 0
        for (v in out) { v.copyInto(all, at); at += v.size }
        return all
    }
}
