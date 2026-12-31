package app.bleapp.core.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Random

class ImageCodecTest {

    @Test
    fun splitAndReassembleRoundTrip() {
        val random = Random(42)
        val image = ByteArray(210_123) { random.nextInt(256).toByte() }
        val parts = ImageCodec.splitImage(image)
        assertEquals(103, parts.size)
        val reassembled = ByteArray(image.size)
        var offset = 0
        for (part in parts) {
            part.copyInto(reassembled, offset)
            offset += part.size
        }
        assertArrayEquals(image, reassembled)
    }

    @Test
    fun encodeDecodePreservesHeaderAndSlice() {
        val slice = ByteArray(2048) { (it % 251).toByte() }
        val header = ImageCodec.PartHeader(
            groupId = 987654,
            partIndex = 4,
            partCount = 60,
            totalBytes = 120_000,
            width = 1280,
            height = 960,
        )
        val encoded = ImageCodec.encodePart(header, slice)
        assertEquals(ImageCodec.HEADER_SIZE + slice.size, encoded.size)
        val decoded = ImageCodec.decodePart(encoded)
        assertNotNull(decoded)
        assertEquals(header, decoded!!.first)
        assertArrayEquals(slice, decoded.second)
    }

    @Test
    fun rejectsInvalidHeaders() {
        val slice = ByteArray(64)
        val base = ImageCodec.PartHeader(1, 0, 10, 640, 800, 600)
        val valid = ImageCodec.encodePart(base, slice)
        assertNull(ImageCodec.decodePart(valid.withInt(0, 0)))
        assertNull(ImageCodec.decodePart(valid.withShort(4, 10)))
        assertNull(ImageCodec.decodePart(valid.withShort(6, 0)))
        assertNull(ImageCodec.decodePart(valid.withInt(8, 0)))
        assertNull(ImageCodec.decodePart(valid.withShort(12, 0)))
        assertNull(ImageCodec.decodePart(valid.withShort(14, 5000)))
    }

    private fun ByteArray.withShort(offset: Int, value: Int): ByteArray = copyOf().also {
        java.nio.ByteBuffer.wrap(it).putShort(offset, value.toShort())
    }

    private fun ByteArray.withInt(offset: Int, value: Int): ByteArray = copyOf().also {
        java.nio.ByteBuffer.wrap(it).putInt(offset, value)
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsInvalidHeader() {
        ImageCodec.encodePart(ImageCodec.PartHeader(1, 10, 10, 640, 800, 600), ByteArray(64))
    }

    @Test(expected = IllegalArgumentException::class)
    fun splitRejectsOversizeImage() {
        ImageCodec.splitImage(ByteArray(ImageCodec.MAX_IMAGE_BYTES + 1))
    }

    @Test
    fun maxAllowedImageSplitsIntoMaxParts() {
        val maxImage = ByteArray(ImageCodec.MAX_IMAGE_BYTES)
        val parts = ImageCodec.splitImage(maxImage)
        assertEquals(ImageCodec.MAX_PARTS, parts.size)
    }
}
