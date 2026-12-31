import Foundation

enum AppScreen: Equatable {
    case discovery
    case profile
    case chat
}

enum BleAvailability: Equatable {
    case checking
    case ready
    case needsPermission
    case bluetoothOff
    case unsupported
}

enum LinkState: Equatable {
    case connecting
    case handshaking
    case connected
    case disconnected
}

struct ChatState {
    var peer: Profile
    var messages: [ChatMessage] = []
    var link: LinkState = .connecting
    var disconnectReason: String? = nil
}

struct UiState {
    var screen: AppScreen = .discovery
    var availability: BleAvailability = .checking
    var profile: Profile
    var profileVisible = true
    var nearby: [NearbyPeer] = []
    var filter = DiscoveryFilter()
    var scanning = false
    var advertising = false
    var connectingPeerId: String? = nil
    var chat: ChatState? = nil
    var notice: String? = nil
}
