package app.bleapp.core.model

import java.util.Locale

data class PingStats(
    val sent: Int,
    val received: Int,
    val minMs: Long,
    val avgMs: Long,
    val maxMs: Long,
) {
    val lossPercent: Int get() = if (sent <= 0) 0 else ((sent - received).coerceAtLeast(0) * 100) / sent
}

data class SpeedTestResult(
    val senderBytesPerSec: Long,
    val receiverBytesPerSec: Long,
    val deliveryPercent: Int,
    val sentBytes: Long,
    val receivedBytes: Long,
    val durationMs: Long,
)

object SpeedMetrics {
    fun summarizePing(rtts: List<Long>, sent: Int): PingStats {
        require(sent >= 0) { "sent must be >= 0" }
        if (rtts.isEmpty()) return PingStats(sent = sent, received = 0, minMs = 0, avgMs = 0, maxMs = 0)
        return PingStats(
            sent = sent,
            received = rtts.size.coerceAtMost(sent),
            minMs = rtts.min(),
            avgMs = rtts.average().toLong(),
            maxMs = rtts.max(),
        )
    }

    fun formatByteRate(bytesPerSec: Long): String {
        val v = bytesPerSec.coerceAtLeast(0)
        return when {
            v < 1000L -> "$v B/s"
            v < 100_000L -> String.format(Locale.US, "%.1f KB/s", v / 1000.0)
            v < 1_000_000L -> String.format(Locale.US, "%.0f KB/s", v / 1000.0)
            else -> String.format(Locale.US, "%.2f MB/s", v / 1_000_000.0)
        }
    }

    fun formatBytes(bytes: Long): String {
        val v = bytes.coerceAtLeast(0)
        return when {
            v < 1000L -> "$v B"
            v < 1_000_000L -> String.format(Locale.US, "%.1f KB", v / 1000.0)
            else -> String.format(Locale.US, "%.2f MB", v / 1_000_000.0)
        }
    }

    fun formatBitsRate(bytesPerSec: Long): String {
        val bits = bytesPerSec.coerceAtLeast(0) * 8.0
        return when {
            bits < 1000.0 -> "${bits.toLong()} bps"
            bits < 1_000_000.0 -> String.format(Locale.US, "%.0f kbps", bits / 1000.0)
            else -> String.format(Locale.US, "%.2f Mbps", bits / 1_000_000.0)
        }
    }

    fun deliveryPercent(sentFrames: Int, receivedFrames: Int): Int {
        if (sentFrames <= 0) return 0
        return (receivedFrames.coerceIn(0, sentFrames) * 100L / sentFrames).toInt()
    }
}

/**
 * Sliding-window link throughput meter over cumulative byte counters.
 * `nowMs` is injected for deterministic testing (SystemClock.elapsedRealtime in production).
 */
class SlidingRateMeter(private val windowMs: Long = 2000L) {
    private data class Sample(val atMs: Long, val totalTx: Long, val totalRx: Long)

    private var totalTx = 0L
    private var totalRx = 0L
    private val samples = ArrayDeque<Sample>()

    fun onTx(bytes: Int) {
        if (bytes > 0) totalTx += bytes
    }

    fun onRx(bytes: Int) {
        if (bytes > 0) totalRx += bytes
    }

    fun rates(nowMs: Long): Pair<Long, Long> {
        samples.addLast(Sample(nowMs, totalTx, totalRx))
        while (samples.size > 1 && nowMs - samples.first().atMs > windowMs) {
            samples.removeFirst()
        }
        val anchor = samples.first()
        val spanMs = nowMs - anchor.atMs
        if (spanMs < 200L || nowMs < anchor.atMs) return 0L to 0L
        val txRate = ((totalTx - anchor.totalTx).coerceAtLeast(0)) * 1000L / spanMs
        val rxRate = ((totalRx - anchor.totalRx).coerceAtLeast(0)) * 1000L / spanMs
        return txRate to rxRate
    }

    fun reset() {
        totalTx = 0L
        totalRx = 0L
        samples.clear()
    }
}
