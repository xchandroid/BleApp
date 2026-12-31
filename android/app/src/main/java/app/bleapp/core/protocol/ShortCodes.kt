package app.bleapp.core.protocol

object ShortCodes {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val BASE = 36
    const val MODULUS = 46656 // 36^3

    fun fromNickname(nickname: String): String {
        val input = nickname.trim().ifEmpty { "新用户" }
        var hash = 2166136261u
        for (byte in input.toByteArray(Charsets.UTF_8)) {
            hash = (hash xor (byte.toInt() and 0xFF).toUInt()) * 16777619u
        }
        return encode((hash % MODULUS.toUInt()).toInt())
    }

    fun encode(value: Int): String {
        val normalized = Math.floorMod(value, MODULUS)
        val first = normalized / (BASE * BASE)
        val second = (normalized / BASE) % BASE
        val third = normalized % BASE
        return buildString(3) {
            append(ALPHABET[first])
            append(ALPHABET[second])
            append(ALPHABET[third])
        }
    }

    fun toValue(code: String): Int? {
        val normalized = normalize(code) ?: return null
        var value = 0
        for (char in normalized) {
            value = value * BASE + ALPHABET.indexOf(char)
        }
        return value
    }

    fun normalize(code: String): String? {
        val trimmed = code.trim().uppercase()
        if (trimmed.length != 3) return null
        if (trimmed.any { it !in ALPHABET }) return null
        return trimmed
    }
}
