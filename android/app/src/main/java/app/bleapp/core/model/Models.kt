package app.bleapp.core.model

enum class Gender(val wire: Int, val label: String) {
    SECRET(0, "保密"),
    MALE(1, "男"),
    FEMALE(2, "女"),
    OTHER(3, "其他");

    companion object {
        fun fromWire(wire: Int): Gender = entries.firstOrNull { it.wire == wire } ?: SECRET
    }
}

data class TagOption(val mask: Int, val label: String)

object ProfileTags {
    val intents = listOf(
        TagOption(1, "聊天"),
        TagOption(2, "交友"),
        TagOption(4, "约饭"),
        TagOption(8, "一起玩"),
    )

    val interests = listOf(
        TagOption(1, "音乐"),
        TagOption(2, "运动"),
        TagOption(4, "电影"),
        TagOption(8, "阅读"),
        TagOption(16, "旅行"),
        TagOption(32, "美食"),
        TagOption(64, "游戏"),
        TagOption(128, "摄影"),
        TagOption(256, "科技"),
        TagOption(512, "艺术"),
        TagOption(1024, "宠物"),
        TagOption(2048, "咖啡"),
        TagOption(4096, "户外"),
        TagOption(8192, "健身"),
        TagOption(16384, "动漫"),
        TagOption(32768, "学习"),
    )

    const val AVATAR_COUNT = 64

    private val avatarColors = listOf(
        0xFF2563EB, 0xFF0D9488, 0xFFEA580C, 0xFFDC2626,
        0xFF7C3AED, 0xFFDB2777, 0xFF0891B2, 0xFF65A30D,
        0xFFD97706, 0xFF4F46E5, 0xFF059669, 0xFFBE123C,
        0xFF9333EA, 0xFF0284C7, 0xFF16A34A, 0xFFB45309,
    )

    fun labelsFor(mask: Int, options: List<TagOption>): List<String> =
        options.filter { mask and it.mask != 0 }.map { it.label }

    fun avatarColor(avatarId: Int): Long =
        avatarColors[Math.floorMod(avatarId, avatarColors.size)]
}

data class Profile(
    val deviceId: String,
    val nickname: String,
    val shortCode: String,
    val gender: Gender,
    val age: Int,
    val ageVisible: Boolean,
    val avatarId: Int,
    val intentMask: Int,
    val interestsMask: Int,
) {
    fun advertised(nonce: Int): AdvertisedProfile = AdvertisedProfile(
        gender = gender,
        age = if (ageVisible) age.coerceIn(0, 127) else 0,
        ageVisible = ageVisible,
        avatarId = avatarId.coerceIn(0, ProfileTags.AVATAR_COUNT - 1),
        intentMask = intentMask and 0x0F,
        interestsMask = interestsMask and 0xFFFF,
        shortCode = shortCode,
        nonce = nonce and 0xFFFF,
        nickname = nickname,
    )
}

data class AdvertisedProfile(
    val gender: Gender,
    val age: Int,
    val ageVisible: Boolean,
    val avatarId: Int,
    val intentMask: Int,
    val interestsMask: Int,
    val shortCode: String,
    val nonce: Int,
    val nickname: String = "",
)

data class NearbyPeer(
    val id: String,
    val advertised: AdvertisedProfile,
    val rssi: Int,
    val lastSeen: Long,
)

data class DiscoveryFilter(
    val gender: Gender? = null,
    val onlyWithAge: Boolean = false,
) {
    fun matches(peer: NearbyPeer): Boolean {
        val profile = peer.advertised
        if (gender != null && profile.gender != gender) return false
        if (onlyWithAge && !profile.ageVisible) return false
        return true
    }
}

enum class MessageDirection { OUTGOING, INCOMING }

enum class MessageStatus { SENDING, DELIVERED, FAILED }

enum class MessageKind { TEXT, VOICE, IMAGE, CALL }

data class ChatMessage(
    val localId: String,
    val messageId: Int,
    val direction: MessageDirection,
    val text: String,
    val timestamp: Long,
    val status: MessageStatus,
    val kind: MessageKind = MessageKind.TEXT,
    val voiceDurationMs: Int = 0,
    val voiceFileName: String? = null,
    val progress: Int? = null,
    val callDurationMs: Int = 0,
    val callOutcome: CallOutcome? = null,
    val imageFileName: String? = null,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
)
