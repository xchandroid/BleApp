package app.bleapp.ble

import app.bleapp.core.model.ChatMessage
import app.bleapp.core.model.DiscoveryFilter
import app.bleapp.core.model.NearbyPeer
import app.bleapp.core.model.PingStats
import app.bleapp.core.model.Profile
import app.bleapp.core.model.SpeedTestResult
import java.util.UUID

enum class AppScreen { DISCOVERY, PROFILE, CHAT }

enum class BleAvailability { CHECKING, READY, NEEDS_PERMISSION, BLUETOOTH_OFF, LOCATION_OFF, UNSUPPORTED }

enum class LinkState { CONNECTING, HANDSHAKING, CONNECTED, WAITING, DISCONNECTED }

enum class CallPhase { OUTGOING, INCOMING, ACTIVE }

data class CallState(
    val phase: CallPhase,
    val id: String = UUID.randomUUID().toString(),
    val incoming: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    val connectedAt: Long? = null,
    val muted: Boolean = false,
    val speakerOn: Boolean = true,
    val bluetoothHeadsetOn: Boolean = false,
)

enum class SpeedTestStatus { RUNNING, DONE, FAILED }

data class SpeedSummary(
    val upBps: Long,
    val upDelivery: Int,
    val upBytes: Long,
    val downBps: Long,
    val downDelivery: Int,
    val downBytes: Long,
)

data class SpeedTestState(
    val sessionId: Int,
    val initiator: Boolean,
    val status: SpeedTestStatus,
    val startedAtMs: Long,
    val durationMs: Int = 4000,
    val phaseText: String = "",
    val summary: SpeedSummary? = null,
    val error: String? = null,
)

data class ChatState(
    val peer: Profile,
    val messages: List<ChatMessage> = emptyList(),
    val link: LinkState = LinkState.CONNECTING,
    val disconnectReason: String? = null,
    val signalRssi: Int? = null,
    val call: CallState? = null,
    val mtu: Int = 23,
    val txBps: Long = 0L,
    val rxBps: Long = 0L,
    val speedTest: SpeedTestState? = null,
    val pingStats: PingStats? = null,
    val pingRunning: Boolean = false,
)

data class UiState(
    val screen: AppScreen = AppScreen.DISCOVERY,
    val availability: BleAvailability = BleAvailability.CHECKING,
    val profile: Profile,
    val profileVisible: Boolean = true,
    val nearby: List<NearbyPeer> = emptyList(),
    val filter: DiscoveryFilter = DiscoveryFilter(),
    val scanning: Boolean = false,
    val advertising: Boolean = false,
    val connectingPeerId: String? = null,
    val awaitingPeerConfirm: Boolean = false,
    val incomingConnectRequest: Profile? = null,
    val chat: ChatState? = null,
    val notice: String? = null,
)
