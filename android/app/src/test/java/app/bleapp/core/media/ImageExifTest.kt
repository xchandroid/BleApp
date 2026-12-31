package app.bleapp.core.media

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageExifTest {

    @Test
    fun parsesBigEndianAndLittleEndianOrientations() {
        assertEquals(90, ImageExif.rotationDegrees(jpegWithOrientation(6, littleEndian = false)))
        assertEquals(270, ImageExif.rotationDegrees(jpegWithOrientation(8, littleEndian = true)))
        assertEquals(180, ImageExif.rotationDegrees(jpegWithOrientation(3, littleEndian = false)))
        assertEquals(0, ImageExif.rotationDegrees(jpegWithOrientation(1, littleEndian = true)))
        assertEquals(90, ImageExif.rotationDegrees(jpegWithOrientation(6, littleEndian = true)))
    }

    @Test
    fun nonExifOrPlainBytesReturnZero() {
        assertEquals(0, ImageExif.rotationDegrees(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())))
        assertEquals(0, ImageExif.rotationDegrees(ByteArray(32)))
    }

    @Test
    fun sampleSizeBoundsStayReasonable() {
        assertEquals(1, ImageExif.inSampleSize(1200, 800, 1280))
        assertEquals(2, ImageExif.inSampleSize(3000, 2000, 1280))
        assertEquals(4, ImageExif.inSampleSize(8000, 6000, 1000))
        assertEquals(1, ImageExif.inSampleSize(0, 100, 1280))
    }

    private fun jpegWithOrientation(orientation: Int, littleEndian: Boolean): ByteArray {
        // JPEG SOI + APP1 marker + length + "Exif\0\0" + TIFF header with 1 IFD entry (Orientation 0x0112)
        val app1PayloadSize = 6 + 8 + 2 + 12 + 4
        val segLen = app1PayloadSize + 2
        val out = ByteArray(2 + 2 + 2 + segLen + 2)
        out[0] = 0xFF.toByte(); out[1] = 0xD8.toByte()
        out[2] = 0xFF.toByte(); out[3] = 0xE1.toByte()
        writeU16(out, 4, segLen, false)
        val exifStart = 6
        byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0).forEachIndexed { i, v -> out[exifStart + i] = v }
        val tiff = exifStart + 6
        if (littleEndian) {
            out[tiff] = 0x49; out[tiff + 1] = 0x49
            writeU16(out, tiff + 2, 42, true)
            writeU32(out, tiff + 4, 8, true)
            writeU16(out, tiff + 8, 1, true)
            val entry = tiff + 10
            writeU16(out, entry, 0x0112, true)
            writeU16(out, entry + 2, 3, true)
            writeU32(out, entry + 4, 1, true)
            writeU16(out, entry + 8, orientation, true)
        } else {
            out[tiff] = 0x4D; out[tiff + 1] = 0x4D
            writeU16(out, tiff + 2, 42, false)
            writeU32(out, tiff + 4, 8, false)
            writeU16(out, tiff + 8, 1, false)
            val entry = tiff + 10
            writeU16(out, entry, 0x0112, false)
            writeU16(out, entry + 2, 3, false)
            writeU32(out, entry + 4, 1, false)
            writeU16(out, entry + 8, orientation, false)
        }
        return out
    }

    private fun writeU16(b: ByteArray, offset: Int, value: Int, le: Boolean) {
        if (le) {
            b[offset] = (value and 0xFF).toByte()
            b[offset + 1] = ((value shr 8) and 0xFF).toByte()
        } else {
            b[offset] = ((value shr 8) and 0xFF).toByte()
            b[offset + 1] = (value and 0xFF).toByte()
        }
    }

    private fun writeU32(b: ByteArray, offset: Int, value: Int, le: Boolean) {
        if (le) {
            for (i in 0 until 4) b[offset + i] = ((value shr (i * 8)) and 0xFF).toByte()
        } else {
            for (i in 0 until 4) b[offset + i] = ((value shr ((3 - i) * 8)) and 0xFF).toByte()
        }
    }
}
