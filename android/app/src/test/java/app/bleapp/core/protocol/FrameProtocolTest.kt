package app.bleapp.core.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameProtocolTest {
    @Test
    fun `encodes header fields big endian`() {
        val bytes = FrameProtocol.encode(FrameProtocol.Frame(FrameProtocol.Type.TEXT, 0x1234, byteArrayOf(1, 2, 3)))
        assertArrayEquals(
            byteArrayOf(0x42, 0x4C, 0x01, 0x02, 0x00, 0x03, 0x12, 0x34, 0x01, 0x02, 0x03),
            bytes,
        )
        assertArrayEquals(byteArrayOf(0x01, 0x02, 0x12, 0x34), FrameProtocol.aad(FrameProtocol.Type.TEXT, 0x1234))
    }

    @Test
    fun `reassembles frames from twenty byte chunks with noise`() {
        val frames = listOf(
            FrameProtocol.Frame(FrameProtocol.Type.HELLO, 1, ByteArray(140) { it.toByte() }),
            FrameProtocol.Frame(FrameProtocol.Type.TEXT, 2, "你好，BLE".toByteArray()),
            FrameProtocol.Frame(FrameProtocol.Type.ACK, 2, ByteArray(0)),
        )
        val stream = frames.fold(ByteArray(0)) { acc, frame -> acc + FrameProtocol.encode(frame) }
        val noisy = byteArrayOf(0x00, 0x42, 0x11, 0x42) + stream

        val assembler = FrameProtocol.Assembler()
        val result = ArrayList<FrameProtocol.Frame>()
        for (chunk in FrameProtocol.chunks(noisy, 20)) {
            result += assembler.feed(chunk)
        }
        assertEquals(frames, result)
    }

    @Test
    fun `connect reject frame round trips with reason byte`() {
        val reject = FrameProtocol.Frame(FrameProtocol.Type.CONNECT_REJECT, 0x22, byteArrayOf(2))
        val assembler = FrameProtocol.Assembler()
        val out = mutableListOf<FrameProtocol.Frame>()
        for (chunk in FrameProtocol.chunks(FrameProtocol.encode(reject), 5)) {
            out += assembler.feed(chunk)
        }
        assertEquals(listOf(reject), out)
        assertEquals(0x0E, FrameProtocol.Type.CONNECT_REJECT)
    }

    @Test
    fun `frame split exactly at header boundary is delivered later`() {
        val frame = FrameProtocol.Frame(FrameProtocol.Type.TEXT, 7, "hello".toByteArray())
        val encoded = FrameProtocol.encode(frame)
        val assembler = FrameProtocol.Assembler()
        assertTrue(assembler.feed(encoded.copyOfRange(0, 3)).isEmpty())
        assertTrue(assembler.feed(encoded.copyOfRange(3, 8)).isEmpty())
        assertEquals(listOf(frame), assembler.feed(encoded.copyOfRange(8, encoded.size)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects payload above limit`() {
        FrameProtocol.encode(FrameProtocol.Frame(FrameProtocol.Type.TEXT, 1, ByteArray(FrameProtocol.MAX_PAYLOAD + 1)))
    }
}
