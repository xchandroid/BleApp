package app.bleapp.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpusPcmTest {
    @Test
    fun opusHeadMatchesRfcLayout() {
        val head = OpusPcm.buildOpusHead(312)
        assertEquals(19, head.size)
        assertEquals("OpusHead", String(head, 0, 8, Charsets.US_ASCII))
        assertEquals(1, head[8].toInt())
        assertEquals(1, head[9].toInt())
        assertEquals(312, (head[10].toInt() and 0xFF) or ((head[11].toInt() and 0xFF) shl 8))
        assertEquals(48000, (head[12].toInt() and 0xFF) or ((head[13].toInt() and 0xFF) shl 8))
    }

    @Test
    fun pcmShortsToBytesWritesLittleEndian() {
        val bytes = ByteArray(8)
        OpusPcm.pcm16ShortsToBytes(shortArrayOf(0x1234, -1, Short.MIN_VALUE, Short.MAX_VALUE), bytes)
        assertEquals(0x34.toByte(), bytes[0])
        assertEquals(0x12.toByte(), bytes[1])
        assertEquals(0xFF.toByte(), bytes[2])
        assertEquals(0xFF.toByte(), bytes[3])
        assertEquals(0x00.toByte(), bytes[4])
        assertEquals(0x80.toByte(), bytes[5])
        assertEquals(0xFF.toByte(), bytes[6])
        assertEquals(0x7F.toByte(), bytes[7])
    }

    @Test
    fun frameConstantsAreFullband20ms() {
        assertEquals(48_000, OpusPcm.SAMPLE_RATE)
        assertEquals(960, OpusPcm.FRAME_SAMPLES)
        assertEquals(1920, OpusPcm.FRAME_PCM_BYTES)
    }

    @Test
    fun decodeTargetMonoKeepsSamplesExact() {
        val pcm = shortArrayOf(-12345, 0, 12345, 32767)
        val bytes = OpusPcm.pcm16ShortsToBytes(pcm, ByteArray(8))
        val out = OpusPcm.decodePcmMono(bytes, bytes.size, 16000, 1, 16000)
        assertTrue(pcm.contentEquals(out))
        val pcm48 = ShortArray(960) { it.toShort() }
        val b48 = OpusPcm.pcm16ShortsToBytes(pcm48, ByteArray(1920))
        val out48 = OpusPcm.decodePcmMono(b48, b48.size, 48000, 1)
        assertTrue(pcm48.contentEquals(out48))
    }

    @Test
    fun decode48kMonoDownsamplesThreeToOneWhenTarget16k() {
        val pcm = ShortArray(960) { i -> (if (i % 3 == 0) 3000 else if (i % 3 == 1) 6000 else 9000).toShort() }
        val bytes = OpusPcm.pcm16ShortsToBytes(pcm, ByteArray(1920))
        val out = OpusPcm.decodePcmMono(bytes, bytes.size, 48000, 1, 16000)
        assertEquals(320, out.size)
        assertEquals(6000.toShort(), out[0])
        assertEquals(6000.toShort(), out[319])
    }

    @Test
    fun decode48kStereoAveragesChannelsBeforeResample() {
        val pcm = ShortArray(960 * 2)
        for (i in 0 until 960) {
            pcm[i * 2] = 2000
            pcm[i * 2 + 1] = 6000
        }
        val bytes = OpusPcm.pcm16ShortsToBytes(pcm, ByteArray(pcm.size * 2))
        val out = OpusPcm.decodePcmMono(bytes, bytes.size, 48000, 2, 16000)
        assertEquals(320, out.size)
        assertEquals(4000.toShort(), out[100])
        val direct = OpusPcm.decodePcmMono(bytes, bytes.size, 48000, 2)
        assertEquals(960, direct.size)
        assertEquals(4000.toShort(), direct[500])
    }
}
