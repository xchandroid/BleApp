package app.bleapp.core.protocol

import app.bleapp.core.model.AdvertisedProfile
import app.bleapp.core.model.Gender
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Compact 128-bit advertising payload (16 bytes), usable from both Android and iOS
 * because CoreBluetooth can only advertise service UUIDs and a local name.
 *
 * byte 0..3   AppID "BLEA" (0x42 0x4C 0x45 0x41)
 * byte 4      version(4 high bits) | gender(2) | ageVisible(1) | reserved(1)
 * byte 5      age(7 low bits) | reserved(1)
 * byte 6      avatarId(6 low bits) | reserved(2)
 * byte 7      intentMask(4 low bits) | reserved(4)
 * byte 8..9   interestsMask (big endian)
 * byte 10..11 nicknameCode 0..46655 (big endian, 3 Base36 chars)
 * byte 12..13 nonce (big endian)
 * byte 14..15 reserved
 */
object AdvertiseCodec {
    const val VERSION = 1
    const val LENGTH = 16

    private val APP_ID = byteArrayOf(0x42, 0x4C, 0x45, 0x41)

    fun encode(profile: AdvertisedProfile): ByteArray {
        val out = ByteArray(LENGTH)
        APP_ID.copyInto(out, 0)
        out[4] = (
            ((VERSION and 0x0F) shl 4) or
                ((profile.gender.wire and 0x03) shl 2) or
                (if (profile.ageVisible) 0x02 else 0)
            ).toByte()
        out[5] = (if (profile.ageVisible) profile.age.coerceIn(0, 127) else 0).toByte()
        out[6] = profile.avatarId.coerceIn(0, 63).toByte()
        out[7] = (profile.intentMask and 0x0F).toByte()
        val interests = profile.interestsMask and 0xFFFF
        out[8] = ((interests ushr 8) and 0xFF).toByte()
        out[9] = (interests and 0xFF).toByte()
        val code = ShortCodes.toValue(profile.shortCode) ?: ShortCodes.fromNickname(profile.shortCode).let(ShortCodes::toValue) ?: 0
        out[10] = ((code ushr 8) and 0xFF).toByte()
        out[11] = (code and 0xFF).toByte()
        val nonce = profile.nonce and 0xFFFF
        out[12] = ((nonce ushr 8) and 0xFF).toByte()
        out[13] = (nonce and 0xFF).toByte()
        return out
    }

    fun decode(bytes: ByteArray): AdvertisedProfile? {
        if (bytes.size != LENGTH) return null
        for (i in APP_ID.indices) {
            if (bytes[i] != APP_ID[i]) return null
        }
        val flags = bytes[4].toInt() and 0xFF
        val version = (flags ushr 4) and 0x0F
        if (version != VERSION) return null
        val gender = Gender.fromWire((flags ushr 2) and 0x03)
        val ageVisible = (flags and 0x02) != 0
        val age = bytes[5].toInt() and 0x7F
        val avatarId = bytes[6].toInt() and 0x3F
        val intentMask = bytes[7].toInt() and 0x0F
        val interests = ((bytes[8].toInt() and 0xFF) shl 8) or (bytes[9].toInt() and 0xFF)
        val nicknameCode = ((bytes[10].toInt() and 0xFF) shl 8) or (bytes[11].toInt() and 0xFF)
        val nonce = ((bytes[12].toInt() and 0xFF) shl 8) or (bytes[13].toInt() and 0xFF)
        return AdvertisedProfile(
            gender = gender,
            age = if (ageVisible) age else 0,
            ageVisible = ageVisible,
            avatarId = avatarId,
            intentMask = intentMask,
            interestsMask = interests,
            shortCode = ShortCodes.encode(nicknameCode),
            nonce = nonce,
        )
    }

    fun encodeUuid(profile: AdvertisedProfile): UUID = bytesToUuid(encode(profile))

    fun decodeUuid(uuid: UUID): AdvertisedProfile? = decode(uuidToBytes(uuid))

    fun bytesToUuid(bytes: ByteArray): UUID {
        require(bytes.size == LENGTH)
        val buffer = ByteBuffer.wrap(bytes)
        return UUID(buffer.long, buffer.long)
    }

    fun uuidToBytes(uuid: UUID): ByteArray =
        ByteBuffer.allocate(LENGTH)
            .putLong(uuid.mostSignificantBits)
            .putLong(uuid.leastSignificantBits)
            .array()

    fun toUuidString(bytes: ByteArray): String {
        require(bytes.size == LENGTH)
        val hex = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return buildString(36) {
            append(hex, 0, 8).append('-')
            append(hex, 8, 12).append('-')
            append(hex, 12, 16).append('-')
            append(hex, 16, 20).append('-')
            append(hex, 20, 32)
        }
    }

    fun fromUuidString(value: String): ByteArray? {
        val hex = value.replace("-", "")
        if (hex.length != 32) return null
        val out = ByteArray(LENGTH)
        for (i in 0 until LENGTH) {
            val high = Character.digit(hex[i * 2], 16)
            val low = Character.digit(hex[i * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            out[i] = ((high shl 4) or low).toByte()
        }
        return out
    }
}
