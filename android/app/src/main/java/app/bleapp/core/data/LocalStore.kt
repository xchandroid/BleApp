package app.bleapp.core.data

import android.content.Context
import app.bleapp.core.model.CallOutcome
import app.bleapp.core.model.ChatMessage
import app.bleapp.core.model.MessageKind
import app.bleapp.core.model.Gender
import app.bleapp.core.model.MessageDirection
import app.bleapp.core.model.MessageStatus
import app.bleapp.core.model.Profile
import app.bleapp.core.protocol.ShortCodes
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import kotlin.random.Random

class LocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("bleapp.v1", Context.MODE_PRIVATE)

    fun loadOrCreateProfile(): Profile {
        val saved = prefs.getString(KEY_PROFILE, null)?.let(::parseProfile)
        if (saved != null) return saved
        val nickname = "新用户"
        val created = Profile(
            deviceId = UUID.randomUUID().toString(),
            nickname = nickname,
            shortCode = ShortCodes.fromNickname(nickname),
            gender = Gender.SECRET,
            age = 25,
            ageVisible = false,
            avatarId = Random.nextInt(0, 64),
            intentMask = 0,
            interestsMask = 0,
        )
        saveProfile(created)
        return created
    }

    fun saveProfile(profile: Profile): Profile {
        val nickname = profile.nickname.trim().take(16).ifEmpty { "新用户" }
        val sanitized = profile.copy(
            nickname = nickname,
            shortCode = ShortCodes.normalize(profile.shortCode) ?: ShortCodes.fromNickname(nickname),
            age = profile.age.coerceIn(18, 80),
            avatarId = profile.avatarId.coerceIn(0, 63),
            intentMask = profile.intentMask and 0x0F,
            interestsMask = profile.interestsMask and 0xFFFF,
        )
        val json = JSONObject()
            .put("deviceId", sanitized.deviceId)
            .put("nickname", sanitized.nickname)
            .put("shortCode", sanitized.shortCode)
            .put("gender", sanitized.gender.wire)
            .put("age", sanitized.age)
            .put("ageVisible", sanitized.ageVisible)
            .put("avatarId", sanitized.avatarId)
            .put("intentMask", sanitized.intentMask)
            .put("interestsMask", sanitized.interestsMask)
        prefs.edit().putString(KEY_PROFILE, json.toString()).apply()
        return sanitized
    }

    fun loadMessages(peerDeviceId: String): List<ChatMessage> {
        val raw = prefs.getString(historyKey(peerDeviceId), null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val messages = ArrayList<ChatMessage>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val localId = item.optString("localId")
                if (localId.isBlank()) continue
                val direction = when (item.optString("direction")) {
                    MessageDirection.INCOMING.name -> MessageDirection.INCOMING
                    else -> MessageDirection.OUTGOING
                }
                val status = when (item.optString("status")) {
                    MessageStatus.SENDING.name, MessageStatus.FAILED.name -> MessageStatus.FAILED
                    else -> MessageStatus.DELIVERED
                }
                val kind = when (item.optString("kind")) {
                    MessageKind.VOICE.name -> MessageKind.VOICE
                    MessageKind.IMAGE.name -> MessageKind.IMAGE
                    MessageKind.CALL.name -> MessageKind.CALL
                    else -> MessageKind.TEXT
                }
                messages += ChatMessage(
                    localId = localId,
                    messageId = item.optInt("messageId", 0),
                    direction = direction,
                    text = item.optString("text"),
                    timestamp = item.optLong("timestamp", 0L),
                    status = if (kind == MessageKind.CALL) MessageStatus.DELIVERED else status,
                    kind = kind,
                    voiceDurationMs = item.optInt("voiceDurationMs", 0),
                    voiceFileName = item.optString("voiceFileName").takeIf { it.isNotBlank() },
                    callDurationMs = item.optInt("callDurationMs", 0),
                    callOutcome = item.optString("callOutcome").let { raw ->
                        CallOutcome.entries.firstOrNull { it.name == raw }
                            ?: if (kind == MessageKind.CALL) CallOutcome.COMPLETED else null
                    },
                    imageFileName = item.optString("imageFileName").takeIf { it.isNotBlank() },
                    imageWidth = item.optInt("imageWidth", 0),
                    imageHeight = item.optInt("imageHeight", 0),
                )
            }
            messages.takeLast(MAX_HISTORY)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveMessages(peerDeviceId: String, messages: List<ChatMessage>) {
        val array = JSONArray()
        for (message in messages.takeLast(MAX_HISTORY)) {
            array.put(
                JSONObject()
                    .put("localId", message.localId)
                    .put("messageId", message.messageId)
                    .put("direction", message.direction.name)
                    .put("text", message.text)
                    .put("timestamp", message.timestamp)
                    .put("status", message.status.name)
                    .put("kind", message.kind.name)
                    .put("voiceDurationMs", message.voiceDurationMs)
                    .put("voiceFileName", message.voiceFileName ?: "")
                    .put("callDurationMs", message.callDurationMs)
                    .put("callOutcome", message.callOutcome?.name ?: "")
                    .put("imageFileName", message.imageFileName ?: "")
                    .put("imageWidth", message.imageWidth)
                    .put("imageHeight", message.imageHeight),
            )
        }
        prefs.edit().putString(historyKey(peerDeviceId), array.toString()).apply()
    }

    private fun parseProfile(raw: String): Profile? = try {
        val json = JSONObject(raw)
        val nickname = json.optString("nickname").trim().take(16).ifEmpty { "新用户" }
        Profile(
            deviceId = json.optString("deviceId").ifBlank { UUID.randomUUID().toString() },
            nickname = nickname,
            shortCode = ShortCodes.normalize(json.optString("shortCode")) ?: ShortCodes.fromNickname(nickname),
            gender = Gender.fromWire(json.optInt("gender", 0)),
            age = json.optInt("age", 25).coerceIn(18, 80),
            ageVisible = json.optBoolean("ageVisible", false),
            avatarId = json.optInt("avatarId", 0).coerceIn(0, 63),
            intentMask = json.optInt("intentMask", 0) and 0x0F,
            interestsMask = json.optInt("interestsMask", 0) and 0xFFFF,
        )
    } catch (_: Exception) {
        null
    }

    private fun historyKey(peerDeviceId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(peerDeviceId.toByteArray(Charsets.UTF_8))
        return "chat_" + digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    companion object {
        private const val KEY_PROFILE = "profile"
        private const val MAX_HISTORY = 200
    }
}
