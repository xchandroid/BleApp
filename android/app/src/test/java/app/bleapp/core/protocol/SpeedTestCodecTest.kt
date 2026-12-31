package app.bleapp.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedTestCodecTest {
    @Test
    fun pingPongRoundTrip() {
        val ping = SpeedTestCodec.decode(SpeedTestCodec.encodePing(42, 123456789L))
        assertEquals(SpeedTestCodec.Message.Ping(42, 123456789L), ping)
        val pong = SpeedTestCodec.decode(SpeedTestCodec.encodePong(42, 123456789L))
        assertEquals(SpeedTestCodec.Message.Pong(42, 123456789L), pong)
    }

    @Test
    fun burstRoundTrip() {
        for (size in listOf(449, SpeedTestCodec.BURST_DATA_MAX_BYTES, 64)) {
            val data = ByteArray(size) { (it % 251).toByte() }
            val decoded = SpeedTestCodec.decode(SpeedTestCodec.encodeBurst(7, 123, data))
            assertEquals(SpeedTestCodec.Message.Burst(7, 123, data), decoded)
        }
    }

    @Test
    fun endAndReportRoundTrip() {
        val end = SpeedTestCodec.Message.BurstEnd(99, 120, 245000, 5020)
        assertEquals(end, SpeedTestCodec.decode(SpeedTestCodec.encodeBurstEnd(end)))
        val report = SpeedTestCodec.Message.BurstReport(99, 118, 240700, 5130)
        assertEquals(report, SpeedTestCodec.decode(SpeedTestCodec.encodeBurstReport(report)))
    }

    @Test
    fun startBurstRoundTrip() {
        val msg = SpeedTestCodec.Message.StartBurst(123456, 4000)
        assertEquals(msg, SpeedTestCodec.decode(SpeedTestCodec.encodeStartBurst(msg)))
    }

    @Test
    fun rejectsMalformedPayloads() {
        assertNull(
            SpeedTestCodec.decode(
                ByteArray(SpeedTestCodec.START_BURST_PAYLOAD_BYTES - 1).apply { this[0] = 6 },
            ),
        )
        try {
            SpeedTestCodec.encodeStartBurst(SpeedTestCodec.Message.StartBurst(0, 4000))
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        try {
            SpeedTestCodec.encodeStartBurst(SpeedTestCodec.Message.StartBurst(1, 500))
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        assertNull(SpeedTestCodec.decode(ByteArray(0)))
        assertNull(SpeedTestCodec.decode(byteArrayOf(0x09, 1, 2, 3)))
        assertNull(SpeedTestCodec.decode(ByteArray(12)))
        assertNull(SpeedTestCodec.decode(ByteArray(SpeedTestCodec.BURST_HEADER_BYTES).apply { this[0] = 3 }))
        assertNull(SpeedTestCodec.decode(ByteArray(SpeedTestCodec.BURST_HEADER_BYTES + SpeedTestCodec.BURST_DATA_MAX_BYTES + 1).apply { this[0] = 3 }))

        val badEnd = SpeedTestCodec.encodeBurstEnd(SpeedTestCodec.Message.BurstEnd(1, 1, 100, 50))
        badEnd[4] = 0
        badEnd[5] = 0
        badEnd[6] = 0
        badEnd[7] = 0
        assertNull(SpeedTestCodec.decode(badEnd))

        assertNull(SpeedTestCodec.decode(SpeedTestCodec.encodePing(0, 10L)))
        try {
            SpeedTestCodec.encodeBurst(0, 0, ByteArray(64))
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        try {
            SpeedTestCodec.encodeBurst(1, 0, ByteArray(0))
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
