package app.bleapp.core.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCodecTest {
    @Test
    fun `multi part roundtrip reassembles exact audio`() {
        val audio = ByteArray(5001) { (it % 251).toByte() }
        val slices = VoiceCodec.splitAudio(audio)
        assertEquals(3, slices.size)
        val rebuilt = slices.mapIndexed { index, slice ->
            val encoded = VoiceCodec.encodePart(
                VoiceCodec.PartHeader(77, index, slices.size, audio.size, 3200),
                slice,
            )
            val decoded = VoiceCodec.decodePart(encoded)
            assertNotNull(decoded)
            decoded!!.first.partIndex to decoded.second
        }.sortedBy { it.first }.fold(ByteArray(0)) { acc, pair -> acc + pair.second }
        assertArrayEquals(audio, rebuilt)
    }

    @Test
    fun `single byte and max audio boundaries split cleanly`() {
        val tiny = byteArrayOf(1)
        assertEquals(1, VoiceCodec.splitAudio(tiny).size)

        val max = ByteArray(VoiceCodec.MAX_AUDIO_BYTES)
        val parts = VoiceCodec.splitAudio(max)
        assertEquals(VoiceCodec.MAX_PARTS, parts.size)
        val last = VoiceCodec.PartHeader(1, parts.lastIndex, parts.size, max.size, 10000)
        assertEquals(VoiceCodec.HEADER_SIZE + VoiceCodec.PART_AUDIO_BYTES, VoiceCodec.encodePart(last, parts.last()).size)
    }

    @Test
    fun `invalid encode headers and slices are rejected`() {
        val badHeaders = listOf(
            VoiceCodec.PartHeader(0, 0, 1, 100, 1000),
            VoiceCodec.PartHeader(1, 0, 0, 100, 1000),
            VoiceCodec.PartHeader(1, 0, VoiceCodec.MAX_PARTS + 1, 100, 1000),
            VoiceCodec.PartHeader(1, 2, 2, 100, 1000),
            VoiceCodec.PartHeader(1, 0, 1, 0, 1000),
            VoiceCodec.PartHeader(1, 0, 1, VoiceCodec.MAX_AUDIO_BYTES + 1, 1000),
            VoiceCodec.PartHeader(1, 0, 1, 100, VoiceCodec.MIN_DURATION_MS - 1),
            VoiceCodec.PartHeader(1, 0, 1, 100, VoiceCodec.MAX_DURATION_MS + 1),
        )
        badHeaders.forEach { header ->
            runCatching { VoiceCodec.encodePart(header, byteArrayOf(1)) }
                .onSuccess { throw AssertionError("expected failure for $header") }
        }
        runCatching { VoiceCodec.encodePart(VoiceCodec.PartHeader(1, 0, 1, 100, 1000), ByteArray(0)) }
            .onSuccess { throw AssertionError("expected failure for empty slice") }
        runCatching { VoiceCodec.splitAudio(ByteArray(0)) }
            .onSuccess { throw AssertionError("expected failure for empty audio") }
        runCatching { VoiceCodec.splitAudio(ByteArray(VoiceCodec.MAX_AUDIO_BYTES + 1)) }
            .onSuccess { throw AssertionError("expected failure for oversized audio") }
    }

    @Test
    fun `decode rejects malformed plaintext payloads`() {
        val valid = VoiceCodec.encodePart(VoiceCodec.PartHeader(5, 0, 1, 10, 1000), byteArrayOf(9))
        assertEquals(17, valid.size)
        assertNull(VoiceCodec.decodePart(ByteArray(16)))
        assertNull(VoiceCodec.decodePart(ByteArray(17).apply { this[3] = 0 }))
        assertNull(VoiceCodec.decodePart(ByteArray(VoiceCodec.HEADER_SIZE + VoiceCodec.PART_AUDIO_BYTES + 1)))
    }

    @Test
    fun `60 second voice budget fits part count and codec limits`() {
        val maxParts = (VoiceCodec.MAX_AUDIO_BYTES + VoiceCodec.PART_AUDIO_BYTES - 1) / VoiceCodec.PART_AUDIO_BYTES
        assertEquals(VoiceCodec.MAX_PARTS, maxParts)
        assertEquals(160, maxParts)
        val sixtySec = ByteArray(232 * 1024) { (it % 199).toByte() }
        val slices = VoiceCodec.splitAudio(sixtySec)
        val totalBytes = slices.mapIndexed { index, slice ->
            val encoded = VoiceCodec.encodePart(
                VoiceCodec.PartHeader(99, index, slices.size, sixtySec.size, 60000),
                slice,
            )
            val (header, decodedSlice) = VoiceCodec.decodePart(encoded)!!
            assertEquals(60000, header.durationMs)
            decodedSlice.size
        }.sum()
        assertEquals(sixtySec.size, totalBytes)
    }

    @Test
    fun `voice frame type fits protocol type byte`() {
        assertEquals(0x06, FrameProtocol.Type.VOICE)
        val frame = FrameProtocol.encode(FrameProtocol.Frame(FrameProtocol.Type.VOICE, 9, ByteArray(100)))
        assertEquals(0x06.toByte(), frame[3])
    }
}
