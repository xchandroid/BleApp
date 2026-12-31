import CoreBluetooth
import Foundation

enum BleConstants {
    static let serviceUUID = CBUUID(string: "8E4D0001-6B7A-4C3E-9F2A-1B2C3D4E5F60")
    static let rxUUID = CBUUID(string: "8E4D0002-6B7A-4C3E-9F2A-1B2C3D4E5F60")
    static let txUUID = CBUUID(string: "8E4D0003-6B7A-4C3E-9F2A-1B2C3D4E5F60")

    static let chunkSize = 20
    static let connectTimeoutMs = 12000
    static let helloTimeoutMs = 8000
    static let ackTimeoutMs = 8000
    static let ackMaxRetries = 2
    static let notifyPaceMs = 12
    static let scanPruneSeconds: TimeInterval = 2.0
    static let peerStaleMs: TimeInterval = 15000
    static let maxTextChars = 500
    static let maxHistory = 200
    static let maxRecentIds = 256
    static let byeFlushMs = 180
}
