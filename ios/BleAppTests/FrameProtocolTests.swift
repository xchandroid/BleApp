import XCTest
@testable import BleApp

final class FrameProtocolTests: XCTestCase {
    func testEncodesHeaderFieldsBigEndian() throws {
        let bytes = try FrameProtocol.encode(
            Frame(type: FrameType.text, messageId: 0x1234, payload: Data([1, 2, 3]))
        )
        XCTAssertEqual(
            bytes,
            Data([0x42, 0x4C, 0x01, 0x02, 0x00, 0x03, 0x12, 0x34, 0x01, 0x02, 0x03])
        )
        XCTAssertEqual(
            FrameProtocol.aad(type: FrameType.text, messageId: 0x1234),
            Data([0x01, 0x02, 0x12, 0x34])
        )
    }

    func testReassemblesFramesFromTwentyByteChunksWithNoise() throws {
        let frames = [
            Frame(type: FrameType.hello, messageId: 1, payload: Data((0..<140).map { UInt8($0) })),
            Frame(type: FrameType.text, messageId: 2, payload: Data("你好，BLE".utf8)),
            Frame(type: FrameType.ack, messageId: 2, payload: Data()),
        ]
        var stream = Data()
        for frame in frames {
            stream.append(try FrameProtocol.encode(frame))
        }
        var noisy = Data([0x00, 0x42, 0x11, 0x42])
        noisy.append(stream)

        let assembler = FrameProtocol.Assembler()
        var result: [Frame] = []
        for chunk in FrameProtocol.chunks(noisy, chunkSize: 20) {
            result.append(contentsOf: assembler.feed(chunk))
        }
        XCTAssertEqual(result, frames)
    }

    func testFrameSplitAtHeaderBoundaryIsDeliveredLater() throws {
        let frame = Frame(type: FrameType.text, messageId: 7, payload: Data("hello".utf8))
        let encoded = try FrameProtocol.encode(frame)
        let assembler = FrameProtocol.Assembler()
        XCTAssertTrue(assembler.feed(encoded.subdata(in: 0..<3)).isEmpty)
        XCTAssertTrue(assembler.feed(encoded.subdata(in: 3..<8)).isEmpty)
        XCTAssertEqual(assembler.feed(encoded.subdata(in: 8..<encoded.count)), [frame])
    }

    func testRejectsPayloadAboveLimit() {
        let oversized = Frame(
            type: FrameType.text,
            messageId: 1,
            payload: Data(count: FrameProtocol.maxPayload + 1)
        )
        XCTAssertThrowsError(try FrameProtocol.encode(oversized))
    }

    func testRejectsInvalidMessageId() {
        let invalid = Frame(type: FrameType.text, messageId: 0x10000, payload: Data())
        XCTAssertThrowsError(try FrameProtocol.encode(invalid))
    }
}
