package app.bleapp.core.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Plaintext header inside an encrypted IMAGE frame (before AES-GCM):
 * groupId(4) | partIndex(2) | partCount(2) | totalBytes(4) | width(2) | height(2)
 */
object ImageCodec {
    const val HEADER_SIZE = 16
    const val PART_IMAGE_BYTES = 2048
    const val MAX_IMAGE_BYTES = 256 * 1024
    const val MAX_PARTS = MAX_IMAGE_BYTES / PART_IMAGE_BYTES
    const val MAX_DIMENSION = 4096

    data class PartHeader(
        val groupId: Int,
        val partIndex: Int,
        val partCount: Int,
        val totalBytes: Int,
        val width: Int,
        val height: Int,
    )

    fun splitImage(image: ByteArray): List<ByteArray> {
        require(image.isNotEmpty() && image.size <= MAX_IMAGE_BYTES) { "invalid image size" }
        val parts = ArrayList<ByteArray>((image.size + PART_IMAGE_BYTES - 1) / PART_IMAGE_BYTES)
        var offset = 0
        while (offset < image.size) {
            val end = minOf(offset + PART_IMAGE_BYTES, image.size)
            parts += image.copyOfRange(offset, end)
            offset = end
        }
        return parts
    }

    fun encodePart(header: PartHeader, imageSlice: ByteArray): ByteArray {
        validate(header, imageSlice.size)
        val buf = ByteBuffer.allocate(HEADER_SIZE + imageSlice.size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(header.groupId)
        buf.putShort(header.partIndex.toShort())
        buf.putShort(header.partCount.toShort())
        buf.putInt(header.totalBytes)
        buf.putShort(header.width.toShort())
        buf.putShort(header.height.toShort())
        buf.put(imageSlice)
        return buf.array()
    }

    fun decodePart(plaintext: ByteArray): Pair<PartHeader, ByteArray>? {
        if (plaintext.size <= HEADER_SIZE || plaintext.size > HEADER_SIZE + PART_IMAGE_BYTES) return null
        val buf = ByteBuffer.wrap(plaintext).order(ByteOrder.BIG_ENDIAN)
        val groupId = buf.int
        val partIndex = buf.short.toInt() and 0xFFFF
        val partCount = buf.short.toInt() and 0xFFFF
        val totalBytes = buf.int
        val width = buf.short.toInt() and 0xFFFF
        val height = buf.short.toInt() and 0xFFFF
        val header = PartHeader(groupId, partIndex, partCount, totalBytes, width, height)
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
        require(header.totalBytes in 1..MAX_IMAGE_BYTES) { "invalid totalBytes" }
        require(header.width in 1..MAX_DIMENSION && header.height in 1..MAX_DIMENSION) { "invalid dimensions" }
        require(sliceSize in 1..PART_IMAGE_BYTES) { "invalid slice size" }
    }
}
