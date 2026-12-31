package app.bleapp.core.protocol

import app.bleapp.core.model.Gender
import app.bleapp.core.model.Profile
import org.json.JSONObject
import java.util.Base64

data class HelloPayload(
    val profile: Profile,
    val publicKey: ByteArray,
)

object HelloCodec {
    fun encode(profile: Profile, publicKey: ByteArray): ByteArray {
        val json = JSONObject()
            .put("deviceId", profile.deviceId)
            .put("nickname", profile.nickname)
            .put("shortCode", profile.shortCode)
            .put("gender", profile.gender.wire)
            .put("age", profile.age)
            .put("ageVisible", profile.ageVisible)
            .put("avatarId", profile.avatarId)
            .put("intentMask", profile.intentMask)
            .put("interestsMask", profile.interestsMask)
            .put("publicKey", Base64.getEncoder().encodeToString(publicKey))
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(payload: ByteArray): HelloPayload? = try {
        val json = JSONObject(String(payload, Charsets.UTF_8))
        val deviceId = json.optString("deviceId").trim().take(64)
        val nickname = json.optString("nickname").trim().take(32)
        val publicKeyText = json.optString("publicKey")
        val publicKey = Base64.getDecoder().decode(publicKeyText)
        if (deviceId.isBlank() || nickname.isBlank() || publicKey.size != 65) {
            null
        } else {
            val shortCode = ShortCodes.normalize(json.optString("shortCode"))
                ?: ShortCodes.fromNickname(nickname)
            val profile = Profile(
                deviceId = deviceId,
                nickname = nickname,
                shortCode = shortCode,
                gender = Gender.fromWire(json.optInt("gender", 0)),
                age = json.optInt("age", 0).coerceIn(0, 127),
                ageVisible = json.optBoolean("ageVisible", false),
                avatarId = json.optInt("avatarId", 0).coerceIn(0, 63),
                intentMask = json.optInt("intentMask", 0) and 0x0F,
                interestsMask = json.optInt("interestsMask", 0) and 0xFFFF,
            )
            HelloPayload(profile, publicKey)
        }
    } catch (_: Exception) {
        null
    }
}
