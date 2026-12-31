package app.bleapp.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedMetricsTest {
    @Test
    fun pingSummaryAndLoss() {
        val s = SpeedMetrics.summarizePing(listOf(30, 50, 40), sent = 5)
        assertEquals(5, s.sent)
        assertEquals(3, s.received)
        assertEquals(30, s.minMs)
        assertEquals(40, s.avgMs)
        assertEquals(50, s.maxMs)
        assertEquals(40, s.lossPercent)
        assertEquals(0, SpeedMetrics.summarizePing(emptyList(), sent = 5).avgMs)
    }

    @Test
    fun formatsRatesCleanly() {
        assertEquals("0 B/s", SpeedMetrics.formatByteRate(0))
        assertEquals("512 B/s", SpeedMetrics.formatByteRate(512))
        assertEquals("45.6 KB/s", SpeedMetrics.formatByteRate(45_600))
        assertEquals("120 KB/s", SpeedMetrics.formatByteRate(120_000))
        assertEquals("1.25 MB/s", SpeedMetrics.formatByteRate(1_250_000))
        assertEquals("0 bps", SpeedMetrics.formatBitsRate(0))
        assertEquals("365 kbps", SpeedMetrics.formatBitsRate(45_600))
        assertEquals("1.00 Mbps", SpeedMetrics.formatBitsRate(125_000))
        assertEquals("512 B", SpeedMetrics.formatBytes(512))
        assertEquals("125.0 KB", SpeedMetrics.formatBytes(125_000))
    }

    @Test
    fun slidingMeterComputesWindowRateAndDecays() {
        val m = SlidingRateMeter(windowMs = 2000L)
        m.onTx(1000)
        assertEquals(0L to 0L, m.rates(nowMs = 100))
        m.onTx(49_000)
        m.onRx(10_000)
        val (tx1, rx1) = m.rates(nowMs = 1100)
        assertEquals(49_000L, tx1)
        assertEquals(10_000L, rx1)
        val (txIdle, _) = m.rates(nowMs = 4000)
        assertEquals(0L, txIdle)
        m.reset()
        assertEquals(0L to 0L, m.rates(nowMs = 4500))
    }

    @Test
    fun deliveryPercentClamped() {
        assertEquals(0, SpeedMetrics.deliveryPercent(0, 10))
        assertEquals(80, SpeedMetrics.deliveryPercent(100, 80))
        assertEquals(100, SpeedMetrics.deliveryPercent(100, 120))
        assertTrue(SpeedMetrics.deliveryPercent(100, -5) == 0)
    }
}
