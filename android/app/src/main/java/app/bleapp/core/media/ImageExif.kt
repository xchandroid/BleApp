package app.bleapp.core.media

object ImageExif {
    fun rotationDegrees(jpeg: ByteArray): Int {
        if (jpeg.size < 4 || u8(jpeg, 0) != 0xFF || u8(jpeg, 1) != 0xD8) return 0
        var pos = 2
        while (pos + 4 <= jpeg.size) {
            if (u8(jpeg, pos) != 0xFF) return 0
            val marker = u8(jpeg, pos + 1)
            if (marker == 0xD9 || marker == 0xDA) return 0
            if (marker == 0xFF) {
                pos++
                continue
            }
            val segLen = u16be(jpeg, pos + 2)
            if (segLen < 2 || pos + 2 + segLen > jpeg.size) return 0
            if (marker == 0xE1 && segLen >= 10) {
                val start = pos + 4
                if (start + 6 <= jpeg.size && hasExifHeader(jpeg, start)) {
                    return parseTiffRotation(jpeg, start + 6)
                }
            }
            pos += 2 + segLen
        }
        return 0
    }

    fun inSampleSize(width: Int, height: Int, targetMaxPx: Int): Int {
        if (width <= 0 || height <= 0 || targetMaxPx <= 0) return 1
        var sample = 1
        while (maxOf(width, height) / sample > targetMaxPx * 2 && sample < 64) {
            sample *= 2
        }
        return sample
    }

    private fun hasExifHeader(jpeg: ByteArray, start: Int): Boolean {
        val expected = intArrayOf(0x45, 0x78, 0x69, 0x66, 0x00, 0x00)
        return expected.indices.all { u8(jpeg, start + it) == expected[it] }
    }

    private fun parseTiffRotation(jpeg: ByteArray, tiff: Int): Int {
        if (tiff + 8 > jpeg.size) return 0
        val littleEndian = when {
            u8(jpeg, tiff) == 0x49 && u8(jpeg, tiff + 1) == 0x49 -> true
            u8(jpeg, tiff) == 0x4D && u8(jpeg, tiff + 1) == 0x4D -> false
            else -> return 0
        }
        val ifdOffset = i32(jpeg, tiff + 4, littleEndian)
        if (ifdOffset < 8) return 0
        val ifd = tiff + ifdOffset
        if (ifd + 2 > jpeg.size) return 0
        val count = u16(jpeg, ifd, littleEndian)
        for (i in 0 until count) {
            val entry = ifd + 2 + i * 12
            if (entry + 12 > jpeg.size) break
            if (u16(jpeg, entry, littleEndian) == 0x0112) {
                val value = u16(jpeg, entry + 8, littleEndian)
                return when (value) {
                    3, 4 -> 180
                    5, 6 -> 90
                    7, 8 -> 270
                    else -> 0
                }
            }
        }
        return 0
    }

    private fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF

    private fun u16(b: ByteArray, i: Int, le: Boolean): Int =
        if (le) u8(b, i) or (u8(b, i + 1) shl 8) else (u8(b, i) shl 8) or u8(b, i + 1)

    private fun u16be(b: ByteArray, i: Int): Int = (u8(b, i) shl 8) or u8(b, i + 1)

    private fun i32(b: ByteArray, i: Int, le: Boolean): Int {
        if (i < 0 || i + 4 > b.size) return -1
        return if (le) {
            u8(b, i) or (u8(b, i + 1) shl 8) or (u8(b, i + 2) shl 16) or (u8(b, i + 3) shl 24)
        } else {
            (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)
        }
    }
}
