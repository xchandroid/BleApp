import XCTest
@testable import BleApp

final class CryptoTests: XCTestCase {
    func testTwoSessionsDeriveSameKeyAndExchangeEncryptedTextBothWays() throws {
        let alice = Crypto.Session()
        let bob = Crypto.Session()
        try alice.deriveKey(peerPublicKeyRaw: bob.publicKeyRaw)
        try bob.deriveKey(peerPublicKeyRaw: alice.publicKeyRaw)

        let aad = FrameProtocol.aad(type: FrameType.text, messageId: 42)
        let plaintext = Data("你好 Bob".utf8)
        let ciphertext = try alice.encrypt(plaintext, aad: aad)
        XCTAssertNotEqual(ciphertext, plaintext)
        XCTAssertEqual(try bob.decrypt(ciphertext, aad: aad), plaintext)

        let reply = try bob.encrypt(Data("hi Alice".utf8), aad: aad)
        XCTAssertEqual(try alice.decrypt(reply, aad: aad), Data("hi Alice".utf8))
    }

    func testTamperedCiphertextIsRejected() throws {
        let alice = Crypto.Session()
        let bob = Crypto.Session()
        try alice.deriveKey(peerPublicKeyRaw: bob.publicKeyRaw)
        try bob.deriveKey(peerPublicKeyRaw: alice.publicKeyRaw)
        let aad = FrameProtocol.aad(type: FrameType.text, messageId: 1)
        var ciphertext = try alice.encrypt(Data("secret".utf8), aad: aad)
        ciphertext[ciphertext.index(before: ciphertext.endIndex)] ^= 0x01
        XCTAssertThrowsError(try bob.decrypt(ciphertext, aad: aad))
    }

    func testWrongMessageIdInAadIsRejected() throws {
        let alice = Crypto.Session()
        let bob = Crypto.Session()
        try alice.deriveKey(peerPublicKeyRaw: bob.publicKeyRaw)
        try bob.deriveKey(peerPublicKeyRaw: alice.publicKeyRaw)
        let ciphertext = try alice.encrypt(
            Data("secret".utf8),
            aad: FrameProtocol.aad(type: FrameType.text, messageId: 1)
        )
        XCTAssertThrowsError(
            try bob.decrypt(ciphertext, aad: FrameProtocol.aad(type: FrameType.text, messageId: 2))
        )
    }

    func testInvalidPeerPublicKeyIsRejected() {
        let alice = Crypto.Session()
        XCTAssertThrowsError(try alice.deriveKey(peerPublicKeyRaw: Data(count: 65)))
        XCTAssertThrowsError(try alice.deriveKey(peerPublicKeyRaw: Data([0x04, 0x01])))
        XCTAssertFalse(alice.hasKey)
    }

    func testRawPublicKeysAreUncompressed65BytePoints() {
        let session = Crypto.Session()
        XCTAssertEqual(session.publicKeyRaw.count, 65)
        XCTAssertEqual(session.publicKeyRaw.first, 0x04)
    }

    func testHelloPayloadRoundTripsProfileAndPublicKey() {
        let profile = Profile(
            deviceId: "device-1",
            nickname: "阿K",
            shortCode: "A7K",
            gender: .male,
            age: 26,
            ageVisible: true,
            avatarId: 9,
            intentMask: 3,
            interestsMask: 0x0015
        )
        let publicKey = Crypto.Session().publicKeyRaw
        let encoded = HelloCodec.encode(profile: profile, publicKey: publicKey)
        let decoded = HelloCodec.decode(encoded)
        XCTAssertNotNil(decoded)
        XCTAssertEqual(decoded?.profile, profile)
        XCTAssertEqual(decoded?.publicKey, publicKey)
    }

    func testHelloRejectsMalformedPayload() {
        XCTAssertNil(HelloCodec.decode(Data("not json".utf8)))
        XCTAssertNil(HelloCodec.decode(Data()))
    }
}
