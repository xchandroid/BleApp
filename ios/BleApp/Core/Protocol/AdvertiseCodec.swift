import Foundation

/// Compact 128-bit advertising payload (16 bytes). Both Android and iOS can
/// carry it as a 128-bit service UUID because CoreBluetooth only advertises
/// service UUIDs and a local name.
///
/// byte 0..3   AppID "BLEA" (0x42 0x4C 0x45 0x41)
/// byte 4      version(4 high bits) | gender(2) | ageVisible(1) | reserved(1)
/// byte 5      age(7 low bits) | reserved(1)
/// byte 6      avatarId(6 low bits) | reserved(2)
/// byte 7      intentMask(4 low bits) | reserved(4)
/// byte 8..9   interestsMask (big endian)
/// byte 10..11 nicknameCode 0..46655 (big endian, 3 Base36 chars)
/// byte 12..13 nonce (big endian)
/// byte 14..15 reserved
enum AdvertiseCodec {
    static let version = 1
    static let length = 16

    private static let appId: [UInt8] = [0x42, 0x4C, 0x45, 0x41]

    static func encode(_ profile: AdvertisedProfile) -> Data {
        var out = [UInt8](repeating: 0, count: length)
        for index in appId.indices {
            out[index] = appId[index]
        }
        out[4] = UInt8(
            ((version & 0x0F) << 4)
                | ((profile.gender.rawValue & 0x03) << 2)
                | (profile.ageVisible ? 0x02 : 0)
        )
        out[5] = UInt8(profile.ageVisible ? min(max(profile.age, 0), 127) : 0)
        out[6] = UInt8(min(max(profile.avatarId, 0), 63))
        out[7] = UInt8(profile.intentMask & 0x0F)
        let interests = profile.interestsMask & 0xFFFF
        out[8] = UInt8((interests >> 8) & 0xFF)
        out[9] = UInt8(interests & 0xFF)
        let code = ShortCodes.toValue(profile.shortCode)
            ?? ShortCodes.toValue(ShortCodes.fromNickname(profile.shortCode))
            ?? 0
        out[10] = UInt8((code >> 8) & 0xFF)
        out[11] = UInt8(code & 0xFF)
        let nonce = profile.nonce & 0xFFFF
        out[12] = UInt8((nonce >> 8) & 0xFF)
        out[13] = UInt8(nonce & 0xFF)
        return Data(out)
    }

    static func decode(_ bytes: Data) -> AdvertisedProfile? {
        guard bytes.count == length else { return nil }
        let b = [UInt8](bytes)
        for index in appId.indices where b[index] != appId[index] {
            return nil
        }
        let flags = Int(b[4])
        let version = (flags >> 4) & 0x0F
        guard version == AdvertiseCodec.version else { return nil }
        let gender = Gender.fromWire((flags >> 2) & 0x03)
        let ageVisible = (flags & 0x02) != 0
        let age = Int(b[5]) & 0x7F
        let avatarId = Int(b[6]) & 0x3F
        let intentMask = Int(b[7]) & 0x0F
        let interests = (Int(b[8]) << 8) | Int(b[9])
        let nicknameCode = (Int(b[10]) << 8) | Int(b[11])
        let nonce = (Int(b[12]) << 8) | Int(b[13])
        return AdvertisedProfile(
            gender: gender,
            age: ageVisible ? age : 0,
            ageVisible: ageVisible,
            avatarId: avatarId,
            intentMask: intentMask,
            interestsMask: interests,
            shortCode: ShortCodes.encode(nicknameCode),
            nonce: nonce
        )
    }

    static func toUuidString(_ bytes: Data) -> String {
        guard bytes.count == length else { return "" }
        let hex = [UInt8](bytes).map { String(format: "%02x", $0) }.joined()
        let chars = Array(hex)
        func slice(_ start: Int, _ end: Int) -> String { String(chars[start..<end]) }
        return "\(slice(0, 8))-\(slice(8, 12))-\(slice(12, 16))-\(slice(16, 20))-\(slice(20, 32))"
    }

    static func fromUuidString(_ value: String) -> Data? {
        let hex = value.replacingOccurrences(of: "-", with: "")
        guard hex.count == 32 else { return nil }
        let chars = Array(hex)
        var out = [UInt8]()
        out.reserveCapacity(length)
        var index = 0
        while index < 32 {
            guard let high = chars[index].hexDigitValue,
                  let low = chars[index + 1].hexDigitValue else {
                return nil
            }
            out.append(UInt8((high << 4) | low))
            index += 2
        }
        return Data(out)
    }
}
