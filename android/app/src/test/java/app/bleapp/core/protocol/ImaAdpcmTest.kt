package app.bleapp.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ImaAdpcmTest {
    @Test
    fun `silence roundtrips near zero`() {
        val silence = ShortArray(ImaAdpcm.FRAME_SAMPLES) { 0 }
        val encoded = ImaAdpcm.encodeFrame(silence)
        assertEquals(ImaAdpcm.FRAME_BYTES, encoded.size)
        val decoded = ShortArray(ImaAdpcm.FRAME_SAMPLES)
        assertTrue(ImaAdpcm.decodeFrame(encoded, decoded))
        assertEquals(0, decoded[0].toInt())
        assertTrue(decoded.all { abs(it.toInt()) <= 8 })
    }

    @Test
    fun `sine wave roundtrips with low error and exact first sample`() {
        val samples = ShortArray(ImaAdpcm.FRAME_SAMPLES) { i ->
            (sin(2 * PI * 800.0 * i / ImaAdpcm.SAMPLE_RATE) * 12000).toInt().toShort()
        }
        val encoded = ImaAdpcm.encodeFrame(samples, initialStepIndex = 16)
        val decoded = ShortArray(ImaAdpcm.FRAME_SAMPLES)
        assertTrue(ImaAdpcm.decodeFrame(encoded, decoded))
        assertEquals(samples[0], decoded[0])
        val meanAbsError = samples.indices.map { abs(samples[it].toInt() - decoded[it].toInt()) }.average()
        assertTrue("expected MAE < 1200 but was $meanAbsError", meanAbsError < 1200.0)
    }

    @Test
    fun `consecutive frames are self contained`() {
        val pcm = ShortArray(ImaAdpcm.FRAME_SAMPLES * 4) { i ->
            ((sin(2 * PI * 300.0 * i / ImaAdpcm.SAMPLE_RATE) * 18000) + (i % 17) * 50).toInt().toShort()
        }
        for (frameIdx in 0 until 4) {
            val offset = frameIdx * ImaAdpcm.FRAME_SAMPLES
            val frame = pcm.copyOfRange(offset, offset + ImaAdpcm.FRAME_SAMPLES)
            val encoded = ImaAdpcm.encodeFrame(frame)
            val decoded = ShortArray(ImaAdpcm.FRAME_SAMPLES)
            assertTrue(ImaAdpcm.decodeFrame(encoded, decoded))
            assertEquals(frame[0], decoded[0])
        }
    }

    @Test
    fun `extreme amplitudes clamp and track sustained levels`() {
        val high = ShortArray(ImaAdpcm.FRAME_SAMPLES) { Short.MAX_VALUE }
        val highEncoded = ImaAdpcm.encodeFrame(high)
        val decodedHigh = ShortArray(ImaAdpcm.FRAME_SAMPLES)
        assertTrue(ImaAdpcm.decodeFrame(highEncoded, decodedHigh))
        assertEquals(Short.MAX_VALUE.toInt(), decodedHigh[0].toInt())
        assertEquals(Short.MAX_VALUE.toInt(), decodedHigh.last().toInt())

        val low = ShortArray(ImaAdpcm.FRAME_SAMPLES) { Short.MIN_VALUE }
        val lowEncoded = ImaAdpcm.encodeFrame(low)
        val decodedLow = ShortArray(ImaAdpcm.FRAME_SAMPLES)
        assertTrue(ImaAdpcm.decodeFrame(lowEncoded, decodedLow))
        assertEquals(Short.MIN_VALUE.toInt(), decodedLow[0].toInt())
        assertEquals(Short.MIN_VALUE.toInt(), decodedLow.last().toInt())
    }

    @Test
    fun `invalid frames are rejected`() {
        val pcm = ShortArray(ImaAdpcm.FRAME_SAMPLES) { 100 }
        assertTrue(runCatching { ImaAdpcm.encodeFrame(ShortArray(10)) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { ImaAdpcm.encodeFrame(pcm, initialStepIndex = 99) }.exceptionOrNull() is IllegalArgumentException)

        val encoded = ImaAdpcm.encodeFrame(pcm)
        val out = ShortArray(ImaAdpcm.FRAME_SAMPLES)
        assertFalse(ImaAdpcm.decodeFrame(encoded.copyOf(encoded.size - 1), out))
        assertFalse(ImaAdpcm.decodeFrame(ByteArray(ImaAdpcm.FRAME_BYTES), ShortArray(10)))
        val badIndex = encoded.copyOf().also { it[2] = 120 }
        assertFalse(ImaAdpcm.decodeFrame(badIndex, out))
    }
}
