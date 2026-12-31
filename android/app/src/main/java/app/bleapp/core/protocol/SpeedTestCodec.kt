package app.bleapp.core.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Payload codec for encrypted SPEED_TEST (0x0D) frames.
 * All integers big-endian, inside the AES-GCM plaintext.
 */
object SpeedTestCodec {
    const val OP_PING = 0x01
    const val OP_PONG = 0x02
    const val OP_BURST = 0x03
    const val OP_BURST_END = 0x04
    const val OP_BURST_REPORT = 0x05
    const val OP_START_BURST = 0x06

    const val PING_PAYLOAD_BYTES = 13
    const val BURST_HEADER_BYTES = 9
    const val BURST_DATA_MAX_BYTES = 2039
    const val BURST_END_PAYLOAD_BYTES = 17
    const val BURST_REPORT_PAYLOAD_BYTES = 17
    const val START_BURST_PAYLOAD_BYTES = 9

    sealed class Message {
        data class Ping(val token: Int, val t0Ms: Long) : Message()
        data class Pong(val token: Int, val t0Ms: Long) : Message()
        data class Burst(val sessionId: Int, val seq: Int, val data: ByteArray) : Message() {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is Burst) return false
                return sessionId == other.sessionId && seq == other.seq && data.contentEquals(other.data)
            }

            override fun hashCode(): Int = 31 * (31 * sessionId + seq) + data.contentHashCode()
        }
        data class BurstEnd(
            val sessionId: Int,
            val frameCount: Int,
            val dataBytes: Int,
            val elapsedMs: Int,
        ) : Message()
        data class BurstReport(
            val sessionId: Int,
            val receivedFrames: Int,
            val receivedBytes: Int,
            val windowMs: Int,
        ) : Message()
        data class StartBurst(val sessionId: Int, val durationMs: Int) : Message()
    }

    fun encodePing(token: Int, t0Ms: Long): ByteArray = encodeTimestamped(OP_PING, token, t0Ms)

    fun encodePong(token: Int, t0Ms: Long): ByteArray = encodeTimestamped(OP_PONG, token, t0Ms)

    private fun encodeTimestamped(op: Int, token: Int, t0Ms: Long): ByteArray =
        ByteBuffer.allocate(PING_PAYLOAD_BYTES).order(ByteOrder.BIG_ENDIAN)
            .put(op.toByte()).putInt(token).putLong(t0Ms).array()

    fun encodeBurst(sessionId: Int, seq: Int, data: ByteArray): ByteArray {
        require(sessionId != 0) { "invalid sessionId" }
        require(data.isNotEmpty() && data.size <= BURST_DATA_MAX_BYTES) { "invalid burst data size ${data.size}" }
        return ByteBuffer.allocate(BURST_HEADER_BYTES + data.size).order(ByteOrder.BIG_ENDIAN)
            .put(OP_BURST.toByte()).putInt(sessionId).putInt(seq).put(data).array()
    }

    fun encodeBurstEnd(msg: Message.BurstEnd): ByteArray {
        require(msg.sessionId != 0 && msg.frameCount >= 0 && msg.dataBytes >= 0 && msg.elapsedMs > 0) {
            "invalid burst end fields"
        }
        return ByteBuffer.allocate(BURST_END_PAYLOAD_BYTES).order(ByteOrder.BIG_ENDIAN)
            .put(OP_BURST_END.toByte()).putInt(msg.sessionId).putInt(msg.frameCount)
            .putInt(msg.dataBytes).putInt(msg.elapsedMs).array()
    }

    fun encodeBurstReport(msg: Message.BurstReport): ByteArray {
        require(msg.sessionId != 0 && msg.receivedFrames >= 0 && msg.receivedBytes >= 0 && msg.windowMs > 0) {
            "invalid burst report fields"
        }
        return ByteBuffer.allocate(BURST_REPORT_PAYLOAD_BYTES).order(ByteOrder.BIG_ENDIAN)
            .put(OP_BURST_REPORT.toByte()).putInt(msg.sessionId).putInt(msg.receivedFrames)
            .putInt(msg.receivedBytes).putInt(msg.windowMs).array()
    }

    fun encodeStartBurst(msg: Message.StartBurst): ByteArray {
        require(msg.sessionId != 0 && msg.durationMs in 1000..15000) { "invalid start burst fields" }
        return ByteBuffer.allocate(START_BURST_PAYLOAD_BYTES).order(ByteOrder.BIG_ENDIAN)
            .put(OP_START_BURST.toByte()).putInt(msg.sessionId).putInt(msg.durationMs).array()
    }

    fun decode(plaintext: ByteArray): Message? {
        if (plaintext.isEmpty()) return null
        val buf = ByteBuffer.wrap(plaintext).order(ByteOrder.BIG_ENDIAN)
        return when (val op = buf.get().toInt() and 0xFF) {
            OP_PING, OP_PONG -> {
                if (plaintext.size != PING_PAYLOAD_BYTES) return null
                val token = buf.int
                val t0 = buf.long
                if (token == 0 || t0 < 0) null
                else if (op == OP_PING) Message.Ping(token, t0) else Message.Pong(token, t0)
            }
            OP_BURST -> {
                if (plaintext.size <= BURST_HEADER_BYTES || plaintext.size > BURST_HEADER_BYTES + BURST_DATA_MAX_BYTES) return null
                val sessionId = buf.int
                val seq = buf.int
                if (sessionId == 0 || seq < 0) return null
                val data = ByteArray(plaintext.size - BURST_HEADER_BYTES)
                buf.get(data)
                Message.Burst(sessionId, seq, data)
            }
            OP_BURST_END -> {
                if (plaintext.size != BURST_END_PAYLOAD_BYTES) return null
                val msg = Message.BurstEnd(buf.int, buf.int, buf.int, buf.int)
                try {
                    encodeBurstEnd(msg)
                    msg
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            OP_BURST_REPORT -> {
                if (plaintext.size != BURST_REPORT_PAYLOAD_BYTES) return null
                val msg = Message.BurstReport(buf.int, buf.int, buf.int, buf.int)
                try {
                    encodeBurstReport(msg)
                    msg
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            OP_START_BURST -> {
                if (plaintext.size != START_BURST_PAYLOAD_BYTES) return null
                val msg = Message.StartBurst(buf.int, buf.int)
                try {
                    encodeStartBurst(msg)
                    msg
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            else -> null
        }
    }
}
