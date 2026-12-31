import Foundation

enum Gender: Int, Codable, CaseIterable, Equatable {
    case secret = 0
    case male = 1
    case female = 2
    case other = 3

    var label: String {
        switch self {
        case .secret: return "保密"
        case .male: return "男"
        case .female: return "女"
        case .other: return "其他"
        }
    }

    static func fromWire(_ wire: Int) -> Gender {
        Gender(rawValue: wire) ?? .secret
    }
}

struct TagOption: Identifiable {
    let mask: Int
    let label: String
    var id: Int { mask }
}

enum ProfileTags {
    static let intents: [TagOption] = [
        TagOption(mask: 1, label: "聊天"),
        TagOption(mask: 2, label: "交友"),
        TagOption(mask: 4, label: "约饭"),
        TagOption(mask: 8, label: "一起玩"),
    ]

    static let interests: [TagOption] = [
        TagOption(mask: 1, label: "音乐"),
        TagOption(mask: 2, label: "运动"),
        TagOption(mask: 4, label: "电影"),
        TagOption(mask: 8, label: "阅读"),
        TagOption(mask: 16, label: "旅行"),
        TagOption(mask: 32, label: "美食"),
        TagOption(mask: 64, label: "游戏"),
        TagOption(mask: 128, label: "摄影"),
        TagOption(mask: 256, label: "科技"),
        TagOption(mask: 512, label: "艺术"),
        TagOption(mask: 1024, label: "宠物"),
        TagOption(mask: 2048, label: "咖啡"),
        TagOption(mask: 4096, label: "户外"),
        TagOption(mask: 8192, label: "健身"),
        TagOption(mask: 16384, label: "动漫"),
        TagOption(mask: 32768, label: "学习"),
    ]

    static let avatarCount = 64

    private static let avatarColors: [UInt32] = [
        0xFF2563EB, 0xFF0D9488, 0xFFEA580C, 0xFFDC2626,
        0xFF7C3AED, 0xFFDB2777, 0xFF0891B2, 0xFF65A30D,
        0xFFD97706, 0xFF4F46E5, 0xFF059669, 0xFFBE123C,
        0xFF9333EA, 0xFF0284C7, 0xFF16A34A, 0xFFB45309,
    ]

    static func labels(for mask: Int, options: [TagOption]) -> [String] {
        options.filter { mask & $0.mask != 0 }.map(\.label)
    }

    static func avatarColor(_ avatarId: Int) -> UInt32 {
        let count = avatarColors.count
        let index = ((avatarId % count) + count) % count
        return avatarColors[index]
    }
}

struct AdvertisedProfile: Equatable {
    let gender: Gender
    let age: Int
    let ageVisible: Bool
    let avatarId: Int
    let intentMask: Int
    let interestsMask: Int
    let shortCode: String
    let nonce: Int
}

struct Profile: Codable, Equatable {
    var deviceId: String
    var nickname: String
    var shortCode: String
    var gender: Gender
    var age: Int
    var ageVisible: Bool
    var avatarId: Int
    var intentMask: Int
    var interestsMask: Int

    func advertised(nonce: Int) -> AdvertisedProfile {
        AdvertisedProfile(
            gender: gender,
            age: ageVisible ? min(max(age, 0), 127) : 0,
            ageVisible: ageVisible,
            avatarId: min(max(avatarId, 0), ProfileTags.avatarCount - 1),
            intentMask: intentMask & 0x0F,
            interestsMask: interestsMask & 0xFFFF,
            shortCode: shortCode,
            nonce: nonce & 0xFFFF
        )
    }
}

struct NearbyPeer: Identifiable, Equatable {
    let id: String
    let advertised: AdvertisedProfile
    let rssi: Int
    let lastSeen: TimeInterval
}

struct DiscoveryFilter: Equatable {
    var gender: Gender? = nil
    var onlyWithAge: Bool = false

    func matches(_ peer: NearbyPeer) -> Bool {
        let profile = peer.advertised
        if let gender = gender, profile.gender != gender { return false }
        if onlyWithAge && !profile.ageVisible { return false }
        return true
    }
}

enum MessageDirection: String, Codable, Equatable {
    case outgoing = "OUTGOING"
    case incoming = "INCOMING"
}

enum MessageStatus: String, Codable, Equatable {
    case sending = "SENDING"
    case delivered = "DELIVERED"
    case failed = "FAILED"
}

struct ChatMessage: Codable, Equatable, Identifiable {
    let localId: String
    let messageId: Int
    let direction: MessageDirection
    let text: String
    let timestamp: TimeInterval
    var status: MessageStatus

    var id: String { localId }
}
