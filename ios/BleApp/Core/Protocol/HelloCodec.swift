import Foundation

struct HelloPayload {
    let profile: Profile
    let publicKey: Data
}

enum HelloCodec {
    private struct Wire: Codable {
        let deviceId: String?
        let nickname: String?
        let shortCode: String?
        let gender: Int?
        let age: Int?
        let ageVisible: Bool?
        let avatarId: Int?
        let intentMask: Int?
        let interestsMask: Int?
        let publicKey: String?
    }

    static func encode(profile: Profile, publicKey: Data) -> Data {
        let wire = Wire(
            deviceId: profile.deviceId,
            nickname: profile.nickname,
            shortCode: profile.shortCode,
            gender: profile.gender.rawValue,
            age: profile.age,
            ageVisible: profile.ageVisible,
            avatarId: profile.avatarId,
            intentMask: profile.intentMask,
            interestsMask: profile.interestsMask,
            publicKey: publicKey.base64EncodedString()
        )
        return (try? JSONEncoder().encode(wire)) ?? Data()
    }

    static func decode(_ payload: Data) -> HelloPayload? {
        guard let wire = try? JSONDecoder().decode(Wire.self, from: payload) else { return nil }
        let deviceId = String((wire.deviceId ?? "").trimmingCharacters(in: .whitespacesAndNewlines).prefix(64))
        let nickname = String((wire.nickname ?? "").trimmingCharacters(in: .whitespacesAndNewlines).prefix(32))
        guard !deviceId.isEmpty, !nickname.isEmpty,
              let keyText = wire.publicKey,
              let publicKey = Data(base64Encoded: keyText),
              publicKey.count == 65 else {
            return nil
        }
        let shortCode = wire.shortCode.flatMap { ShortCodes.normalize($0) } ?? ShortCodes.fromNickname(nickname)
        let profile = Profile(
            deviceId: deviceId,
            nickname: nickname,
            shortCode: shortCode,
            gender: Gender.fromWire(wire.gender ?? 0),
            age: min(max(wire.age ?? 0, 0), 127),
            ageVisible: wire.ageVisible ?? false,
            avatarId: min(max(wire.avatarId ?? 0, 0), 63),
            intentMask: (wire.intentMask ?? 0) & 0x0F,
            interestsMask: (wire.interestsMask ?? 0) & 0xFFFF
        )
        return HelloPayload(profile: profile, publicKey: publicKey)
    }
}
