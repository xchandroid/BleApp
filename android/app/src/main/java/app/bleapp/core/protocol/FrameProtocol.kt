package app.bleapp.core.protocol

import java.io.ByteArrayOutputStream

/**
 * Byte-stream frame placed on the GATT characteristic and split into 20-byte ATT payloads.
 * Header (8 bytes, big endian):
 *   0 'B', 1 'L', 2 version, 3 type, 4..5 payload length, 6..7 message id
 */
object FrameProtocol {
    const val MAGIC_0 = 0x42
    const val MAGIC_1 = 0x4C
    const val VERSION = 1
    const val HEADER_SIZE = 8
    const val MAX_PAYLOAD = 4096
    const val CHUNK_SIZE = 20

    object Type {
        const val HELLO = 0x01
        const val TEXT = 0x02
        const val ACK = 0x03
        const val BYE = 0x04
        const val SIGNAL = 0x05
        const val VOICE = 0x06
        const val CALL_INVITE = 0x07
        const val CALL_ACCEPT = 0x08
        const val CALL_REJECT = 0x09
        const val CALL_END = 0x0A
        const val CALL_AUDIO = 0x0B
        const val IMAGE = 0x0C
        const val SPEED_TEST = 0x0D
        const val CONNECT_REJECT = 0x0E
    }

    data class Frame(
        val type: Int,
        val messageId: Int,
        val payload: ByteArray,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Frame) return false
            return type == other.type && messageId == other.messageId && payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var result = type
            result = 31 * result + messageId
            result = 31 * result + payload.contentHashCode()
            return result
        }
    }

    fun encode(frame: Frame): ByteArray {
        require(frame.type in 0..0xFF) { "invalid type" }
        require(frame.messageId in 0..0xFFFF) { "invalid message id" }
        require(frame.payload.size <= MAX_PAYLOAD) { "payload too large" }
        val out = ByteArray(HEADER_SIZE + frame.payload.size)
        out[0] = MAGIC_0.toByte()
        out[1] = MAGIC_1.toByte()
        out[2] = VERSION.toByte()
        out[3] = frame.type.toByte()
        out[4] = ((frame.payload.size ushr 8) and 0xFF).toByte()
        out[5] = (frame.payload.size and 0xFF).toByte()
        out[6] = ((frame.messageId ushr 8) and 0xFF).toByte()
        out[7] = (frame.messageId and 0xFF).toByte()
        frame.payload.copyInto(out, HEADER_SIZE)
        return out
    }

    /** Additional authenticated data bound to the AES-GCM ciphertext. */
    fun aad(type: Int, messageId: Int): ByteArray = byteArrayOf(
        VERSION.toByte(),
        (type and 0xFF).toByte(),
        ((messageId ushr 8) and 0xFF).toByte(),
        (messageId and 0xFF).toByte(),
    )

    fun chunks(data: ByteArray, chunkSize: Int = CHUNK_SIZE): List<ByteArray> {
        require(chunkSize > 0)
        if (data.isEmpty()) return emptyList()
        val out = ArrayList<ByteArray>((data.size + chunkSize - 1) / chunkSize)
        var offset = 0
        while (offset < data.size) {
            val end = minOf(offset + chunkSize, data.size)
            out += data.copyOfRange(offset, end)
            offset = end
        }
        return out
    }

    class Assembler {
        private var buffer = ByteArray(0)

        fun reset() {
            buffer = ByteArray(0)
        }

        fun feed(chunk: ByteArray): List<Frame> {
            if (chunk.isEmpty()) return emptyList()
            buffer += chunk
            val frames = ArrayList<Frame>()
            var offset = 0
            while (buffer.size - offset >= HEADER_SIZE) {
                if (buffer[offset] != MAGIC_0.toByte() || buffer[offset + 1] != MAGIC_1.toByte()) {
                    offset++
                    continue
                }
                val version = buffer[offset + 2].toInt() and 0xFF
                val type = buffer[offset + 3].toInt() and 0xFF
                val length = ((buffer[offset + 4].toInt() and 0xFF) shl 8) or (buffer[offset + 5].toInt() and 0xFF)
                if (version != VERSION || type == 0 || length > MAX_PAYLOAD) {
                    offset++
                    continue
                }
                if (buffer.size - offset < HEADER_SIZE + length) break
                val messageId = ((buffer[offset + 6].toInt() and 0xFF) shl 8) or (buffer[offset + 7].toInt() and 0xFF)
                val payload = buffer.copyOfRange(offset + HEADER_SIZE, offset + HEADER_SIZE + length)
                frames += Frame(type = type, messageId = messageId, payload = payload)
                offset += HEADER_SIZE + length
            }
            if (offset > 0) {
                buffer = if (offset >= buffer.size) ByteArray(0) else buffer.copyOfRange(offset, buffer.size)
            }
            return frames
        }
    }
}
