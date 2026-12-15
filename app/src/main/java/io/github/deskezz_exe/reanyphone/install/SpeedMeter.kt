package io.github.deskezz_exe.reanyphone.install

/** Average speed over the last few seconds, steady enough to show and to estimate the time left. */
class SpeedMeter(private val windowMs: Long = 8_000) {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    /** Records that [bytes] in total have arrived by [timeMs]; returns bytes per second once it is known. */
    fun add(timeMs: Long, bytes: Long): Long? {
        samples.addLast(timeMs to bytes)
        while (samples.size > 2 && timeMs - samples[1].first >= windowMs) samples.removeFirst()
        val (firstTime, firstBytes) = samples.first()
        val elapsed = timeMs - firstTime
        return if (elapsed < MIN_ELAPSED_MS) null else (bytes - firstBytes).coerceAtLeast(0) * 1000 / elapsed
    }

    fun reset() = samples.clear()

    private companion object {
        const val MIN_ELAPSED_MS = 1_000L
    }
}
