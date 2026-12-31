package app.bleapp.core.media

object OpusPcm {
    const val SAMPLE_RATE = 48_000
    const val FRAME_SAMPLES = 960
    const val FRAME_PCM_BYTES = FRAME_SAMPLES * 2
    const val BIT_RATE = 64_000
    const val FRAME_DURATION_US = 20_000

    fun buildOpusHead(preSkip48k: Int = 312): ByteArray {
        val out = ByteArray(19)
        val magic = byteArrayOf('O'.code.toByte(), 'p'.code.toByte(), 'u'.code.toByte(), 's'.code.toByte(), 'H'.code.toByte(), 'e'.code.toByte(), 'a'.code.toByte(), 'd'.code.toByte())
        magic.copyInto(out)
        out[8] = 1
        out[9] = 1
        out[10] = (preSkip48k and 0xFF).toByte()
        out[11] = ((preSkip48k ushr 8) and 0xFF).toByte()
        out[12] = (SAMPLE_RATE and 0xFF).toByte()
        out[13] = ((SAMPLE_RATE ushr 8) and 0xFF).toByte()
        out[14] = 0
        out[15] = 0
        out[16] = 0
        out[17] = 0
        out[18] = 0
        return out
    }

    fun pcm16ShortsToBytes(pcm: ShortArray, out: ByteArray): ByteArray {
        require(out.size >= pcm.size * 2) { "out buffer too small" }
        for (i in pcm.indices) {
            val v = pcm[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        return out
    }

    fun decodePcmMono(
        raw: ByteArray,
        size: Int,
        sampleRate: Int,
        channels: Int,
        targetRate: Int = SAMPLE_RATE,
    ): ShortArray {
        val ch = if (channels < 1) 1 else channels
        val frames = size / (2 * ch)
        if (frames == 0) return ShortArray(0)
        val mono = ShortArray(frames)
        for (i in 0 until frames) {
            if (ch == 1) {
                val p = i * 2
                mono[i] = ((raw[p].toInt() and 0xFF) or ((raw[p + 1].toInt() and 0xFF) shl 8)).toShort()
            } else {
                var sum = 0
                for (c in 0 until ch) {
                    val p = (i * ch + c) * 2
                    sum += ((raw[p].toInt() and 0xFF) or ((raw[p + 1].toInt() and 0xFF) shl 8)).toShort().toInt()
                }
                mono[i] = (sum / ch).toShort()
            }
        }
        if (sampleRate == targetRate || sampleRate <= 0) return mono
        if (sampleRate == 48_000 && targetRate == 16_000) {
            val outLen = mono.size / 3
            val out = ShortArray(outLen)
            for (i in 0 until outLen) {
                val p = i * 3
                out[i] = ((mono[p].toInt() + mono[p + 1].toInt() + mono[p + 2].toInt()) / 3).toShort()
            }
            return out
        }
        val outLen = (mono.size.toLong() * targetRate / sampleRate).toInt()
        val out = ShortArray(outLen)
        val step = sampleRate.toDouble() / targetRate
        for (i in 0 until outLen) {
            val pos = i * step
            val idx = pos.toInt().coerceIn(0, mono.lastIndex)
            val frac = pos - idx
            val a = mono[idx].toDouble()
            val b = mono[minOf(idx + 1, mono.lastIndex)].toDouble()
            out[i] = (a + (b - a) * frac).toInt().toShort()
        }
        return out
    }
}
