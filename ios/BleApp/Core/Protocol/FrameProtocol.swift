import Foundation

enum FrameProtocolError: Error {
    case invalidMessageId
    case payloadTooLarge
}

enum FrameType {
    static let hello: UInt8 = 0x01
    static let text: UInt8 = 0x02
    static let ack: UInt8 = 0x03
    static let bye: UInt8 = 0x04
}

struct Frame: Equatable {
    let type: UInt8
    let messageId: Int
    let payload: Data
}

/// Byte-stream frame placed on the GATT characteristic and split into 20-byte ATT payloads.
/// Header (8 bytes, big endian):
///   0 'B', 1 'L', 2 version, 3 type, 4..5 payload length, 6..7 message id
enum FrameProtocol {
    static let magic0: UInt8 = 0x42
    static let magic1: UInt8 = 0x4C
    static let version: UInt8 = 1
    static let headerSize = 8
    static let maxPayload = 4096
    static let chunkSize = 20

    static func encode(_ frame: Frame) throws -> Data {
        guard frame.messageId >= 0, frame.messageId <= 0xFFFF else {
            throw FrameProtocolError.invalidMessageId
        }
        guard frame.payload.count <= maxPayload else {
            throw FrameProtocolError.payloadTooLarge
        }
        let length = frame.payload.count
        var out = Data(capacity: headerSize + length)
        out.append(magic0)
        out.append(magic1)
        out.append(version)
        out.append(frame.type)
        out.append(UInt8((length >> 8) & 0xFF))
        out.append(UInt8(length & 0xFF))
        out.append(UInt8((frame.messageId >> 8) & 0xFF))
        out.append(UInt8(frame.messageId & 0xFF))
        out.append(frame.payload)
        return out
    }

    /// Additional authenticated data bound to the AES-GCM ciphertext.
    static func aad(type: UInt8, messageId: Int) -> Data {
        Data([
            version,
            type,
            UInt8((messageId >> 8) & 0xFF),
            UInt8(messageId & 0xFF),
        ])
    }

    static func chunks(_ data: Data, chunkSize: Int = FrameProtocol.chunkSize) -> [Data] {
        guard chunkSize > 0, !data.isEmpty else { return [] }
        let bytes = [UInt8](data)
        var out: [Data] = []
        out.reserveCapacity((bytes.count + chunkSize - 1) / chunkSize)
        var offset = 0
        while offset < bytes.count {
            let end = min(offset + chunkSize, bytes.count)
            out.append(Data(bytes[offset..<end]))
            offset = end
        }
        return out
    }

    final class Assembler {
        private var buffer = Data()

        func reset() {
            buffer = Data()
        }

        func feed(_ chunk: Data) -> [Frame] {
            guard !chunk.isEmpty else { return [] }
            buffer.append(chunk)
            let bytes = [UInt8](buffer)
            var frames: [Frame] = []
            var offset = 0
            while bytes.count - offset >= headerSize {
                if bytes[offset] != magic0 || bytes[offset + 1] != magic1 {
                    offset += 1
                    continue
                }
                let frameVersion = bytes[offset + 2]
                let type = bytes[offset + 3]
                let length = (Int(bytes[offset + 4]) << 8) | Int(bytes[offset + 5])
                if frameVersion != version || type == 0 || length > maxPayload {
                    offset += 1
                    continue
                }
                if bytes.count - offset < headerSize + length {
                    break
                }
                let messageId = (Int(bytes[offset + 6]) << 8) | Int(bytes[offset + 7])
                let payload = Data(bytes[(offset + headerSize)..<(offset + headerSize + length)])
                frames.append(Frame(type: type, messageId: messageId, payload: payload))
                offset += headerSize + length
            }
            if offset >= bytes.count {
                buffer = Data()
            } else if offset > 0 {
                buffer = Data(bytes[offset...])
            }
            return frames
        }
    }
}
