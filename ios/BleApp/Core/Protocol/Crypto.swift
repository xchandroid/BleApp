import CryptoKit
import Foundation

enum CryptoError: Error {
    case keyNotDerived
    case payloadTooShort
    case invalidPublicKey
}

/// Ephemeral P-256 ECDH + HKDF-SHA256 + AES-256-GCM, byte-for-byte compatible with the Android side.
/// Wire format of an encrypted payload: nonce(12) || ciphertext || tag(16).
enum Crypto {
    static let salt = Data("BleApp/v1/salt".utf8)
    static let info = Data("BleApp/v1/aes256gcm".utf8)
    private static let keySize = 32
    private static let nonceSize = 12
    private static let tagSize = 16

    static func randomNonce16() -> Int {
        Int.random(in: 0..<0x10000)
    }

    static func hkdfSha256(ikm: Data, salt: Data, info: Data, length: Int) -> Data {
        let effectiveSalt = salt.isEmpty ? Data(count: 32) : salt
        let prk = Data(HMAC<SHA256>.authenticationCode(for: ikm, using: SymmetricKey(data: effectiveSalt)))
        let macKey = SymmetricKey(data: prk)
        var output = Data()
        var previous = Data()
        var counter: UInt8 = 1
        while output.count < length {
            var message = Data()
            message.append(previous)
            message.append(info)
            message.append(counter)
            previous = Data(HMAC<SHA256>.authenticationCode(for: message, using: macKey))
            output.append(previous)
            counter = counter &+ 1
        }
        return Data(output.prefix(length))
    }

    final class Session {
        private let privateKey: P256.KeyAgreement.PrivateKey
        private var sessionKey: SymmetricKey?
        let publicKeyRaw: Data

        init() {
            let key = P256.KeyAgreement.PrivateKey()
            privateKey = key
            publicKeyRaw = key.publicKey.x963Representation
        }

        var hasKey: Bool { sessionKey != nil }

        func deriveKey(peerPublicKeyRaw: Data) throws {
            guard peerPublicKeyRaw.count == 65, peerPublicKeyRaw.first == 0x04 else {
                throw CryptoError.invalidPublicKey
            }
            let peer = try P256.KeyAgreement.PublicKey(x963Representation: peerPublicKeyRaw)
            let shared = try privateKey.sharedSecretFromKeyAgreement(with: peer)
            let ikm = shared.withUnsafeBytes { Data(Array($0)) }
            let keyData = Crypto.hkdfSha256(ikm: ikm, salt: Crypto.salt, info: Crypto.info, length: Crypto.keySize)
            sessionKey = SymmetricKey(data: keyData)
        }

        func encrypt(_ plaintext: Data, aad: Data) throws -> Data {
            guard let key = sessionKey else { throw CryptoError.keyNotDerived }
            let nonce = AES.GCM.Nonce()
            let nonceData = nonce.withUnsafeBytes { Data(Array($0)) }
            let sealed = try AES.GCM.seal(plaintext, using: key, nonce: nonce, authenticating: aad)
            var out = Data(capacity: nonceData.count + sealed.ciphertext.count + sealed.tag.count)
            out.append(nonceData)
            out.append(sealed.ciphertext)
            out.append(sealed.tag)
            return out
        }

        func decrypt(_ payload: Data, aad: Data) throws -> Data {
            guard let key = sessionKey else { throw CryptoError.keyNotDerived }
            guard payload.count >= Crypto.nonceSize + Crypto.tagSize else {
                throw CryptoError.payloadTooShort
            }
            let nonceData = Data(payload.prefix(Crypto.nonceSize))
            let nonce = try AES.GCM.Nonce(data: nonceData)
            let tag = Data(payload.suffix(Crypto.tagSize))
            let ciphertext = Data(payload.dropFirst(Crypto.nonceSize).dropLast(Crypto.tagSize))
            let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ciphertext, tag: tag)
            return try AES.GCM.open(box, using: key, authenticating: aad)
        }
    }
}
