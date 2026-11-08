package app.wakeupjh

/** Fraction of grid cells whose luma changed; no frames leave memory. */
class MotionDetector(private val pixelDelta: Int = 20) {
    private var previous: ByteArray? = null
    fun score(frame: ByteArray): Double? {
        require(frame.isNotEmpty())
        val old = previous
        previous = frame.copyOf()
        if (old == null || old.size != frame.size) return null
        var changed = 0
        for (i in frame.indices) {
            if (kotlin.math.abs((frame[i].toInt() and 255) - (old[i].toInt() and 255)) >= pixelDelta) changed++
        }
        return changed.toDouble() / frame.size
    }
}
