package app.bleapp.core.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Plaintext header inside an encrypted VOICE frame (before AES-GCM):
 * groupId(4) | partIndex(2) | partCount(2) | totalBytes(4) | durationMs(4) | audioBytes...
 */
object VoiceCodec {
    const val HEADER_SIZE = 16
    const val PART_AUDIO_BYTES = 2048
    const val MAX_AUDIO_BYTES = 320 * 1024
    const val MAX_PARTS = (MAX_AUDIO_BYTES + PART_AUDIO_BYTES - 1) / PART_AUDIO_BYTES
    const val MIN_DURATION_MS = 500
    const val MAX_DURATION_MS = 65000

    data class PartHeader(
        val groupId: Int,
        val partIndex: Int,
        val partCount: Int,
        val totalBytes: Int,
        val durationMs: Int,
    )

    fun splitAudio(audio: ByteArray): List<ByteArray> {
        require(audio.isNotEmpty() && audio.size <= MAX_AUDIO_BYTES) { "invalid audio size" }
        val parts = ArrayList<ByteArray>((audio.size + PART_AUDIO_BYTES - 1) / PART_AUDIO_BYTES)
        var offset = 0
        while (offset < audio.size) {
            val end = minOf(offset + PART_AUDIO_BYTES, audio.size)
            parts += audio.copyOfRange(offset, end)
            offset = end
        }
        return parts
    }

    fun encodePart(header: PartHeader, audioSlice: ByteArray): ByteArray {
        validate(header, audioSlice.size)
        val buf = ByteBuffer.allocate(HEADER_SIZE + audioSlice.size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(header.groupId)
        buf.putShort(header.partIndex.toShort())
        buf.putShort(header.partCount.toShort())
        buf.putInt(header.totalBytes)
        buf.putInt(header.durationMs)
        buf.put(audioSlice)
        return buf.array()
    }

    fun decodePart(plaintext: ByteArray): Pair<PartHeader, ByteArray>? {
        if (plaintext.size <= HEADER_SIZE || plaintext.size > HEADER_SIZE + PART_AUDIO_BYTES) return null
        val buf = ByteBuffer.wrap(plaintext).order(ByteOrder.BIG_ENDIAN)
        val groupId = buf.int
        val partIndex = buf.short.toInt() and 0xFFFF
        val partCount = buf.short.toInt() and 0xFFFF
        val totalBytes = buf.int
        val durationMs = buf.int
        val header = PartHeader(groupId, partIndex, partCount, totalBytes, durationMs)
        val slice = ByteArray(plaintext.size - HEADER_SIZE)
        buf.get(slice)
        return try {
            validate(header, slice.size)
            header to slice
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun validate(header: PartHeader, sliceSize: Int) {
        require(header.groupId != 0) { "invalid groupId" }
        require(header.partCount in 1..MAX_PARTS) { "invalid partCount" }
        require(header.partIndex in 0 until header.partCount) { "invalid partIndex" }
        require(header.totalBytes in 1..MAX_AUDIO_BYTES) { "invalid totalBytes" }
        require(header.durationMs in MIN_DURATION_MS..MAX_DURATION_MS) { "invalid durationMs" }
        require(sliceSize in 1..PART_AUDIO_BYTES) { "invalid slice size" }
    }
}
