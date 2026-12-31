package app.bleapp.core.protocol

object ImaAdpcm {
    const val SAMPLE_RATE = 16000
    const val FRAME_SAMPLES = 320
    const val HEADER_SIZE = 4
    const val FRAME_BYTES = HEADER_SIZE + FRAME_SAMPLES / 2

    private val STEP_TABLE = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31,
        34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143,
        157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658,
        724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024,
        3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
        15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
    )

    private val INDEX_TABLE = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)

    fun encodeFrame(pcm: ShortArray, offset: Int = 0, initialStepIndex: Int = 0): ByteArray {
        require(offset >= 0 && pcm.size - offset >= FRAME_SAMPLES) { "pcm too short" }
        require(initialStepIndex in 0..88) { "invalid step index" }
        var predictor = pcm[offset].toInt()
        var index = initialStepIndex
        val out = ByteArray(FRAME_BYTES)
        out[0] = (predictor shr 8).toByte()
        out[1] = predictor.toByte()
        out[2] = index.toByte()
        out[3] = 0

        var outPos = HEADER_SIZE
        for (slot in 0 until FRAME_SAMPLES step 2) {
            val b0 = if (slot == 0) {
                0
            } else {
                val r = encodeSample(pcm[offset + slot].toInt(), predictor, index)
                predictor = r.second.first
                index = r.second.second
                r.first
            }
            val nextSlot = slot + 1
            val r1 = encodeSample(pcm[offset + nextSlot].toInt(), predictor, index)
            predictor = r1.second.first
            index = r1.second.second
            out[outPos++] = (b0 or (r1.first shl 4)).toByte()
        }
        return out
    }

    fun decodeFrame(frame: ByteArray, out: ShortArray): Boolean {
        if (frame.size != FRAME_BYTES || out.size < FRAME_SAMPLES) return false
        val initialPredictor = (((frame[0].toInt() and 0xFF) shl 8) or (frame[1].toInt() and 0xFF)).toShort().toInt()
        val initialIndex = frame[2].toInt() and 0xFF
        if (initialIndex !in 0..88) return false
        var predictor = initialPredictor
        var index = initialIndex

        var inPos = HEADER_SIZE
        for (slot in 0 until FRAME_SAMPLES step 2) {
            val byte = frame[inPos++].toInt() and 0xFF
            if (slot == 0) {
                out[slot] = predictor.toShort()
            } else {
                val low = decodeNibble(byte and 0x0F, predictor, index)
                predictor = low.first
                index = low.second
                out[slot] = predictor.toShort()
            }
            val high = decodeNibble((byte shr 4) and 0x0F, predictor, index)
            predictor = high.first
            index = high.second
            out[slot + 1] = predictor.toShort()
        }
        return true
    }

    private fun encodeSample(
        sample: Int,
        predictorStart: Int,
        indexStart: Int,
    ): Pair<Int, Pair<Int, Int>> {
        val step = STEP_TABLE[indexStart]
        var diff = sample - predictorStart
        var sign = 0
        if (diff < 0) {
            sign = 8
            diff = -diff
        }
        var magnitude = 0
        var tempStep = step
        if (diff >= tempStep) {
            magnitude = magnitude or 4
            diff -= tempStep
        }
        tempStep = tempStep shr 1
        if (diff >= tempStep) {
            magnitude = magnitude or 2
            diff -= tempStep
        }
        tempStep = tempStep shr 1
        if (diff >= tempStep) {
            magnitude = magnitude or 1
        }

        val decoded = decodeNibble(magnitude or sign, predictorStart, indexStart)
        return (magnitude or sign) to decoded
    }

    private fun decodeNibble(nibble: Int, predictorStart: Int, indexStart: Int): Pair<Int, Int> {
        val step = STEP_TABLE[indexStart]
        var diffq = step shr 3
        if (nibble and 4 != 0) diffq += step
        if (nibble and 2 != 0) diffq += (step shr 1)
        if (nibble and 1 != 0) diffq += (step shr 2)

        var predictor = if (nibble and 8 != 0) predictorStart - diffq else predictorStart + diffq
        if (predictor > Short.MAX_VALUE) predictor = Short.MAX_VALUE.toInt()
        if (predictor < Short.MIN_VALUE) predictor = Short.MIN_VALUE.toInt()

        var index = indexStart + INDEX_TABLE[nibble and 7]
        if (index < 0) index = 0
        if (index > 88) index = 88
        return predictor to index
    }
}
