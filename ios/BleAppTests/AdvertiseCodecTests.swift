import XCTest
@testable import BleApp

final class AdvertiseCodecTests: XCTestCase {
    func testRoundTripsAllProfileFieldsThroughUuid() {
        let profile = AdvertisedProfile(
            gender: .female,
            age: 27,
            ageVisible: true,
            avatarId: 42,
            intentMask: 0b0101,
            interestsMask: 0b1000_0000_0000_0101,
            shortCode: "A7K",
            nonce: 0xBEEF
        )
        let bytes = AdvertiseCodec.encode(profile)
        XCTAssertEqual(bytes.count, 16)
        XCTAssertEqual(bytes[0], 0x42)
        XCTAssertEqual(bytes[3], 0x41)
        XCTAssertEqual(AdvertiseCodec.decode(bytes), profile)

        let text = AdvertiseCodec.toUuidString(bytes)
        XCTAssertEqual(text.count, 36)
        XCTAssertTrue(text.hasPrefix("424c4541-"))
        XCTAssertEqual(AdvertiseCodec.fromUuidString(text), bytes)
        XCTAssertEqual(AdvertiseCodec.fromUuidString(text.uppercased()), bytes)

        // Flags AD structure (3 bytes) + complete 128-bit UUID list (2 + 16 bytes) = 21 of 31 bytes.
        XCTAssertEqual(3 + 2 + bytes.count, 21)
    }

    func testHiddenAgeIsNotLeakedInPayload() {
        let profile = AdvertisedProfile(
            gender: .secret,
            age: 33,
            ageVisible: false,
            avatarId: 3,
            intentMask: 0,
            interestsMask: 0,
            shortCode: "000",
            nonce: 1
        )
        let decoded = AdvertiseCodec.decode(AdvertiseCodec.encode(profile))
        XCTAssertNotNil(decoded)
        XCTAssertEqual(decoded?.ageVisible, false)
        XCTAssertEqual(decoded?.age, 0)
        XCTAssertEqual(decoded?.gender, .secret)
    }

    func testRejectsForeignOrMalformedPayloads() {
        let valid = AdvertiseCodec.encode(
            AdvertisedProfile(
                gender: .male,
                age: 25,
                ageVisible: true,
                avatarId: 1,
                intentMask: 1,
                interestsMask: 1,
                shortCode: "APZ",
                nonce: 2
            )
        )
        XCTAssertNil(AdvertiseCodec.decode(Data(count: 15)))
        var foreign = valid
        foreign[0] = 0x00
        XCTAssertNil(AdvertiseCodec.decode(foreign))
        var wrongVersion = valid
        wrongVersion[4] = wrongVersion[4] & 0x0F
        XCTAssertNil(AdvertiseCodec.decode(wrongVersion))
        XCTAssertNil(AdvertiseCodec.fromUuidString("not-a-uuid"))
    }

    func testShortCodesMatchSharedFnvVectors() {
        XCTAssertEqual(ShortCodes.fromNickname("新用户"), "EJZ")
        XCTAssertEqual(ShortCodes.fromNickname("Alice"), "APZ")
        XCTAssertEqual(ShortCodes.fromNickname("test"), "QLH")
        XCTAssertEqual(ShortCodes.encode(ShortCodes.toValue("A7K")!), "A7K")
        XCTAssertEqual(ShortCodes.encode(0), "000")
        XCTAssertEqual(ShortCodes.toValue("ZZZ"), 46655)
        XCTAssertNil(ShortCodes.toValue("A7"))
        XCTAssertNil(ShortCodes.toValue("A-K"))
        XCTAssertEqual(ShortCodes.normalize(" a7k "), "A7K")
        XCTAssertNil(ShortCodes.normalize("A7K!"))
    }

    func testProfileAdvertisedRespectsVisibilityAndMasks() {
        let profile = Profile(
            deviceId: "device-1",
            nickname: "新用户",
            shortCode: "EJZ",
            gender: .other,
            age: 30,
            ageVisible: false,
            avatarId: 99,
            intentMask: 0xFF,
            interestsMask: 0x1FFFF
        )
        let advertised = profile.advertised(nonce: 0x1BEEF)
        XCTAssertEqual(advertised.age, 0)
        XCTAssertEqual(advertised.ageVisible, false)
        XCTAssertEqual(advertised.avatarId, 63)
        XCTAssertEqual(advertised.intentMask, 0x0F)
        XCTAssertEqual(advertised.interestsMask, 0xFFFF)
        XCTAssertEqual(advertised.nonce, 0xBEEF)
    }
}
