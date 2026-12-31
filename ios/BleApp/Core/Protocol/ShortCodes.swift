import Foundation

enum ShortCodes {
    private static let alphabet = Array("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ")
    private static let base = 36
    static let modulus = 46656 // 36^3

    static func fromNickname(_ nickname: String) -> String {
        let trimmed = nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        let input = trimmed.isEmpty ? "新用户" : trimmed
        var hash: UInt32 = 2166136261
        for byte in input.utf8 {
            hash ^= UInt32(byte)
            hash = hash &* 16777619
        }
        return encode(Int(hash % UInt32(modulus)))
    }

    static func encode(_ value: Int) -> String {
        let normalized = ((value % modulus) + modulus) % modulus
        let first = normalized / (base * base)
        let second = (normalized / base) % base
        let third = normalized % base
        return String(alphabet[first]) + String(alphabet[second]) + String(alphabet[third])
    }

    static func toValue(_ code: String) -> Int? {
        guard let normalized = normalize(code) else { return nil }
        var value = 0
        for char in normalized {
            guard let index = alphabet.firstIndex(of: char) else { return nil }
            value = value * base + index
        }
        return value
    }

    static func normalize(_ code: String) -> String? {
        let trimmed = code.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard trimmed.count == 3 else { return nil }
        for char in trimmed where !alphabet.contains(char) {
            return nil
        }
        return trimmed
    }
}
