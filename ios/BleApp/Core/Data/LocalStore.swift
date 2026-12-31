import CryptoKit
import Foundation

final class LocalStore {
    private let defaults: UserDefaults
    private let profileKey = "bleapp.v1.profile"
    private let maxHistory = 200

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    func loadOrCreateProfile() -> Profile {
        if let data = defaults.data(forKey: profileKey),
           let saved = try? JSONDecoder().decode(Profile.self, from: data) {
            return saveProfile(saved)
        }
        let nickname = "新用户"
        let created = Profile(
            deviceId: UUID().uuidString.lowercased(),
            nickname: nickname,
            shortCode: ShortCodes.fromNickname(nickname),
            gender: .secret,
            age: 25,
            ageVisible: false,
            avatarId: Int.random(in: 0..<ProfileTags.avatarCount),
            intentMask: 0,
            interestsMask: 0
        )
        return saveProfile(created)
    }

    @discardableResult
    func saveProfile(_ profile: Profile) -> Profile {
        let trimmed = profile.nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        let nickname = trimmed.isEmpty ? "新用户" : String(trimmed.prefix(16))
        let shortCode = ShortCodes.normalize(profile.shortCode) ?? ShortCodes.fromNickname(nickname)
        let sanitized = Profile(
            deviceId: profile.deviceId,
            nickname: nickname,
            shortCode: shortCode,
            gender: profile.gender,
            age: min(max(profile.age, 18), 80),
            ageVisible: profile.ageVisible,
            avatarId: min(max(profile.avatarId, 0), 63),
            intentMask: profile.intentMask & 0x0F,
            interestsMask: profile.interestsMask & 0xFFFF
        )
        if let data = try? JSONEncoder().encode(sanitized) {
            defaults.set(data, forKey: profileKey)
        }
        return sanitized
    }

    func loadMessages(peerDeviceId: String) -> [ChatMessage] {
        guard let data = defaults.data(forKey: historyKey(peerDeviceId)),
              let messages = try? JSONDecoder().decode([ChatMessage].self, from: data) else {
            return []
        }
        return Array(messages.suffix(maxHistory))
    }

    func saveMessages(peerDeviceId: String, messages: [ChatMessage]) {
        let trimmed = Array(messages.suffix(maxHistory))
        if let data = try? JSONEncoder().encode(trimmed) {
            defaults.set(data, forKey: historyKey(peerDeviceId))
        }
    }

    private func historyKey(_ peerDeviceId: String) -> String {
        let digest = SHA256.hash(data: Data(peerDeviceId.utf8))
        let hex = digest.map { String(format: "%02x", $0) }.joined()
        return "bleapp.v1.chat_" + hex
    }
}
