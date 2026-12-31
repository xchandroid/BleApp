@file:Suppress("DEPRECATION")

package app.bleapp.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.net.Uri
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import app.bleapp.core.data.LocalStore
import app.bleapp.core.media.CallAudioEngine
import app.bleapp.core.media.ImageTools
import app.bleapp.core.media.VoiceRecorder
import app.bleapp.core.model.AdvertisedProfile
import app.bleapp.core.model.CallOutcome
import app.bleapp.core.model.CallRecords
import app.bleapp.core.model.ChatMessage
import app.bleapp.core.model.DiscoveryFilter
import app.bleapp.core.model.MessageDirection
import app.bleapp.core.model.MessageKind
import app.bleapp.core.model.MessageStatus
import app.bleapp.core.model.NearbyPeer
import app.bleapp.core.model.PingStats
import app.bleapp.core.model.Profile
import app.bleapp.core.model.SlidingRateMeter
import app.bleapp.core.model.SpeedMetrics
import app.bleapp.core.model.SpeedTestResult
import app.bleapp.core.protocol.AdvertiseCodec
import app.bleapp.core.protocol.Crypto
import app.bleapp.core.protocol.FrameProtocol
import app.bleapp.core.protocol.HelloCodec
import app.bleapp.core.protocol.ImageCodec
import app.bleapp.core.protocol.SpeedTestCodec
import app.bleapp.core.protocol.ShortCodes
import app.bleapp.core.protocol.VoiceCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.random.Random

private const val TAG = "BleAppBle"

/**
 * Single-peer BLE transport. Both phones advertise while on the discovery screen;
 * the phone that taps a card becomes the GATT central, the other one the GATT server.
 * No bonding or passkey is used: the link is secured with an app-layer P-256 ECDH handshake.
 */
class BleController(
    private val context: Context,
    private val store: LocalStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _ui = MutableStateFlow(UiState(profile = store.loadOrCreateProfile()))
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    val requiredPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private sealed interface Role {
        data object None : Role
        data class Central(val device: BluetoothDevice) : Role
        data class Peripheral(val device: BluetoothDevice) : Role
    }

    private class PendingOutgoing(
        val localId: String,
        val frame: ByteArray,
        var attempts: Int = 0,
        var ackJob: Job? = null,
    )

    private class PendingVoicePart(
        val localId: String,
        val groupId: Int,
        val partIndex: Int,
        val frame: ByteArray,
        var attempts: Int = 0,
        var ackJob: Job? = null,
    )

    private class ActiveVoiceSend(
        val localId: String,
        val groupId: Int,
        val totalBytes: Int,
        val durationMs: Int,
        val audioParts: List<ByteArray>,
        var nextPartIndex: Int = 0,
        var ackedCount: Int = 0,
        var inFlightCount: Int = 0,
    )

    private class IncomingVoiceBuffer(
        val partCount: Int,
        val totalBytes: Int,
        val durationMs: Int,
        val createdAt: Long,
        val parts: MutableMap<Int, ByteArray> = mutableMapOf(),
    )

    private class PendingImagePart(
        val localId: String,
        val groupId: Int,
        val partIndex: Int,
        val frame: ByteArray,
        var attempts: Int = 0,
        var ackJob: Job? = null,
    )

    private class ActiveImageSend(
        val localId: String,
        val groupId: Int,
        val totalBytes: Int,
        val width: Int,
        val height: Int,
        val imageParts: List<ByteArray>,
        var nextPartIndex: Int = 0,
        var ackedCount: Int = 0,
        var inFlightCount: Int = 0,
    )

    private class IncomingImageBuffer(
        val partCount: Int,
        val totalBytes: Int,
        val width: Int,
        val height: Int,
        val createdAt: Long,
        val parts: MutableMap<Int, ByteArray> = mutableMapOf(),
    )

    private var appInForeground = true
    private var scanning = false
    private var scanStartedAt = 0L
    private var advertising = false
    private var autoReconnectJob: Job? = null
    private var autoReconnectTarget: BluetoothDevice? = null
    private var autoReconnectSeenAt = 0L
    private var nextAutoReconnectAt = 0L
    private var pruneJob: Job? = null
    private var advertiseCallback: AdvertiseCallback? = null
    private var advertisingSetCallback: AdvertisingSetCallback? = null
    private val devices = mutableMapOf<String, BluetoothDevice>()

    private var gattServer: BluetoothGattServer? = null
    private var serverReady = false
    private var serverRx: BluetoothGattCharacteristic? = null
    private var serverTx: BluetoothGattCharacteristic? = null
    private var serverDevice: BluetoothDevice? = null

    private var role: Role = Role.None
    private var gattClient: BluetoothGatt? = null
    private var clientRx: BluetoothGattCharacteristic? = null
    private var clientTx: BluetoothGattCharacteristic? = null
    private var clientWriting = false
    private var clientWritingAudio = false
    private var clientNormalWriteFirstFailMs = 0L
    private var normalWriteRetryJob: Job? = null
    private var audioWriteJob: Job? = null
    private val clientWriteQueue = ArrayDeque<ByteArray>()
    private val clientAudioQueue = ArrayDeque<ByteArray>()
    private val clientBulkQueue = ArrayDeque<ByteArray>()
    private val clientSpeedQueue = ArrayDeque<ByteArray>()
    private var clientWritingSpeed = false
    private var clientWritingBulk = false
    private var speedWriteRetryJob: Job? = null
    private var bulkWriteRetryJob: Job? = null
    private var serverNotifyJob: Job? = null
    private val serverNotifyQueue = ArrayDeque<ByteArray>()
    private val serverAudioQueue = ArrayDeque<ByteArray>()
    private val serverBulkQueue = ArrayDeque<ByteArray>()
    private val serverSpeedQueue = ArrayDeque<ByteArray>()
    private var lastServerNotifyAtMs = 0L
    private var serverNotifyCallbackSeen = false
    private var negotiatedMtu = BleConstants.DEFAULT_ATT_MTU
    private var mtuJob: Job? = null
    private var centralHelloStarted = false
    private var mtuFallbackTried = false

    private var assembler = FrameProtocol.Assembler()
    private var crypto: Crypto.Session? = null
    private var peerProfile: Profile? = null
    private var helloJob: Job? = null
    private var pendingIncomingPeer: Profile? = null
    private var rejectFlushJob: Job? = null
    private var signalJob: Job? = null
    private var nextMessageId = 1
    private val pendingMessages = mutableMapOf<Int, PendingOutgoing>()
    private val pendingVoiceParts = mutableMapOf<Int, PendingVoicePart>()
    private var activeVoiceSend: ActiveVoiceSend? = null
    private val voiceSendQueue = ArrayDeque<ActiveVoiceSend>()
    private val pendingImageParts = mutableMapOf<Int, PendingImagePart>()
    private var activeImageSend: ActiveImageSend? = null
    private val imageSendQueue = ArrayDeque<ActiveImageSend>()
    private val incomingImageBuffers = mutableMapOf<Int, IncomingImageBuffer>()
    private val incomingVoiceBuffers = mutableMapOf<Int, IncomingVoiceBuffer>()
    private val recentIncomingIds = LinkedHashSet<Int>()
    private var callAudioEngine: CallAudioEngine? = null
    private var callTimeoutJob: Job? = null
    private var ringtone: Ringtone? = null
    private val rateMeter = SlidingRateMeter()
    private var rateMeterJob: Job? = null
    private var burstJob: Job? = null
    private var burstReportTimeoutJob: Job? = null
    private var burstRxWatchJob: Job? = null
    private var pingJob: Job? = null
    @Volatile private var speedTestSuppressLogs = false
    private var localBurstSentBytes = 0L
    private var localBurstSentFrames = 0
    private var localBurstElapsedMs = 1
    private var speedTwoWayInitiator = false
    private var leg1SessionId = 0
    private var leg2SessionId = 0
    private var leg1Result: SpeedTestResult? = null
    private var mySendingSessionId: Int? = null
    private val pingTokens = mutableSetOf<Int>()
    private val pingRtts = mutableListOf<Long>()
    private val burstRxBuffers = mutableMapOf<Int, BurstRxBuffer>()

    private data class BurstRxBuffer(
        val startedAtMs: Long,
        var frames: Int = 0,
        var bytes: Int = 0,
        val seqs: HashSet<Int> = HashSet(),
    )

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) refreshEnvironment()
        }
    }

    init {
        ContextCompat.registerReceiver(
            context,
            stateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    fun refreshEnvironment() {
        val bluetoothAdapter = adapter
        val availability = when {
            bluetoothAdapter == null ||
                !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) ->
                BleAvailability.UNSUPPORTED
            !hasPermissions() -> BleAvailability.NEEDS_PERMISSION
            !bluetoothAdapter.isEnabled -> BleAvailability.BLUETOOTH_OFF
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.R && !isLocationEnabled() -> BleAvailability.LOCATION_OFF
            else -> BleAvailability.READY
        }
        val changed = _ui.value.availability != availability
        _ui.update { it.copy(availability = availability) }
        if (availability != BleAvailability.READY) {
            stopScanInternal()
            stopAdvertisingInternal()
            if (role != Role.None) {
                failActiveSession(if (availability == BleAvailability.BLUETOOTH_OFF) "蓝牙已关闭" else "蓝牙不可用")
            }
            closeGattServer()
        } else {
            ensureGattServer()
        }
        if (changed || availability == BleAvailability.READY) syncDiscovery()
    }

    fun setInForeground(inForeground: Boolean) {
        if (appInForeground == inForeground) return
        appInForeground = inForeground
        if (inForeground) refreshEnvironment() else {
            stopScanInternal()
            stopAdvertisingInternal()
            cancelAutoReconnect()
        }
    }

    fun setProfileVisible(visible: Boolean) {
        if (_ui.value.profileVisible == visible) return
        _ui.update { it.copy(profileVisible = visible) }
        syncDiscovery()
    }

    fun openProfile() {
        if (role != Role.None || _ui.value.connectingPeerId != null) return
        _ui.update { it.copy(screen = AppScreen.PROFILE) }
        syncDiscovery()
    }

    fun closeProfile() {
        _ui.update { it.copy(screen = AppScreen.DISCOVERY) }
        syncDiscovery()
    }

    fun saveProfile(profile: Profile) {
        val nickname = profile.nickname.trim().take(16).ifEmpty { "新用户" }
        val sanitized = store.saveProfile(
            profile.copy(
                nickname = nickname,
                shortCode = ShortCodes.fromNickname(nickname),
                age = profile.age.coerceIn(18, 80),
            ),
        )
        _ui.update { it.copy(profile = sanitized, screen = AppScreen.DISCOVERY) }
        syncDiscovery()
    }

    fun updateFilter(filter: DiscoveryFilter) {
        _ui.update { it.copy(filter = filter) }
    }

    fun clearNotice() {
        _ui.update { it.copy(notice = null) }
    }

    fun connectTo(peerId: String) {
        val state = _ui.value
        if (state.screen != AppScreen.DISCOVERY || state.connectingPeerId != null || role != Role.None) return
        if (state.availability != BleAvailability.READY) return
        val device = devices[peerId] ?: run {
            _ui.update { it.copy(notice = "设备已离开附近，请刷新列表") }
            return
        }
        nextAutoReconnectAt = 0L
        startCentralConnection(device, connectingPeerId = peerId)
    }

    @SuppressLint("MissingPermission")
    private fun startCentralConnection(device: BluetoothDevice, connectingPeerId: String?) {
        stopScanInternal()
        stopAdvertisingInternal()
        resetTransportState()
        role = Role.Central(device)
        crypto = Crypto.Session()
        val reconnecting = _ui.value.screen == AppScreen.CHAT
        _ui.update { state ->
            val chat = state.chat
            if (state.screen == AppScreen.CHAT && chat != null && chat.link != LinkState.CONNECTED) {
                state.copy(
                    connectingPeerId = null,
                    notice = null,
                    chat = chat.copy(link = LinkState.CONNECTING, disconnectReason = null),
                )
            } else {
                state.copy(connectingPeerId = connectingPeerId, notice = null)
            }
        }
        Log.d(TAG, if (reconnecting) "reconnect addr=${device.address}" else "connectTo peer=$connectingPeerId addr=${device.address}")
        val gatt = try {
            device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (error: Exception) {
            Log.w(TAG, "connectGatt threw", error)
            null
        }
        if (gatt == null) {
            failActiveSession("无法发起连接")
            return
        }
        if (role !is Role.Central) {
            try {
                gatt.close()
            } catch (_: Exception) {
                // Session already ended from an early callback.
            }
            return
        }
        if (gattClient == null) gattClient = gatt
        Log.d(TAG, "connectGatt returned")
        startSessionTimeout(BleConstants.CONNECT_TIMEOUT_MS)
    }

    fun sendText(raw: String) {
        val text = raw.trim().take(BleConstants.MAX_TEXT_CHARS)
        if (text.isEmpty()) return
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED) return
        val messageId = allocateMessageId()
        val frameBytes = buildTextFrame(text, messageId) ?: return
        val message = ChatMessage(
            localId = UUID.randomUUID().toString(),
            messageId = messageId,
            direction = MessageDirection.OUTGOING,
            text = text,
            timestamp = System.currentTimeMillis(),
            status = MessageStatus.SENDING,
        )
        appendMessage(message)
        dispatchText(messageId, message.localId, frameBytes)
    }

    fun startSpeedTest() {
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED || role == Role.None) return
        if (chat.call != null) {
            _ui.update { it.copy(notice = "语音通话中，请先结束通话再测速") }
            return
        }
        if (chat.speedTest?.status == SpeedTestStatus.RUNNING) return
        val session = crypto ?: return
        if (!session.hasKey) return

        burstJob?.cancel()
        burstReportTimeoutJob?.cancel()
        burstRxWatchJob?.cancel()
        burstRxBuffers.clear()
        speedTwoWayInitiator = true
        leg1SessionId = Random.nextInt(1, Int.MAX_VALUE)
        leg2SessionId = 0
        leg1Result = null
        speedTestSuppressLogs = true
        val durationMs = BleConstants.SPEED_TEST_DURATION_MS.toInt()
        val phaseText = "第 1/2 阶段：本机 → 对方"
        _ui.update { st ->
            val c = st.chat ?: return@update st
            st.copy(
                chat = c.copy(
                    speedTest = SpeedTestState(
                        sessionId = leg1SessionId,
                        initiator = true,
                        status = SpeedTestStatus.RUNNING,
                        startedAtMs = System.currentTimeMillis(),
                        durationMs = durationMs,
                        phaseText = phaseText,
                    ),
                ),
            )
        }
        startSpeedTestWatch()
        runLocalBurst(leg1SessionId, durationMs, phaseText)
    }

    private fun startSpeedTestWatch() {
        burstRxWatchJob?.cancel()
        burstRxWatchJob = scope.launch {
            delay(BleConstants.SPEED_TEST_REPORT_TIMEOUT_MS + 25000L)
            if (_ui.value.chat?.speedTest?.status == SpeedTestStatus.RUNNING) {
                failSpeedTest("测速超时或链路异常，请重试")
            }
        }
    }

    private fun failSpeedTest(reason: String) {
        speedTestSuppressLogs = false
        burstJob?.cancel()
        burstReportTimeoutJob?.cancel()
        burstRxWatchJob?.cancel()
        mySendingSessionId = null
        _ui.update { st ->
            val c = st.chat ?: return@update st
            val cs = c.speedTest ?: return@update st
            if (cs.status != SpeedTestStatus.RUNNING) st
            else st.copy(chat = c.copy(speedTest = cs.copy(status = SpeedTestStatus.FAILED, error = reason)))
        }
    }

    private fun buildSpeedSummary(leg1: SpeedTestResult, leg2: SpeedTestResult): SpeedSummary {
        val up = if (speedTwoWayInitiator) leg1 else leg2
        val down = if (speedTwoWayInitiator) leg2 else leg1
        return SpeedSummary(
            upBps = up.receiverBytesPerSec,
            upDelivery = up.deliveryPercent,
            upBytes = up.receivedBytes,
            downBps = down.receiverBytesPerSec,
            downDelivery = down.deliveryPercent,
            downBytes = down.receivedBytes,
        )
    }

    private fun finishSpeedTest(leg2: SpeedTestResult) {
        val l1 = leg1Result
        if (l1 == null) {
            failSpeedTest("测速统计不完整，请重试")
            return
        }
        burstRxWatchJob?.cancel()
        burstReportTimeoutJob?.cancel()
        speedTestSuppressLogs = false
        val summary = buildSpeedSummary(l1, leg2)
        _ui.update { st ->
            val c = st.chat ?: return@update st
            val cs = c.speedTest ?: return@update st
            st.copy(chat = c.copy(speedTest = cs.copy(status = SpeedTestStatus.DONE, summary = summary, phaseText = "", error = null)))
        }
        Log.d(TAG, "speedTest twoWay done initiator=$speedTwoWayInitiator up=${summary.upBps}B/s(${summary.upDelivery}%) down=${summary.downBps}B/s(${summary.downDelivery}%)")
    }

    private fun runLocalBurst(sessionId: Int, durationMs: Int, phaseText: String) {
        burstJob?.cancel()
        burstReportTimeoutJob?.cancel()
        localBurstSentBytes = 0L
        localBurstSentFrames = 0
        localBurstElapsedMs = 1
        mySendingSessionId = sessionId
        speedTestSuppressLogs = true
        _ui.update { st ->
            val c = st.chat ?: return@update st
            val cs = c.speedTest
            if (cs == null || cs.status != SpeedTestStatus.RUNNING) st
            else st.copy(
                chat = c.copy(
                    speedTest = cs.copy(
                        sessionId = sessionId,
                        startedAtMs = System.currentTimeMillis(),
                        durationMs = durationMs,
                        phaseText = phaseText,
                    ),
                ),
            )
        }

        val session = crypto ?: run {
            mySendingSessionId = null
            return
        }
        val burstDataSize = (currentChunkSize() - 45).coerceIn(64, SpeedTestCodec.BURST_DATA_MAX_BYTES)
        val pool = ByteArray(64 * 1024).also { Random.nextBytes(it) }
        burstJob = scope.launch {
            val t0 = SystemClock.elapsedRealtime()
            var seq = 0
            while (isActive) {
                val elapsed = SystemClock.elapsedRealtime() - t0
                if (elapsed >= durationMs) break
                if (crypto !== session || _ui.value.chat?.link != LinkState.CONNECTED || role == Role.None) break
                val isCentral = role is Role.Central
                val backlog = if (isCentral) clientSpeedQueue.size else serverSpeedQueue.size
                if (backlog >= BleConstants.SPEED_TEST_QUEUE_CHUNKS_MAX) {
                    delay(2)
                    continue
                }
                val data = ByteArray(burstDataSize)
                val maxOffset = pool.size - burstDataSize
                val offset = (seq * burstDataSize) % maxOffset
                pool.copyInto(data, 0, offset, offset + burstDataSize)
                sendEncryptedSpeedMessage(SpeedTestCodec.encodeBurst(sessionId, seq, data))
                seq++
            }
            if (mySendingSessionId == sessionId) mySendingSessionId = null
            val sendElapsed = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
            localBurstSentFrames = seq
            localBurstSentBytes = seq.toLong() * burstDataSize
            localBurstElapsedMs = sendElapsed.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if (isActive && crypto === session && role != Role.None && _ui.value.chat?.link == LinkState.CONNECTED) {
                sendEncryptedSpeedMessage(
                    SpeedTestCodec.encodeBurstEnd(
                        SpeedTestCodec.Message.BurstEnd(sessionId, seq, localBurstSentBytes.toInt(), localBurstElapsedMs),
                    ),
                )
                burstReportTimeoutJob?.cancel()
                burstReportTimeoutJob = scope.launch {
                    delay(BleConstants.SPEED_TEST_REPORT_TIMEOUT_MS)
                    val cur = _ui.value.chat?.speedTest
                    if (cur != null && cur.sessionId == sessionId && cur.status == SpeedTestStatus.RUNNING && mySendingSessionId != sessionId) {
                        failSpeedTest("对方统计回报超时，请重试")
                    }
                }
            } else {
                speedTestSuppressLogs = false
            }
        }
    }

    fun startPingTest() {
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED || chat.pingRunning || role == Role.None) return
        pingJob?.cancel()
        pingTokens.clear()
        pingRtts.clear()
        _ui.update { st ->
            val c = st.chat ?: return@update st
            st.copy(chat = c.copy(pingRunning = true))
        }
        pingJob = scope.launch {
            val total = BleConstants.SPEED_TEST_PING_COUNT
            repeat(total) {
                if (_ui.value.chat?.link != LinkState.CONNECTED || crypto == null) return@launch
                var token = Random.nextInt(1, Int.MAX_VALUE)
                while (pingTokens.contains(token)) token = Random.nextInt(1, Int.MAX_VALUE)
                pingTokens.add(token)
                sendEncryptedSpeedMessage(SpeedTestCodec.encodePing(token, SystemClock.elapsedRealtime()))
                delay(150)
            }
            delay(1500)
            if (_ui.value.chat?.link == LinkState.CONNECTED) {
                val stats = SpeedMetrics.summarizePing(pingRtts.toList(), total)
                _ui.update { st ->
                    val c = st.chat ?: return@update st
                    st.copy(chat = c.copy(pingStats = stats, pingRunning = false))
                }
            } else {
                _ui.update { st ->
                    val c = st.chat ?: return@update st
                    st.copy(chat = c.copy(pingRunning = false))
                }
            }
        }
    }

    private fun sendEncryptedSpeedMessage(plain: ByteArray) {
        val session = crypto ?: return
        if (!session.hasKey || role == Role.None) return
        val messageId = allocateMessageId()
        val payload = session.encrypt(plain, FrameProtocol.aad(FrameProtocol.Type.SPEED_TEST, messageId))
        val frame = FrameProtocol.encode(FrameProtocol.Frame(FrameProtocol.Type.SPEED_TEST, messageId, payload))
        val chunks = FrameProtocol.chunks(frame, currentChunkSize())
        when (role) {
            is Role.Central -> {
                clientSpeedQueue.addAll(chunks)
                pumpClientWrites()
            }
            is Role.Peripheral -> {
                serverSpeedQueue.addAll(chunks)
                pumpServerNotifications()
            }
            Role.None -> Unit
        }
    }

    private fun handleSpeedTest(frame: FrameProtocol.Frame) {
        val session = crypto ?: return
        if (!session.hasKey || _ui.value.chat?.link != LinkState.CONNECTED) return
        val plain = try {
            session.decrypt(frame.payload, FrameProtocol.aad(FrameProtocol.Type.SPEED_TEST, frame.messageId))
        } catch (_: Exception) {
            return
        }
        val msg = SpeedTestCodec.decode(plain) ?: return
        when (msg) {
            is SpeedTestCodec.Message.Ping -> {
                sendEncryptedSpeedMessage(SpeedTestCodec.encodePong(msg.token, msg.t0Ms))
            }
            is SpeedTestCodec.Message.Pong -> {
                if (pingTokens.remove(msg.token)) {
                    pingRtts.add((SystemClock.elapsedRealtime() - msg.t0Ms).coerceAtLeast(0L))
                }
            }
            is SpeedTestCodec.Message.StartBurst -> {
                if (speedTwoWayInitiator || msg.sessionId == leg1SessionId) return
                leg2SessionId = msg.sessionId
                if (leg1Result == null) {
                    failSpeedTest("第 1 阶段统计缺失，请重试")
                    return
                }
                runLocalBurst(msg.sessionId, msg.durationMs, "第 2/2 阶段：本机 → 对方")
            }
            is SpeedTestCodec.Message.Burst -> {
                val now = SystemClock.elapsedRealtime()
                val currentSt = _ui.value.chat?.speedTest
                if (mySendingSessionId != msg.sessionId) {
                    val existing = burstRxBuffers[msg.sessionId]
                    val buf = if (existing == null) {
                        if (burstRxBuffers.size >= 4) {
                            val oldestKey = burstRxBuffers.minByOrNull { it.value.startedAtMs }?.key
                            if (oldestKey != null) burstRxBuffers.remove(oldestKey)
                        }
                        BurstRxBuffer(startedAtMs = now).also { burstRxBuffers[msg.sessionId] = it }
                    } else {
                        existing
                    }
                    if (buf.seqs.add(msg.seq)) {
                        buf.frames++
                        buf.bytes += msg.data.size
                    }
                }
                if (currentSt == null || currentSt.status != SpeedTestStatus.RUNNING) {
                    if (mySendingSessionId != null) return
                    speedTwoWayInitiator = false
                    leg1SessionId = msg.sessionId
                    leg2SessionId = 0
                    leg1Result = null
                    speedTestSuppressLogs = true
                    _ui.update { st ->
                        val c = st.chat ?: return@update st
                        val cs = c.speedTest
                        if (cs != null && cs.status == SpeedTestStatus.RUNNING) return@update st
                        st.copy(
                            notice = "对方正在发起双向测速…",
                            chat = c.copy(
                                speedTest = SpeedTestState(
                                    sessionId = msg.sessionId,
                                    initiator = false,
                                    status = SpeedTestStatus.RUNNING,
                                    startedAtMs = System.currentTimeMillis(),
                                    durationMs = BleConstants.SPEED_TEST_DURATION_MS.toInt(),
                                    phaseText = "第 1/2 阶段：对方 → 本机",
                                ),
                            ),
                        )
                    }
                    startSpeedTestWatch()
                }
            }
            is SpeedTestCodec.Message.BurstEnd -> {
                val now = SystemClock.elapsedRealtime()
                val buf = burstRxBuffers.remove(msg.sessionId)
                val receivedFrames = buf?.frames ?: 0
                val receivedBytes = buf?.bytes ?: 0
                val windowMs = (if (buf != null) now - buf.startedAtMs else msg.elapsedMs.toLong()).coerceAtLeast(1L)
                sendEncryptedSpeedMessage(
                    SpeedTestCodec.encodeBurstReport(
                        SpeedTestCodec.Message.BurstReport(
                            sessionId = msg.sessionId,
                            receivedFrames = receivedFrames,
                            receivedBytes = receivedBytes,
                            windowMs = windowMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        ),
                    ),
                )
                val result = SpeedTestResult(
                    senderBytesPerSec = msg.dataBytes.toLong() * 1000L / msg.elapsedMs.coerceAtLeast(1),
                    receiverBytesPerSec = receivedBytes.toLong() * 1000L / windowMs,
                    deliveryPercent = SpeedMetrics.deliveryPercent(msg.frameCount, receivedFrames),
                    sentBytes = msg.dataBytes.toLong(),
                    receivedBytes = receivedBytes.toLong(),
                    durationMs = windowMs,
                )
                if (msg.sessionId == leg1SessionId) {
                    leg1Result = result
                    _ui.update { st ->
                        val c = st.chat ?: return@update st
                        val cs = c.speedTest ?: return@update st
                        if (cs.status != SpeedTestStatus.RUNNING) st
                        else st.copy(chat = c.copy(speedTest = cs.copy(phaseText = "第 1 阶段完成，准备回程测速…")))
                    }
                } else {
                    finishSpeedTest(result)
                }
            }
            is SpeedTestCodec.Message.BurstReport -> {
                val cur = _ui.value.chat?.speedTest ?: return
                if (cur.status != SpeedTestStatus.RUNNING || mySendingSessionId != null) return
                val isLeg1Report = speedTwoWayInitiator && msg.sessionId == leg1SessionId && leg2SessionId == 0
                val isLeg2Report = !speedTwoWayInitiator && msg.sessionId == leg2SessionId
                if (!isLeg1Report && !isLeg2Report) return
                burstReportTimeoutJob?.cancel()
                val result = SpeedTestResult(
                    senderBytesPerSec = localBurstSentBytes * 1000L / localBurstElapsedMs.coerceAtLeast(1),
                    receiverBytesPerSec = msg.receivedBytes.toLong() * 1000L / msg.windowMs.coerceAtLeast(1),
                    deliveryPercent = SpeedMetrics.deliveryPercent(localBurstSentFrames, msg.receivedFrames),
                    sentBytes = localBurstSentBytes,
                    receivedBytes = msg.receivedBytes.toLong(),
                    durationMs = msg.windowMs.toLong(),
                )
                if (isLeg1Report) {
                    leg1Result = result
                    val s2Candidate = Random.nextInt(1, Int.MAX_VALUE)
                    val s2 = if (s2Candidate == leg1SessionId) s2Candidate xor 1 else s2Candidate
                    leg2SessionId = s2
                    val durationMs = BleConstants.SPEED_TEST_DURATION_MS.toInt()
                    sendEncryptedSpeedMessage(SpeedTestCodec.encodeStartBurst(SpeedTestCodec.Message.StartBurst(s2, durationMs)))
                    _ui.update { st ->
                        val c = st.chat ?: return@update st
                        val cs = c.speedTest ?: return@update st
                        st.copy(
                            chat = c.copy(
                                speedTest = cs.copy(
                                    sessionId = s2,
                                    startedAtMs = System.currentTimeMillis(),
                                    durationMs = durationMs,
                                    phaseText = "第 2/2 阶段：对方 → 本机",
                                ),
                            ),
                        )
                    }
                } else {
                    finishSpeedTest(result)
                }
            }
        }
    }

    fun resendMessage(localId: String) {
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED) return
        val message = chat.messages.firstOrNull { it.localId == localId } ?: return
        if (message.direction != MessageDirection.OUTGOING || message.status != MessageStatus.FAILED) return
        if (message.kind == MessageKind.VOICE) {
            val file = resolveVoiceFile(message.voiceFileName)
            if (file == null || !file.exists() || file.length() == 0L) {
                _ui.update { it.copy(notice = "语音文件不存在，无法重发") }
                return
            }
            if (enqueueVoiceSend(message.localId, file, message.voiceDurationMs)) {
                updateMessageStatus(message.localId, MessageStatus.SENDING, progress = 0)
                pumpVoiceSendQueue()
            }
            return
        }
        if (message.kind == MessageKind.IMAGE) {
            val file = resolveImageFile(message.imageFileName)
            if (file == null || !file.exists() || file.length() == 0L) {
                _ui.update { it.copy(notice = "图片文件不存在，无法重发") }
                return
            }
            if (enqueueImageSend(message.localId, file, message.imageWidth, message.imageHeight)) {
                updateMessageStatus(message.localId, MessageStatus.SENDING, progress = 0)
                pumpImageSendQueue()
            }
            return
        }
        val messageId = allocateMessageId()
        val frameBytes = buildTextFrame(message.text, messageId) ?: return
        updateMessageStatus(localId, MessageStatus.SENDING, messageId)
        dispatchText(messageId, localId, frameBytes)
    }

    fun sendVoice(fileName: String, durationMs: Int) {
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED) return
        val file = resolveVoiceFile(fileName)
        if (file == null || !file.exists() || file.length() == 0L || file.length() > VoiceCodec.MAX_AUDIO_BYTES) {
            file?.delete()
            _ui.update { it.copy(notice = "语音文件无效，发送失败") }
            return
        }
        val actualDuration = durationMs.coerceIn(
            BleConstants.VOICE_MIN_DURATION_MS.toInt(),
            BleConstants.VOICE_MAX_DURATION_MS.toInt(),
        )
        val message = ChatMessage(
            localId = UUID.randomUUID().toString(),
            messageId = 0,
            direction = MessageDirection.OUTGOING,
            text = "",
            timestamp = System.currentTimeMillis(),
            status = MessageStatus.SENDING,
            kind = MessageKind.VOICE,
            voiceDurationMs = actualDuration,
            voiceFileName = file.name,
            progress = 0,
        )
        if (!enqueueVoiceSend(message.localId, file, actualDuration)) return
        appendMessage(message)
        pumpVoiceSendQueue()
    }

    fun resolveVoiceFile(fileName: String?): File? {
        if (fileName.isNullOrBlank() || fileName != File(fileName).name) return null
        return File(File(context.filesDir, VoiceRecorder.VOICE_DIR), fileName)
    }

    private fun enqueueVoiceSend(localId: String, file: File, durationMs: Int): Boolean {
        val bytes = try {
            file.readBytes()
        } catch (_: Exception) {
            _ui.update { it.copy(notice = "读取语音文件失败") }
            return false
        }
        val parts = try {
            VoiceCodec.splitAudio(bytes)
        } catch (_: Exception) {
            _ui.update { it.copy(notice = "语音过长，超出蓝牙发送限制") }
            return false
        }
        var groupId = Random.nextInt(1, Int.MAX_VALUE)
        while (incomingVoiceBuffers.containsKey(groupId)) groupId = Random.nextInt(1, Int.MAX_VALUE)
        voiceSendQueue.addLast(
            ActiveVoiceSend(
                localId = localId,
                groupId = groupId,
                totalBytes = bytes.size,
                durationMs = durationMs.coerceIn(VoiceCodec.MIN_DURATION_MS, VoiceCodec.MAX_DURATION_MS),
                audioParts = parts,
            ),
        )
        return true
    }

    private fun pumpVoiceSendQueue() {
        if (activeVoiceSend != null) return
        if (_ui.value.chat?.link != LinkState.CONNECTED) {
            voiceSendQueue.clear()
            return
        }
        val next = voiceSendQueue.removeFirstOrNull() ?: return
        activeVoiceSend = next
        fillVoiceSendWindow(next)
    }

    private fun fillVoiceSendWindow(task: ActiveVoiceSend) {
        while (activeVoiceSend === task &&
            task.nextPartIndex < task.audioParts.size &&
            task.inFlightCount < BleConstants.PART_WINDOW
        ) {
            val index = task.nextPartIndex
            task.nextPartIndex++
            task.inFlightCount++
            sendVoicePart(task, index)
        }
    }

    private fun sendVoicePart(task: ActiveVoiceSend, partIndex: Int) {
        if (activeVoiceSend !== task) return
        val session = crypto
        if (session == null || !session.hasKey || _ui.value.chat?.link != LinkState.CONNECTED) {
            failVoiceSend(task)
            return
        }
        if (partIndex !in task.audioParts.indices) {
            failVoiceSend(task)
            return
        }
        val messageId = allocateMessageId()
        val plain = VoiceCodec.encodePart(
            VoiceCodec.PartHeader(
                groupId = task.groupId,
                partIndex = partIndex,
                partCount = task.audioParts.size,
                totalBytes = task.totalBytes,
                durationMs = task.durationMs,
            ),
            task.audioParts[partIndex],
        )
        val frameBytes = try {
            val payload = session.encrypt(plain, FrameProtocol.aad(FrameProtocol.Type.VOICE, messageId))
            FrameProtocol.encode(FrameProtocol.Frame(FrameProtocol.Type.VOICE, messageId, payload))
        } catch (_: Exception) {
            failVoiceSend(task, "语音加密失败")
            return
        }
        pendingVoiceParts[messageId] = PendingVoicePart(task.localId, task.groupId, partIndex, frameBytes)
        enqueueFrame(frameBytes, bulk = true)
        scheduleVoicePartTimeout(messageId)
    }

    private fun scheduleVoicePartTimeout(messageId: Int) {
        val pending = pendingVoiceParts[messageId] ?: return
        pending.ackJob?.cancel()
        pending.ackJob = scope.launch {
            delay(BleConstants.VOICE_PART_TIMEOUT_MS)
            val current = pendingVoiceParts[messageId] ?: return@launch
            if (current.attempts < BleConstants.ACK_MAX_RETRIES) {
                current.attempts++
                enqueueFrame(current.frame, bulk = true)
                scheduleVoicePartTimeout(messageId)
            } else {
                val task = activeVoiceSend
                if (task != null && task.localId == current.localId) {
                    failVoiceSend(task)
                } else {
                    pendingVoiceParts.remove(messageId)
                    updateMessageStatus(current.localId, MessageStatus.FAILED)
                }
            }
        }
    }

    private fun failVoiceSend(task: ActiveVoiceSend, reason: String? = null) {
        val staleIds = pendingVoiceParts.filterValues { it.localId == task.localId }.keys.toList()
        for (id in staleIds) pendingVoiceParts.remove(id)?.ackJob?.cancel()
        if (activeVoiceSend === task) activeVoiceSend = null
        updateMessageStatus(task.localId, MessageStatus.FAILED)
        if (reason != null) _ui.update { it.copy(notice = reason) }
        pumpVoiceSendQueue()
    }

    private fun handleVoicePartAck(messageId: Int): Boolean {
        val pending = pendingVoiceParts.remove(messageId) ?: return false
        pending.ackJob?.cancel()
        val task = activeVoiceSend ?: return true
        if (task.localId != pending.localId || task.groupId != pending.groupId) return true
        task.inFlightCount = (task.inFlightCount - 1).coerceAtLeast(0)
        task.ackedCount++
        if (task.ackedCount >= task.audioParts.size) {
            activeVoiceSend = null
            updateMessageStatus(task.localId, MessageStatus.DELIVERED)
            pumpVoiceSendQueue()
        } else {
            val pct = (task.ackedCount * 100) / task.audioParts.size
            updateMessageStatus(task.localId, MessageStatus.SENDING, progress = pct)
            fillVoiceSendWindow(task)
        }
        return true
    }

    fun sendImage(uri: Uri) {
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED) return
        scope.launch(Dispatchers.IO) {
            val compressed = try {
                ImageTools.compressImage(context, uri)
            } catch (e: Exception) {
                Log.w(TAG, "image compress failed", e)
                null
            }
            withContext(Dispatchers.Main.immediate) {
                val current = _ui.value.chat
                if (compressed == null || current?.link != LinkState.CONNECTED) {
                    compressed?.file?.delete()
                    _ui.update { it.copy(notice = if (compressed == null) "图片处理失败或过大，请选择其他图片" else "连接已断开，图片未发送") }
                    return@withContext
                }
                val message = ChatMessage(
                    localId = UUID.randomUUID().toString(),
                    messageId = 0,
                    direction = MessageDirection.OUTGOING,
                    text = "",
                    timestamp = System.currentTimeMillis(),
                    status = MessageStatus.SENDING,
                    kind = MessageKind.IMAGE,
                    progress = 0,
                    imageFileName = compressed.file.name,
                    imageWidth = compressed.width,
                    imageHeight = compressed.height,
                )
                if (enqueueImageSend(message.localId, compressed.file, compressed.width, compressed.height)) {
                    appendMessage(message)
                    pumpImageSendQueue()
                }
            }
        }
    }

    fun resolveImageFile(fileName: String?): File? {
        if (fileName.isNullOrBlank() || fileName != File(fileName).name) return null
        return File(File(context.filesDir, ImageTools.IMAGE_DIR), fileName)
    }

    private fun enqueueImageSend(localId: String, file: File, width: Int, height: Int): Boolean {
        if (width !in 1..ImageCodec.MAX_DIMENSION || height !in 1..ImageCodec.MAX_DIMENSION) {
            _ui.update { it.copy(notice = "图片尺寸信息无效") }
            return false
        }
        val bytes = try {
            file.readBytes()
        } catch (_: Exception) {
            _ui.update { it.copy(notice = "读取图片文件失败") }
            return false
        }
        val parts = try {
            ImageCodec.splitImage(bytes)
        } catch (_: Exception) {
            _ui.update { it.copy(notice = "图片超出蓝牙发送大小限制") }
            return false
        }
        var groupId = Random.nextInt(1, Int.MAX_VALUE)
        while (incomingImageBuffers.containsKey(groupId) || incomingVoiceBuffers.containsKey(groupId)) {
            groupId = Random.nextInt(1, Int.MAX_VALUE)
        }
        imageSendQueue.addLast(
            ActiveImageSend(
                localId = localId,
                groupId = groupId,
                totalBytes = bytes.size,
                width = width,
                height = height,
                imageParts = parts,
            ),
        )
        return true
    }

    private fun pumpImageSendQueue() {
        if (activeImageSend != null) return
        if (_ui.value.chat?.link != LinkState.CONNECTED) {
            imageSendQueue.clear()
            return
        }
        val next = imageSendQueue.removeFirstOrNull() ?: return
        activeImageSend = next
        fillImageSendWindow(next)
    }

    private fun fillImageSendWindow(task: ActiveImageSend) {
        while (activeImageSend === task &&
            task.nextPartIndex < task.imageParts.size &&
            task.inFlightCount < BleConstants.PART_WINDOW
        ) {
            val index = task.nextPartIndex
            task.nextPartIndex++
            task.inFlightCount++
            sendImagePart(task, index)
        }
    }

    private fun sendImagePart(task: ActiveImageSend, partIndex: Int) {
        if (activeImageSend !== task) return
        val session = crypto
        if (session == null || !session.hasKey || _ui.value.chat?.link != LinkState.CONNECTED) {
            failImageSend(task)
            return
        }
        if (partIndex !in task.imageParts.indices) {
            failImageSend(task)
            return
        }
        val messageId = allocateMessageId()
        val plain = ImageCodec.encodePart(
            ImageCodec.PartHeader(
                groupId = task.groupId,
                partIndex = partIndex,
                partCount = task.imageParts.size,
                totalBytes = task.totalBytes,
                width = task.width,
                height = task.height,
            ),
            task.imageParts[partIndex],
        )
        val frameBytes = try {
            val payload = session.encrypt(plain, FrameProtocol.aad(FrameProtocol.Type.IMAGE, messageId))
            FrameProtocol.encode(FrameProtocol.Frame(FrameProtocol.Type.IMAGE, messageId, payload))
        } catch (_: Exception) {
            failImageSend(task, "图片加密失败")
            return
        }
        pendingImageParts[messageId] = PendingImagePart(task.localId, task.groupId, partIndex, frameBytes)
        enqueueFrame(frameBytes, bulk = true)
        scheduleImagePartTimeout(messageId)
    }

    private fun scheduleImagePartTimeout(messageId: Int) {
        val pending = pendingImageParts[messageId] ?: return
        pending.ackJob?.cancel()
        pending.ackJob = scope.launch {
            delay(BleConstants.IMAGE_PART_TIMEOUT_MS)
            val current = pendingImageParts[messageId] ?: return@launch
            if (current.attempts < BleConstants.ACK_MAX_RETRIES) {
                current.attempts++
                enqueueFrame(current.frame, bulk = true)
                scheduleImagePartTimeout(messageId)
            } else {
                val task = activeImageSend
                if (task != null && task.localId == current.localId) {
                    failImageSend(task)
                } else {
                    pendingImageParts.remove(messageId)
                    updateMessageStatus(current.localId, MessageStatus.FAILED)
                }
            }
        }
    }

    private fun failImageSend(task: ActiveImageSend, reason: String? = null) {
        val staleIds = pendingImageParts.filterValues { it.localId == task.localId }.keys.toList()
        for (id in staleIds) pendingImageParts.remove(id)?.ackJob?.cancel()
        if (activeImageSend === task) activeImageSend = null
        updateMessageStatus(task.localId, MessageStatus.FAILED)
        if (reason != null) _ui.update { it.copy(notice = reason) }
        pumpImageSendQueue()
    }

    private fun handleImagePartAck(messageId: Int) {
        val pending = pendingImageParts.remove(messageId) ?: return
        pending.ackJob?.cancel()
        val task = activeImageSend ?: return
        if (task.localId != pending.localId || task.groupId != pending.groupId) return
        task.inFlightCount = (task.inFlightCount - 1).coerceAtLeast(0)
        task.ackedCount++
        if (task.ackedCount >= task.imageParts.size) {
            activeImageSend = null
            updateMessageStatus(task.localId, MessageStatus.DELIVERED)
            pumpImageSendQueue()
        } else {
            val pct = (task.ackedCount * 100) / task.imageParts.size
            updateMessageStatus(task.localId, MessageStatus.SENDING, progress = pct)
            fillImageSendWindow(task)
        }
    }

    private fun handleIncomingImage(frame: FrameProtocol.Frame) {
        val session = crypto ?: return
        if (!session.hasKey) return
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED) return
        val plain = try {
            session.decrypt(frame.payload, FrameProtocol.aad(FrameProtocol.Type.IMAGE, frame.messageId))
        } catch (_: Exception) {
            return
        }
        val decoded = ImageCodec.decodePart(plain) ?: return
        if (frame.messageId in recentIncomingIds) {
            sendAck(frame.messageId)
            return
        }
        val (header, slice) = decoded
        val now = System.currentTimeMillis()
        incomingImageBuffers.entries.removeAll { now - it.value.createdAt > 180_000L }
        val existing = incomingImageBuffers[header.groupId]
        val buffer = when {
            existing == null -> {
                while (incomingImageBuffers.size >= 8) {
                    val oldest = incomingImageBuffers.entries.minByOrNull { it.value.createdAt }?.key ?: break
                    incomingImageBuffers.remove(oldest)
                }
                IncomingImageBuffer(header.partCount, header.totalBytes, header.width, header.height, now).also {
                    incomingImageBuffers[header.groupId] = it
                }
            }
            existing.partCount == header.partCount &&
                existing.totalBytes == header.totalBytes &&
                existing.width == header.width &&
                existing.height == header.height -> existing
            else -> return
        }
        if (!buffer.parts.containsKey(header.partIndex)) {
            val currentSum = buffer.parts.values.sumOf { it.size }
            if (currentSum + slice.size > buffer.totalBytes) {
                sendAck(frame.messageId)
                return
            }
            buffer.parts[header.partIndex] = slice
        }
        if (buffer.parts.size < buffer.partCount) {
            recentIncomingIds.addBounded(frame.messageId)
            sendAck(frame.messageId)
            return
        }
        val full = ByteArray(buffer.totalBytes)
        var offset = 0
        for (index in 0 until buffer.partCount) {
            val part = buffer.parts[index] ?: return
            part.copyInto(full, offset)
            offset += part.size
        }
        if (offset != buffer.totalBytes) return
        val fileName = "in_${header.groupId}_${now}.jpg"
        val file = File(File(context.filesDir, ImageTools.IMAGE_DIR), fileName)
        try {
            file.parentFile?.mkdirs()
            file.writeBytes(full)
        } catch (error: Exception) {
            Log.w(TAG, "write incoming image failed", error)
            return
        }
        incomingImageBuffers.remove(header.groupId)
        recentIncomingIds.addBounded(frame.messageId)
        appendMessage(
            ChatMessage(
                localId = UUID.randomUUID().toString(),
                messageId = frame.messageId,
                direction = MessageDirection.INCOMING,
                text = "",
                timestamp = System.currentTimeMillis(),
                status = MessageStatus.DELIVERED,
                kind = MessageKind.IMAGE,
                imageFileName = file.name,
                imageWidth = buffer.width,
                imageHeight = buffer.height,
            ),
        )
        sendAck(frame.messageId)
    }

    private fun handleIncomingVoice(frame: FrameProtocol.Frame) {
        val session = crypto ?: return
        if (!session.hasKey) return
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED) return
        val plain = try {
            session.decrypt(frame.payload, FrameProtocol.aad(FrameProtocol.Type.VOICE, frame.messageId))
        } catch (_: Exception) {
            return
        }
        val decoded = VoiceCodec.decodePart(plain) ?: return
        if (frame.messageId in recentIncomingIds) {
            sendAck(frame.messageId)
            return
        }
        val (header, slice) = decoded
        val now = System.currentTimeMillis()
        incomingVoiceBuffers.entries.removeAll { now - it.value.createdAt > 120_000L }
        val existing = incomingVoiceBuffers[header.groupId]
        val buffer = when {
            existing == null -> {
                while (incomingVoiceBuffers.size >= 8) {
                    val oldest = incomingVoiceBuffers.entries.minByOrNull { it.value.createdAt }?.key ?: break
                    incomingVoiceBuffers.remove(oldest)
                }
                IncomingVoiceBuffer(header.partCount, header.totalBytes, header.durationMs, now).also {
                    incomingVoiceBuffers[header.groupId] = it
                }
            }
            existing.partCount == header.partCount &&
                existing.totalBytes == header.totalBytes &&
                existing.durationMs == header.durationMs -> existing
            else -> return
        }
        if (!buffer.parts.containsKey(header.partIndex)) {
            val currentSum = buffer.parts.values.sumOf { it.size }
            if (currentSum + slice.size > buffer.totalBytes) {
                sendAck(frame.messageId)
                return
            }
            buffer.parts[header.partIndex] = slice
        }
        if (buffer.parts.size < buffer.partCount) {
            recentIncomingIds.addBounded(frame.messageId)
            sendAck(frame.messageId)
            return
        }
        val full = ByteArray(buffer.totalBytes)
        var offset = 0
        for (index in 0 until buffer.partCount) {
            val part = buffer.parts[index] ?: return
            part.copyInto(full, offset)
            offset += part.size
        }
        if (offset != buffer.totalBytes) return
        val fileName = "in_${header.groupId}_${now}.m4a"
        val file = File(File(context.filesDir, VoiceRecorder.VOICE_DIR), fileName)
        try {
            file.parentFile?.mkdirs()
            file.writeBytes(full)
        } catch (error: Exception) {
            Log.w(TAG, "write incoming voice failed", error)
            return
        }
        incomingVoiceBuffers.remove(header.groupId)
        recentIncomingIds.addBounded(frame.messageId)
        appendMessage(
            ChatMessage(
                localId = UUID.randomUUID().toString(),
                messageId = frame.messageId,
                direction = MessageDirection.INCOMING,
                text = "",
                timestamp = System.currentTimeMillis(),
                status = MessageStatus.DELIVERED,
                kind = MessageKind.VOICE,
                voiceDurationMs = buffer.durationMs,
                voiceFileName = file.name,
            ),
        )
        sendAck(frame.messageId)
    }

    private fun LinkedHashSet<Int>.addBounded(id: Int) {
        add(id)
        while (size > BleConstants.MAX_RECENT_IDS) remove(first())
    }

    private fun buildTextFrame(text: String, messageId: Int): ByteArray? {
        val session = crypto ?: return null
        if (!session.hasKey) return null
        val plaintext = text.toByteArray(Charsets.UTF_8)
        return try {
            val payload = session.encrypt(plaintext, FrameProtocol.aad(FrameProtocol.Type.TEXT, messageId))
            FrameProtocol.encode(FrameProtocol.Frame(FrameProtocol.Type.TEXT, messageId, payload))
        } catch (_: Exception) {
            _ui.update { it.copy(notice = "消息加密失败") }
            null
        }
    }

    private fun dispatchText(messageId: Int, localId: String, frameBytes: ByteArray) {
        pendingMessages[messageId] = PendingOutgoing(localId = localId, frame = frameBytes)
        enqueueFrame(frameBytes)
        scheduleAckTimeout(messageId)
    }

    fun leaveChat() {
        val chat = _ui.value.chat
        val currentRole = role
        if (chat == null) {
            if (currentRole != Role.None) endLocalSession(cancelServerConnection = currentRole is Role.Peripheral)
            finishLeaving()
            return
        }
        chat.call?.let { activeCall ->
            sendCallSignal(FrameProtocol.Type.CALL_END)
            clearCallLocally(outcome = localEndOutcome(activeCall))
        }
        if (currentRole is Role.Peripheral && chat.link != LinkState.DISCONNECTED) {
            val device = currentRole.device
            sendByeFrame()
            scope.launch {
                delay(BleConstants.BYE_FLUSH_MS)
                val stillPeripheral = role as? Role.Peripheral
                if (stillPeripheral != null && stillPeripheral.device.address == device.address) {
                    endLocalSession(cancelServerConnection = true)
                }
                finishLeaving()
            }
            return
        }
        endLocalSession(cancelServerConnection = currentRole is Role.Peripheral)
        finishLeaving()
    }

    fun shutdown() {
        stopScanInternal()
        stopAdvertisingInternal()
        if (role != Role.None) endLocalSession(cancelServerConnection = role is Role.Peripheral)
        closeGattServer()
        try {
            context.unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
            // Already unregistered.
        }
        scope.cancel()
    }

    private fun finishLeaving() {
        nextAutoReconnectAt = 0L
        cancelAutoReconnect()
        _ui.update { it.copy(screen = AppScreen.DISCOVERY, chat = null, connectingPeerId = null) }
        syncDiscovery()
    }

    fun startCall() {
        val state = _ui.value
        val chat = state.chat ?: return
        if (chat.link != LinkState.CONNECTED || chat.call != null) return
        if (currentChunkSize() < 200) {
            _ui.update { it.copy(notice = "当前蓝牙链路 MTU 过低，暂不支持语音通话") }
            return
        }
        val call = CallState(phase = CallPhase.OUTGOING, incoming = false, speakerOn = true)
        _ui.update { s -> s.chat?.let { s.copy(chat = it.copy(call = call), notice = null) } ?: s }
        sendCallSignal(FrameProtocol.Type.CALL_INVITE, byteArrayOf(0))
        startCallTimeout(CallPhase.OUTGOING)
    }

    fun acceptCall() {
        val chat = _ui.value.chat ?: return
        val call = chat.call ?: return
        if (call.phase != CallPhase.INCOMING || chat.link != LinkState.CONNECTED) return
        if (currentChunkSize() < 200) {
            rejectCall()
            _ui.update { it.copy(notice = "当前蓝牙链路 MTU 过低，无法接听语音通话") }
            return
        }
        sendCallSignal(FrameProtocol.Type.CALL_ACCEPT)
        enterActiveCall()
    }

    fun rejectCall() {
        val call = _ui.value.chat?.call ?: return
        if (call.phase == CallPhase.INCOMING) {
            sendCallSignal(FrameProtocol.Type.CALL_REJECT, byteArrayOf(0))
        }
        clearCallLocally(outcome = CallOutcome.REJECTED)
    }

    fun endCall() {
        val call = _ui.value.chat?.call ?: return
        sendCallSignal(FrameProtocol.Type.CALL_END)
        clearCallLocally(outcome = localEndOutcome(call))
    }

    fun setCallMuted(muted: Boolean) {
        val chat = _ui.value.chat ?: return
        val call = chat.call ?: return
        callAudioEngine?.muted = muted
        _ui.update { s -> s.chat?.let { s.copy(chat = it.copy(call = call.copy(muted = muted))) } ?: s }
    }

    fun setCallSpeaker(on: Boolean) {
        val chat = _ui.value.chat ?: return
        val call = chat.call ?: return
        callAudioEngine?.setSpeaker(on)
        val btOn = callAudioEngine?.bluetoothHeadsetOn ?: false
        _ui.update { s -> s.chat?.let { s.copy(chat = it.copy(call = call.copy(speakerOn = on, bluetoothHeadsetOn = btOn))) } ?: s }
    }

    private fun enterActiveCall() {
        val chat = _ui.value.chat ?: return
        val call = chat.call ?: return
        stopRinging()
        callTimeoutJob?.cancel()
        callTimeoutJob = null
        val updated = call.copy(phase = CallPhase.ACTIVE, connectedAt = System.currentTimeMillis())
        _ui.update { s -> s.chat?.let { s.copy(chat = it.copy(call = updated)) } ?: s }
        if (!startCallAudio()) {
            sendCallSignal(FrameProtocol.Type.CALL_END)
            clearCallLocally(notice = "无法启动麦克风或扬声器，通话已结束", outcome = CallOutcome.INTERRUPTED)
        }
    }

    private fun handleCallInvite(payload: ByteArray) {
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED) return
        if (payload.isNotEmpty() && payload[0].toInt() != 0) return
        if (chat.call != null) {
            sendCallSignal(FrameProtocol.Type.CALL_REJECT, byteArrayOf(1))
            return
        }
        val call = CallState(phase = CallPhase.INCOMING, incoming = true, speakerOn = true)
        _ui.update { s -> s.chat?.let { s.copy(chat = it.copy(call = call), notice = null) } ?: s }
        startRingingAndVibrate()
        startCallTimeout(CallPhase.INCOMING)
    }

    private fun handleCallAccept() {
        val call = _ui.value.chat?.call ?: return
        if (call.phase != CallPhase.OUTGOING) return
        enterActiveCall()
    }

    private fun handleCallReject(payload: ByteArray) {
        if (_ui.value.chat?.call == null) return
        val reason = payload.firstOrNull()?.toInt() ?: 0
        val text = when (reason) {
            1 -> "对方正在通话中"
            2 -> "对方未接听"
            else -> "对方已拒绝接听"
        }
        val outcome = when (reason) {
            1 -> CallOutcome.BUSY
            2 -> CallOutcome.NO_ANSWER
            else -> CallOutcome.DECLINED
        }
        clearCallLocally(notice = text, outcome = outcome)
    }

    private fun handleCallEnd() {
        val call = _ui.value.chat?.call ?: return
        when (call.phase) {
            CallPhase.ACTIVE -> clearCallLocally(notice = "通话已结束", outcome = CallOutcome.COMPLETED)
            CallPhase.INCOMING -> clearCallLocally(
                notice = "对方已取消来电",
                outcome = CallOutcome.MISSED,
                detail = "对方已取消",
            )
            CallPhase.OUTGOING -> clearCallLocally(notice = "对方未接听", outcome = CallOutcome.NO_ANSWER)
        }
    }

    private fun startCallTimeout(phase: CallPhase) {
        callTimeoutJob?.cancel()
        callTimeoutJob = scope.launch {
            delay(BleConstants.CALL_RING_TIMEOUT_MS)
            val current = _ui.value.chat?.call ?: return@launch
            if (current.phase != phase || phase == CallPhase.ACTIVE) return@launch
            if (phase == CallPhase.OUTGOING) {
                sendCallSignal(FrameProtocol.Type.CALL_END)
                clearCallLocally(notice = "对方未接听", outcome = CallOutcome.NO_ANSWER)
            } else {
                sendCallSignal(FrameProtocol.Type.CALL_REJECT, byteArrayOf(2))
                clearCallLocally(notice = "未接来电", outcome = CallOutcome.MISSED, detail = "振铃超时")
            }
        }
    }

    private fun localEndOutcome(call: CallState): CallOutcome = when (call.phase) {
        CallPhase.OUTGOING -> CallOutcome.CANCELED
        CallPhase.INCOMING -> CallOutcome.MISSED
        CallPhase.ACTIVE -> CallOutcome.COMPLETED
    }

    private fun recordCallEnded(call: CallState, outcome: CallOutcome, detail: String = "") {
        val record = CallRecords.buildMessage(
            callId = call.id,
            incoming = call.incoming,
            outcome = outcome,
            endedAt = System.currentTimeMillis(),
            connectedAt = call.connectedAt,
            detail = detail,
        )
        _ui.update { s ->
            val chat = s.chat ?: return@update s
            s.copy(chat = chat.copy(messages = CallRecords.appendIfAbsent(chat.messages, record, BleConstants.MAX_HISTORY)))
        }
        persistCurrentChatMessages()
    }

    private fun clearCallLocally(
        notice: String? = null,
        outcome: CallOutcome? = null,
        detail: String = "",
    ) {
        val endedCall = _ui.value.chat?.call
        callTimeoutJob?.cancel()
        callTimeoutJob = null
        burstJob?.cancel()
        burstJob = null
        burstReportTimeoutJob?.cancel()
        burstReportTimeoutJob = null
        burstRxWatchJob?.cancel()
        burstRxWatchJob = null
        pingJob?.cancel()
        pingJob = null
        rateMeterJob?.cancel()
        rateMeterJob = null
        rateMeter.reset()
        speedTestSuppressLogs = false
        burstRxBuffers.clear()
        speedTwoWayInitiator = false
        leg1SessionId = 0
        leg2SessionId = 0
        leg1Result = null
        mySendingSessionId = null
        pingTokens.clear()
        pingRtts.clear()
        stopRinging()
        stopCallAudio()
        _ui.update { s ->
            val chat = s.chat ?: return@update s
            s.copy(chat = chat.copy(call = null), notice = notice)
        }
        if (outcome != null && endedCall != null) {
            recordCallEnded(endedCall, outcome, detail)
        }
    }

    private fun startCallAudio(): Boolean {
        stopCallAudio()
        val engine = CallAudioEngine(context) { packet ->
            scope.launch {
                if (_ui.value.chat?.call?.phase != CallPhase.ACTIVE) return@launch
                val session = crypto ?: return@launch
                if (!session.hasKey) return@launch
                val msgId = allocateMessageId()
                val encrypted = runCatching {
                    session.encrypt(packet, FrameProtocol.aad(FrameProtocol.Type.CALL_AUDIO, msgId))
                }.getOrNull() ?: return@launch
                enqueueCallAudio(
                    FrameProtocol.encode(
                        FrameProtocol.Frame(FrameProtocol.Type.CALL_AUDIO, msgId, encrypted),
                    ),
                )
            }
        }
        engine.muted = _ui.value.chat?.call?.muted ?: false
        return if (engine.start()) {
            callAudioEngine = engine
            _ui.update { s ->
                val c = s.chat?.call
                if (s.chat != null && c != null) {
                    s.copy(chat = s.chat.copy(call = c.copy(speakerOn = engine.speakerOn, bluetoothHeadsetOn = engine.bluetoothHeadsetOn)))
                } else s
            }
            true
        } else {
            engine.stop()
            false
        }
    }

    private fun stopCallAudio() {
        callAudioEngine?.stop()
        callAudioEngine = null
    }

    private fun handleCallAudio(frame: FrameProtocol.Frame) {
        val call = _ui.value.chat?.call ?: return
        if (call.phase != CallPhase.ACTIVE) return
        val session = crypto ?: return
        if (!session.hasKey) return
        val plain = runCatching {
            session.decrypt(frame.payload, FrameProtocol.aad(FrameProtocol.Type.CALL_AUDIO, frame.messageId))
        }.getOrNull() ?: return
        callAudioEngine?.feedOpus(plain)
    }

    private fun sendCallSignal(type: Int, payload: ByteArray = ByteArray(0)) {
        if (role == Role.None || crypto?.hasKey != true) return
        val frame = FrameProtocol.Frame(type, allocateMessageId(), payload)
        enqueueFrame(FrameProtocol.encode(frame))
    }

    private fun enqueueCallAudio(frameBytes: ByteArray) {
        val chunks = FrameProtocol.chunks(frameBytes, currentChunkSize())
        when (role) {
            is Role.Central -> {
                while (clientAudioQueue.size + chunks.size > BleConstants.CALL_AUDIO_QUEUE_MAX && clientAudioQueue.isNotEmpty()) {
                    clientAudioQueue.removeFirst()
                }
                if (clientAudioQueue.size + chunks.size <= BleConstants.CALL_AUDIO_QUEUE_MAX) {
                    clientAudioQueue.addAll(chunks)
                    pumpClientWrites()
                }
            }
            is Role.Peripheral -> {
                while (serverAudioQueue.size + chunks.size > BleConstants.CALL_AUDIO_QUEUE_MAX && serverAudioQueue.isNotEmpty()) {
                    serverAudioQueue.removeFirst()
                }
                if (serverAudioQueue.size + chunks.size <= BleConstants.CALL_AUDIO_QUEUE_MAX) {
                    serverAudioQueue.addAll(chunks)
                    pumpServerNotifications()
                }
            }
            Role.None -> Unit
        }
    }

    private fun startRingingAndVibrate() {
        runCatching {
            val ring = RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) ring?.isLooping = true
            ring?.play()
            ringtone = ring
        }
        runCatching {
            val vibrator = context.getSystemService(Vibrator::class.java)
            vibrator?.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun stopRinging() {
        runCatching { ringtone?.stop() }
        ringtone = null
    }

    private fun cancelAutoReconnect() {
        autoReconnectJob?.cancel()
        autoReconnectJob = null
        autoReconnectTarget = null
        autoReconnectSeenAt = 0L
    }

    private fun syncDiscovery() {
        val state = _ui.value
        val waitingInChat = state.screen == AppScreen.CHAT && state.chat?.link == LinkState.WAITING
        val active = (state.screen == AppScreen.DISCOVERY || waitingInChat) &&
            appInForeground &&
            state.availability == BleAvailability.READY &&
            role == Role.None
        if (active) {
            startScanInternal()
            if (state.profileVisible) startAdvertisingInternal() else stopAdvertisingInternal()
        } else {
            stopScanInternal()
            stopAdvertisingInternal()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Scanning / advertising
    // ---------------------------------------------------------------------------------------------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            scope.launch { handleScanResult(result) }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.w(TAG, "scan failed code=$errorCode")
            scope.launch {
                scanning = false
                pruneJob?.cancel()
                pruneJob = null
                _ui.update { it.copy(scanning = false, notice = "蓝牙扫描启动失败（$errorCode）") }
            }
        }
    }

    private fun sameAdvertisedIdentity(a: AdvertisedProfile, b: AdvertisedProfile): Boolean =
        a.gender == b.gender &&
            a.age == b.age &&
            a.ageVisible == b.ageVisible &&
            a.avatarId == b.avatarId &&
            a.intentMask == b.intentMask &&
            a.interestsMask == b.interestsMask &&
            a.shortCode == b.shortCode

    private fun handleScanResult(result: ScanResult) {
        if (!scanning || role != Role.None) return
        val serviceUuids = result.scanRecord?.serviceUuids ?: return
        val baseAdvertised = serviceUuids.firstNotNullOfOrNull { AdvertiseCodec.decodeUuid(it.uuid) } ?: return
        val nickname = result.scanRecord?.manufacturerSpecificData?.get(BleConstants.NICKNAME_MANUFACTURER_ID)
            ?.toString(Charsets.UTF_8)
            ?.trim()
            .orEmpty()
        val advertised = baseAdvertised.copy(nickname = nickname)
        val device = result.device
        val id = device.address
        val now = System.currentTimeMillis()
        // Re-advertising after a session can rotate the peer's BLE address; replace the
        // pre-session entry once the same person is seen again with the new address.
        val superseded = _ui.value.nearby.filter { existing ->
            existing.id != id &&
                existing.lastSeen < scanStartedAt &&
                sameAdvertisedIdentity(existing.advertised, advertised)
        }
        superseded.forEach { devices.remove(it.id) }
        devices[id] = device
        val peer = NearbyPeer(id = id, advertised = advertised, rssi = result.rssi, lastSeen = now)
        _ui.update { state ->
            val others = state.nearby.filterNot { existing ->
                existing.id == id || superseded.any { it.id == existing.id }
            }
            state.copy(
                nearby = (others + peer).sortedWith(
                    compareByDescending<NearbyPeer> { it.rssi }.thenBy { it.advertised.shortCode },
                ),
            )
        }
        maybeScheduleAutoReconnect(advertised, device)
    }

    private fun maybeScheduleAutoReconnect(advertised: AdvertisedProfile, device: BluetoothDevice) {
        val state = _ui.value
        val chat = state.chat ?: return
        if (state.screen != AppScreen.CHAT || chat.link != LinkState.WAITING || role != Role.None) return
        if (!sameAdvertisedIdentity(chat.peer.advertised(0), advertised)) return
        if (state.profile.deviceId > chat.peer.deviceId) return
        autoReconnectTarget = device
        autoReconnectSeenAt = System.currentTimeMillis()
        if (autoReconnectJob?.isActive == true) return
        val baseDelay = if (state.profile.deviceId <= chat.peer.deviceId) {
            BleConstants.AUTO_RECONNECT_FAST_DELAY_MS
        } else {
            BleConstants.AUTO_RECONNECT_SLOW_DELAY_MS
        }
        val backoff = (nextAutoReconnectAt - System.currentTimeMillis()).coerceAtLeast(0L)
        val delayMs = maxOf(baseDelay, backoff)
        Log.d(TAG, "auto reconnect scheduled addr=${device.address} delay=${delayMs}ms")
        autoReconnectJob = scope.launch {
            delay(delayMs)
            autoReconnectJob = null
            attemptAutoReconnect()
        }
    }

    private fun attemptAutoReconnect() {
        if (!appInForeground) return
        val state = _ui.value
        val chat = state.chat ?: return
        if (state.screen != AppScreen.CHAT || chat.link != LinkState.WAITING || role != Role.None) return
        if (state.availability != BleAvailability.READY) return
        val device = autoReconnectTarget ?: return
        if (System.currentTimeMillis() - autoReconnectSeenAt > BleConstants.AUTO_RECONNECT_FRESH_MS) return
        Log.d(TAG, "auto reconnect start addr=${device.address}")
        startCentralConnection(device, connectingPeerId = null)
    }

    @SuppressLint("MissingPermission")
    private fun startScanInternal() {
        if (scanning || role != Role.None) return
        if (_ui.value.availability != BleAvailability.READY) return
        val bluetoothAdapter = adapter ?: return
        if (!bluetoothAdapter.isEnabled) return
        val scanner = bluetoothAdapter.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setReportDelay(0L)
            .setLegacy(!bluetoothAdapter.isLeExtendedAdvertisingSupported)
            .build()
        scanStartedAt = System.currentTimeMillis()
        try {
            scanner.startScan(null, settings, scanCallback)
        } catch (_: Exception) {
            scanStartedAt = 0L
            return
        }
        scanning = true
        _ui.update { it.copy(scanning = true) }
        pruneJob?.cancel()
        pruneJob = scope.launch {
            while (isActive) {
                delay(BleConstants.SCAN_PRUNE_MS)
                val cutoff = System.currentTimeMillis() - BleConstants.PEER_STALE_MS
                _ui.update { state ->
                    val fresh = state.nearby.filter { it.lastSeen >= cutoff }
                    if (fresh.size == state.nearby.size) state else state.copy(nearby = fresh)
                }
            }
        }
    }

    private fun stopScanInternal() {
        pruneJob?.cancel()
        pruneJob = null
        if (!scanning) return
        scanning = false
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
            // Adapter may already be off.
        }
        _ui.update { it.copy(scanning = false) }
    }

    @SuppressLint("MissingPermission")
    private fun startAdvertisingInternal() {
        if (advertising || role != Role.None) return
        val state = _ui.value
        if (state.availability != BleAvailability.READY || !state.profileVisible) return
        val bluetoothAdapter = adapter ?: return
        if (!bluetoothAdapter.isEnabled) return
        val advertiser = bluetoothAdapter.bluetoothLeAdvertiser ?: run {
            _ui.update { it.copy(notice = "此设备不支持 BLE 外设广播") }
            return
        }
        val advertised = state.profile.advertised(Crypto.randomNonce16())
        val extended = bluetoothAdapter.isLeExtendedAdvertisingSupported
        val dataBuilder = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(AdvertiseCodec.encodeUuid(advertised)))
        if (extended && advertised.nickname.isNotBlank()) {
            dataBuilder.addManufacturerData(
                BleConstants.NICKNAME_MANUFACTURER_ID,
                advertised.nickname.toByteArray(Charsets.UTF_8),
            )
        }
        val data = dataBuilder.build()
        if (extended) {
            val parameters = AdvertisingSetParameters.Builder()
                .setLegacyMode(false)
                .setConnectable(true)
                .setScannable(false)
                .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                .build()
            val setCallback = object : AdvertisingSetCallback() {
                override fun onAdvertisingSetStarted(advertisingSet: AdvertisingSet?, txPower: Int, status: Int) {
                    if (status != AdvertisingSetCallback.ADVERTISE_SUCCESS) {
                        Log.w(TAG, "advertiseSet failed code=$status")
                        scope.launch {
                            advertisingSetCallback = null
                            advertising = false
                            _ui.update { it.copy(advertising = false, notice = "蓝牙广播启动失败（$status）") }
                        }
                    } else {
                        Log.i(TAG, "extended advertising started, txPower=$txPower")
                    }
                }
            }
            advertisingSetCallback = setCallback
            try {
                advertiser.startAdvertisingSet(parameters, data, null, null, null, setCallback)
            } catch (error: Exception) {
                Log.w(TAG, "startAdvertisingSet threw", error)
                advertisingSetCallback = null
                advertising = false
                return
            }
            advertising = true
            _ui.update { it.copy(advertising = true) }
            return
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val callback = object : AdvertiseCallback() {
            override fun onStartFailure(errorCode: Int) {
                Log.w(TAG, "advertise failed code=$errorCode")
                scope.launch {
                    advertiseCallback = null
                    advertising = false
                    _ui.update { it.copy(advertising = false, notice = "蓝牙广播启动失败（$errorCode）") }
                }
            }
        }
        advertiseCallback = callback
        try {
            advertiser.startAdvertising(settings, data, callback)
        } catch (error: Exception) {
            Log.w(TAG, "startAdvertising threw", error)
            advertiseCallback = null
            advertising = false
            return
        }
        advertising = true
        _ui.update { it.copy(advertising = true) }
    }

    private fun stopAdvertisingInternal() {
        val callback = advertiseCallback
        val setCallback = advertisingSetCallback
        advertiseCallback = null
        advertisingSetCallback = null
        if (!advertising && callback == null && setCallback == null) return
        advertising = false
        try {
            if (setCallback != null) {
                adapter?.bluetoothLeAdvertiser?.stopAdvertisingSet(setCallback)
            }
            if (callback != null) {
                adapter?.bluetoothLeAdvertiser?.stopAdvertising(callback)
            }
        } catch (_: Exception) {
            // Adapter may already be off.
        }
        _ui.update { it.copy(advertising = false) }
    }

    // ---------------------------------------------------------------------------------------------
    // GATT server (peripheral role)
    // ---------------------------------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun ensureGattServer() {
        if (gattServer != null || !hasPermissions()) return
        val manager = bluetoothManager ?: return
        val server = try {
            manager.openGattServer(context, gattServerCallback)
        } catch (error: Exception) {
            Log.w(TAG, "openGattServer failed", error)
            null
        } ?: return
        val service = BluetoothGattService(BleConstants.SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val rx = BluetoothGattCharacteristic(
            BleConstants.RX_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE,
        )
        val tx = BluetoothGattCharacteristic(
            BleConstants.TX_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        val cccd = BluetoothGattDescriptor(
            BleConstants.CCCD_UUID,
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
        )
        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        tx.addDescriptor(cccd)
        service.addCharacteristic(rx)
        service.addCharacteristic(tx)
        try {
            server.addService(service)
        } catch (error: Exception) {
            Log.w(TAG, "addService failed", error)
            try {
                server.close()
            } catch (_: Exception) {
                // Ignore.
            }
            return
        }
        gattServer = server
        serverRx = rx
        serverTx = tx
        serverReady = false
    }

    private fun closeGattServer() {
        val server = gattServer
        gattServer = null
        serverReady = false
        serverRx = null
        serverTx = null
        if (server != null) {
            try {
                server.close()
            } catch (_: Exception) {
                // Ignore.
            }
        }
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            Log.d(TAG, "server connection addr=${device.address} status=$status newState=$newState")
            scope.launch { handleServerConnectionChange(device, status, newState) }
        }

        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            Log.d(TAG, "serviceAdded status=$status uuid=${service.uuid}")
            scope.launch {
                if (status == BluetoothGatt.GATT_SUCCESS) serverReady = true
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            scope.launch {
                val current = role as? Role.Peripheral ?: return@launch
                if (!current.device.address.equals(device.address, ignoreCase = true)) return@launch
                if (mtu in BleConstants.DEFAULT_ATT_MTU..517) negotiatedMtu = mtu
                Log.d(TAG, "server mtu=$mtu negotiatedMtu=$negotiatedMtu")
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val data = value?.copyOf() ?: ByteArray(0)
            if (responseNeeded) {
                val sent = try {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null) ?: false
                } catch (_: Exception) {
                    false
                }
                if (!speedTestSuppressLogs) {
                    Log.d(TAG, "server charWrite uuid=${characteristic.uuid} len=${data.size} responseNeeded=true sent=$sent")
                }
            } else if (!speedTestSuppressLogs) {
                Log.d(TAG, "server charWrite uuid=${characteristic.uuid} len=${data.size} responseNeeded=false")
            }
            if (!preparedWrite && characteristic.uuid == BleConstants.RX_UUID) {
                scope.launch { handleServerChunk(device, data) }
            }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val sent = if (responseNeeded) {
                try {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null) ?: false
                } catch (_: Exception) {
                    false
                }
            } else {
                false
            }
            Log.d(
                TAG,
                "server descriptorWrite uuid=${descriptor.uuid} responseNeeded=$responseNeeded sent=$sent value=${value?.joinToString(",") { "%02X".format(it) }}",
            )
        }

        override fun onDescriptorReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor,
        ) {
            val value = descriptor.value ?: BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            val sent = try {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value) ?: false
            } catch (_: Exception) {
                false
            }
            Log.d(TAG, "server descriptorRead uuid=${descriptor.uuid} sent=$sent")
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            val current = role as? Role.Peripheral ?: return
            if (!current.device.address.equals(device.address, ignoreCase = true)) return
            if (!serverNotifyCallbackSeen) {
                serverNotifyCallbackSeen = true
                Log.d(TAG, "server onNotificationSent callback active status=$status")
            }
            scope.launch {
                if (role !is Role.Peripheral) return@launch
                val elapsed = SystemClock.elapsedRealtime() - lastServerNotifyAtMs
                val waitMs = BleConstants.NOTIFY_CALLBACK_MIN_GAP_MS - elapsed
                serverNotifyJob?.cancel()
                if (waitMs <= 0) {
                    serverNotifyJob = null
                    pumpServerNotifications()
                } else {
                    serverNotifyJob = scope.launch {
                        delay(waitMs)
                        serverNotifyJob = null
                        pumpServerNotifications()
                    }
                }
            }
        }
    }

    private fun handleServerConnectionChange(device: BluetoothDevice, status: Int, newState: Int) {
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                cancelGattServerConnection(device)
                return
            }
            when (val current = role) {
                Role.None -> beginPeripheralSession(device)
                is Role.Peripheral -> if (!current.device.address.equals(device.address, ignoreCase = true)) {
                    cancelGattServerConnection(device)
                }
                is Role.Central -> cancelGattServerConnection(device)
            }
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            val current = role
            if (current is Role.Peripheral && current.device.address.equals(device.address, ignoreCase = true)) {
                val wasConfirming = pendingIncomingPeer != null
                failActiveSession(
                    if (wasConfirming) "对方已取消连接请求"
                    else if (status == BluetoothGatt.GATT_SUCCESS) "对方已断开连接"
                    else "连接中断（$status）",
                    allowAutoReconnect = !wasConfirming,
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun cancelGattServerConnection(device: BluetoothDevice) {
        try {
            gattServer?.cancelConnection(device)
        } catch (_: Exception) {
            // Ignore.
        }
    }

    private fun beginPeripheralSession(device: BluetoothDevice) {
        if (role is Role.Central) {
            cancelGattServerConnection(device)
            return
        }
        resetTransportState()
        role = Role.Peripheral(device)
        serverDevice = device
        crypto = Crypto.Session()
        Log.d(TAG, "beginPeripheralSession addr=${device.address}")
        startSessionTimeout(BleConstants.CONNECT_TIMEOUT_MS)
        _ui.update { state ->
            val chat = state.chat
            if (state.screen == AppScreen.CHAT && chat != null && chat.link != LinkState.CONNECTED) {
                state.copy(
                    connectingPeerId = null,
                    notice = null,
                    chat = chat.copy(link = LinkState.HANDSHAKING, disconnectReason = null),
                )
            } else {
                state.copy(connectingPeerId = null, notice = null)
            }
        }
        syncDiscovery()
    }

    private fun handleServerChunk(device: BluetoothDevice, data: ByteArray) {
        val current = role as? Role.Peripheral ?: return
        if (!current.device.address.equals(device.address, ignoreCase = true)) return
        rateMeter.onRx(data.size)
        for (frame in assembler.feed(data)) {
            if (role == Role.None) break
            handleFrame(frame)
        }
    }

    @SuppressLint("MissingPermission")
    private fun pumpServerNotifications() {
        if (serverNotifyJob?.isActive == true) return
        val server = gattServer ?: return
        val device = serverDevice ?: return
        val tx = serverTx ?: return
        val fromAudio = serverAudioQueue.isNotEmpty()
        val fromNormal = !fromAudio && serverNotifyQueue.isNotEmpty()
        val fromBulk = !fromAudio && !fromNormal && serverBulkQueue.isNotEmpty()
        val fromSpeed = !fromAudio && !fromNormal && !fromBulk && serverSpeedQueue.isNotEmpty()
        val queue = when {
            fromAudio -> serverAudioQueue
            fromNormal -> serverNotifyQueue
            fromBulk -> serverBulkQueue
            fromSpeed -> serverSpeedQueue
            else -> return
        }
        val chunk = queue.firstOrNull() ?: return
        lastServerNotifyAtMs = SystemClock.elapsedRealtime()
        val queued = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                server.notifyCharacteristicChanged(device, tx, false, chunk) == BluetoothStatusCodes.SUCCESS
            } else {
                tx.value = chunk
                server.notifyCharacteristicChanged(device, tx, false)
            }
        } catch (_: Exception) {
            false
        }
        if (queued) {
            if (queue.isNotEmpty()) queue.removeFirst()
            rateMeter.onTx(chunk.size)
        } else if (fromAudio) {
            if (queue.isNotEmpty()) queue.removeFirst()
        }
        val paceMs = when {
            queued && fromSpeed -> BleConstants.SPEED_TEST_NOTIFY_INTERVAL_MS
            queued -> BleConstants.NOTIFY_PACE_MS
            else -> 10L
        }
        serverNotifyJob = scope.launch {
            delay(paceMs)
            serverNotifyJob = null
            pumpServerNotifications()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // GATT client (central role)
    // ---------------------------------------------------------------------------------------------

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            Log.d(TAG, "central connection addr=${gatt.device.address} status=$status newState=$newState")
            scope.launch { handleCentralConnectionChange(gatt, status, newState) }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            Log.d(TAG, "servicesDiscovered status=$status")
            scope.launch { handleServicesDiscovered(gatt, status) }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            Log.d(TAG, "descriptorWrite uuid=${descriptor.uuid} status=$status")
            scope.launch { handleDescriptorWrite(gatt, descriptor, status) }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            scope.launch { handleClientWrite(gatt, status) }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            scope.launch {
                if (!isActiveClient(gatt)) return@launch
                if (status == BluetoothGatt.GATT_SUCCESS && mtu in BleConstants.DEFAULT_ATT_MTU..517) {
                    negotiatedMtu = mtu
                }
                Log.d(TAG, "central mtu=$mtu negotiatedMtu=$negotiatedMtu status=$status")
                if (status == BluetoothGatt.GATT_SUCCESS || negotiatedMtu > BleConstants.DEFAULT_ATT_MTU) {
                    sendCentralHelloOnce()
                } else {
                    retryMtu247OrHello(gatt)
                }
            }
        }

        override fun onPhyUpdate(gatt: BluetoothGatt, txPhy: Int, rxPhy: Int, status: Int) {
            scope.launch {
                if (!isActiveClient(gatt)) return@launch
                Log.d(TAG, "central phy tx=$txPhy rx=$rxPhy status=$status")
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            scope.launch { handleRemoteRssi(gatt, rssi, status) }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            handleNotification(gatt, characteristic, characteristic.value?.copyOf() ?: return)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleNotification(gatt, characteristic, value.copyOf())
        }
    }

    private fun handleNotification(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, data: ByteArray) {
        if (characteristic.uuid != BleConstants.TX_UUID) return
        scope.launch { handleClientChunk(gatt, data) }
    }

    private fun isActiveClient(gatt: BluetoothGatt): Boolean {
        val current = role as? Role.Central ?: return false
        if (!current.device.address.equals(gatt.device.address, ignoreCase = true)) return false
        val active = gattClient
        if (active == null) {
            gattClient = gatt
            return true
        }
        return active === gatt || active.device.address.equals(gatt.device.address, ignoreCase = true)
    }

    private fun handleCentralConnectionChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (!isActiveClient(gatt)) {
            Log.w(TAG, "ignoring stale central callback status=$status newState=$newState")
            try {
                gatt.close()
            } catch (_: Exception) {
                // Ignore stale callback.
            }
            return
        }
        when (newState) {
            BluetoothProfile.STATE_CONNECTED -> {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    failActiveSession("连接失败（$status）")
                    return
                }
                try {
                    gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                } catch (_: Exception) {
                    // Best effort.
                }
                try {
                    gatt.setPreferredPhy(
                        BluetoothDevice.PHY_LE_2M,
                        BluetoothDevice.PHY_LE_2M,
                        BluetoothDevice.PHY_OPTION_NO_PREFERRED,
                    )
                } catch (_: Exception) {
                    // Best effort: fall back to default PHY.
                }
                if (!gatt.discoverServices()) failActiveSession("无法发现蓝牙服务")
            }
            BluetoothProfile.STATE_DISCONNECTED -> {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    failActiveSession("对方已断开连接")
                } else {
                    failActiveSession("连接失败（$status）")
                }
            }
        }
    }

    private fun handleServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        if (!isActiveClient(gatt)) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            failActiveSession("服务发现失败（$status）")
            return
        }
        val service = gatt.getService(BleConstants.SERVICE_UUID)
        val rx = service?.getCharacteristic(BleConstants.RX_UUID)
        val tx = service?.getCharacteristic(BleConstants.TX_UUID)
        if (rx == null || tx == null) {
            failActiveSession("对方不是兼容的 BleApp 设备")
            return
        }
        clientRx = rx
        clientTx = tx
        val notificationsEnabled = gatt.setCharacteristicNotification(tx, true)
        val cccd = tx.getDescriptor(BleConstants.CCCD_UUID)
        if (!notificationsEnabled || cccd == null) {
            failActiveSession("无法启用消息通知")
            return
        }
        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (!gatt.writeDescriptor(cccd)) failActiveSession("无法订阅对方消息")
    }

    private fun handleDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        if (!isActiveClient(gatt)) return
        if (descriptor.uuid != BleConstants.CCCD_UUID) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            failActiveSession("订阅对方消息失败")
            return
        }
        _ui.update { state ->
            val chat = state.chat
            if (state.screen == AppScreen.CHAT && chat != null && chat.link == LinkState.CONNECTING) {
                state.copy(chat = chat.copy(link = LinkState.HANDSHAKING))
            } else {
                state
            }
        }
        requestMtuBeforeHello(gatt)
    }

    @SuppressLint("MissingPermission")
    private fun requestMtuBeforeHello(gatt: BluetoothGatt) {
        mtuJob?.cancel()
        centralHelloStarted = false
        mtuFallbackTried = false
        val started = try {
            gatt.requestMtu(BleConstants.TARGET_MTU)
        } catch (_: Exception) {
            false
        }
        if (!started) {
            retryMtu247OrHello(gatt)
            return
        }
        mtuJob = scope.launch {
            delay(BleConstants.MTU_NEGOTIATE_TIMEOUT_MS)
            if (negotiatedMtu <= BleConstants.DEFAULT_ATT_MTU) {
                retryMtu247OrHello(gatt)
            } else {
                sendCentralHelloOnce()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun retryMtu247OrHello(gatt: BluetoothGatt) {
        if (centralHelloStarted) return
        if (!mtuFallbackTried) {
            mtuFallbackTried = true
            val started = try {
                gatt.requestMtu(247)
            } catch (_: Exception) {
                false
            }
            if (started) {
                mtuJob?.cancel()
                mtuJob = scope.launch {
                    delay(BleConstants.MTU_NEGOTIATE_TIMEOUT_MS)
                    sendCentralHelloOnce()
                }
                return
            }
        }
        sendCentralHelloOnce()
    }

    private fun sendCentralHelloOnce() {
        if (centralHelloStarted) return
        centralHelloStarted = true
        mtuJob?.cancel()
        mtuJob = null
        _ui.update { if (it.screen != AppScreen.CHAT) it.copy(awaitingPeerConfirm = true) else it }
        startSessionTimeout(
            BleConstants.CONNECT_CONFIRM_TIMEOUT_MS,
            timeoutMessage = "对方未及时确认连接，已关闭",
            allowAutoReconnectOnTimeout = _ui.value.screen == AppScreen.CHAT,
        )
        sendHello()
    }

    private fun currentChunkSize(): Int =
        (negotiatedMtu - 3).coerceIn(BleConstants.CHUNK_SIZE, BleConstants.MAX_CHUNK_SIZE)

    private fun handleClientWrite(gatt: BluetoothGatt, status: Int) {
        if (!isActiveClient(gatt) || !clientWriting) return
        val wasAudio = clientWritingAudio
        val wasBulk = clientWritingBulk
        val wasSpeed = clientWritingSpeed
        if (status != BluetoothGatt.GATT_SUCCESS && !wasAudio && !wasBulk && !wasSpeed) {
            Log.w(TAG, "client write failed status=$status chunk=${clientWriteQueue.firstOrNull()?.size ?: -1}")
            failActiveSession("消息发送失败(status=$status)")
            return
        }
        if (status != BluetoothGatt.GATT_SUCCESS && wasSpeed && !speedTestSuppressLogs) {
            Log.w(TAG, "speed write status=$status")
        }
        clientNormalWriteFirstFailMs = 0L
        audioWriteJob?.cancel()
        audioWriteJob = null
        val queue = when {
            wasAudio -> clientAudioQueue
            wasBulk -> clientBulkQueue
            wasSpeed -> clientSpeedQueue
            else -> clientWriteQueue
        }
        if (queue.isNotEmpty()) {
            val sentSize = queue.first().size
            queue.removeFirst()
            rateMeter.onTx(sentSize)
        }
        clientWriting = false
        clientWritingAudio = false
        clientWritingBulk = false
        clientWritingSpeed = false
        pumpClientWrites()
    }

    private fun handleClientChunk(gatt: BluetoothGatt, data: ByteArray) {
        if (!isActiveClient(gatt)) return
        rateMeter.onRx(data.size)
        for (frame in assembler.feed(data)) {
            if (role == Role.None) break
            handleFrame(frame)
        }
    }

    @SuppressLint("MissingPermission")
    private fun pumpClientWrites() {
        if (clientWriting) return
        if (speedWriteRetryJob != null || normalWriteRetryJob != null || bulkWriteRetryJob != null) return
        val gatt = gattClient ?: return
        val rx = clientRx ?: return
        val fromAudio = clientAudioQueue.isNotEmpty()
        val fromNormal = !fromAudio && clientWriteQueue.isNotEmpty()
        val fromBulk = !fromAudio && !fromNormal && clientBulkQueue.isNotEmpty()
        val fromSpeed = !fromAudio && !fromNormal && !fromBulk && clientSpeedQueue.isNotEmpty()
        val queue = when {
            fromAudio -> clientAudioQueue
            fromNormal -> clientWriteQueue
            fromBulk -> clientBulkQueue
            fromSpeed -> clientSpeedQueue
            else -> return
        }
        val chunk = queue.firstOrNull() ?: return
        clientWriting = true
        clientWritingAudio = fromAudio
        clientWritingBulk = fromBulk
        clientWritingSpeed = fromSpeed
        rx.writeType = if (fromAudio || fromBulk || fromSpeed) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        rx.value = chunk
        val started = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(rx, chunk, rx.writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                gatt.writeCharacteristic(rx)
            }
        } catch (e: Exception) {
            Log.w(TAG, "writeCharacteristic threw size=${chunk.size} fromAudio=$fromAudio fromBulk=$fromBulk fromSpeed=$fromSpeed", e)
            false
        }
        if (!started) {
            clientWriting = false
            clientWritingAudio = false
            clientWritingBulk = false
            clientWritingSpeed = false
            if (fromAudio) {
                if (clientAudioQueue.isNotEmpty()) clientAudioQueue.removeFirst()
                pumpClientWrites()
            } else if (fromBulk) {
                bulkWriteRetryJob = scope.launch {
                    delay(10)
                    bulkWriteRetryJob = null
                    if (isActiveClient(gatt) && role != Role.None) pumpClientWrites()
                }
            } else if (fromSpeed) {
                speedWriteRetryJob = scope.launch {
                    delay(10)
                    speedWriteRetryJob = null
                    if (isActiveClient(gatt) && role != Role.None) pumpClientWrites()
                }
            } else {
                val now = SystemClock.elapsedRealtime()
                if (clientNormalWriteFirstFailMs == 0L) clientNormalWriteFirstFailMs = now
                if (now - clientNormalWriteFirstFailMs < 8000L) {
                    Log.w(TAG, "normal writeCharacteristic false size=${chunk.size}, backing off 40ms")
                    normalWriteRetryJob = scope.launch {
                        delay(40)
                        normalWriteRetryJob = null
                        if (isActiveClient(gatt) && role != Role.None) pumpClientWrites()
                    }
                } else {
                    clientNormalWriteFirstFailMs = 0L
                    Log.w(TAG, "normal writeCharacteristic false for >8s size=${chunk.size}")
                    failActiveSession("消息发送失败(write=false 持续超时)")
                }
            }
            return
        }
        clientNormalWriteFirstFailMs = 0L
        if (fromAudio || fromBulk || fromSpeed) {
            audioWriteJob?.cancel()
            audioWriteJob = scope.launch {
                delay(BleConstants.CALL_AUDIO_WRITE_TIMEOUT_MS)
                if (clientWriting) {
                    if (clientWritingAudio && clientAudioQueue.isNotEmpty()) {
                        clientAudioQueue.removeFirst()
                    } else if (clientWritingBulk && clientBulkQueue.isNotEmpty()) {
                        clientBulkQueue.removeFirst()
                    } else if (clientWritingSpeed && clientSpeedQueue.isNotEmpty()) {
                        clientSpeedQueue.removeFirst()
                    }
                    clientWriting = false
                    clientWritingAudio = false
                    clientWritingBulk = false
                    clientWritingSpeed = false
                    pumpClientWrites()
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Framing / handshake / messages
    // ---------------------------------------------------------------------------------------------

    private fun enqueueFrame(frame: ByteArray, bulk: Boolean = false) {
        val chunks = FrameProtocol.chunks(frame, currentChunkSize())
        when (role) {
            is Role.Central -> {
                if (bulk) clientBulkQueue.addAll(chunks) else clientWriteQueue.addAll(chunks)
                pumpClientWrites()
            }
            is Role.Peripheral -> {
                if (bulk) serverBulkQueue.addAll(chunks) else serverNotifyQueue.addAll(chunks)
                pumpServerNotifications()
            }
            Role.None -> Unit
        }
    }

    private fun allocateMessageId(): Int {
        var candidate = nextMessageId and 0xFFFF
        var attempts = 0
        while ((candidate == 0 || pendingMessages.containsKey(candidate) || pendingVoiceParts.containsKey(candidate)) && attempts < 0xFFFF) {
            candidate = (candidate + 1) and 0xFFFF
            attempts++
        }
        nextMessageId = (candidate + 1) and 0xFFFF
        return candidate
    }

    private fun startSessionTimeout(
        timeoutMs: Long,
        timeoutMessage: String = "对方未响应，连接已关闭",
        allowAutoReconnectOnTimeout: Boolean = true,
    ) {
        helloJob?.cancel()
        helloJob = scope.launch {
            delay(timeoutMs)
            val chat = _ui.value.chat
            if (role != Role.None && chat?.link != LinkState.CONNECTED) {
                if (role is Role.Peripheral && pendingIncomingPeer != null) {
                    helloJob = null
                    rejectIncomingConnectionInternal(BleConstants.CONNECT_REJECT_REASON_TIMEOUT, timeoutMessage)
                } else {
                    failActiveSession(timeoutMessage, allowAutoReconnect = allowAutoReconnectOnTimeout)
                }
            }
        }
    }

    private fun sendHello() {
        val session = crypto ?: return
        val payload = HelloCodec.encode(_ui.value.profile, session.publicKeyRaw)
        val frame = FrameProtocol.Frame(FrameProtocol.Type.HELLO, allocateMessageId(), payload)
        enqueueFrame(FrameProtocol.encode(frame))
    }

    private fun sendAck(messageId: Int) {
        val frame = FrameProtocol.Frame(FrameProtocol.Type.ACK, messageId, ByteArray(0))
        enqueueFrame(FrameProtocol.encode(frame))
    }

    private fun sendByeFrame() {
        if (role == Role.None) return
        val frame = FrameProtocol.Frame(FrameProtocol.Type.BYE, allocateMessageId(), ByteArray(0))
        enqueueFrame(FrameProtocol.encode(frame))
    }

    private fun handleFrame(frame: FrameProtocol.Frame) {
        if (frame.type != FrameProtocol.Type.CALL_AUDIO && frame.type != FrameProtocol.Type.SPEED_TEST) {
            Log.d(TAG, "frame type=${frame.type} id=${frame.messageId} bytes=${frame.payload.size} role=$role")
        }
        when (frame.type) {
            FrameProtocol.Type.HELLO -> handleHello(frame)
            FrameProtocol.Type.TEXT -> handleText(frame)
            FrameProtocol.Type.ACK -> handleAck(frame.messageId)
            FrameProtocol.Type.BYE -> {
                val message = if (role is Role.Peripheral && pendingIncomingPeer != null) {
                    "对方已取消连接请求"
                } else {
                    "对方已结束聊天"
                }
                failActiveSession(message, allowAutoReconnect = false)
            }
            FrameProtocol.Type.CONNECT_REJECT -> handleConnectReject(frame.payload)
            FrameProtocol.Type.SIGNAL -> handleSignalReport(frame.payload)
            FrameProtocol.Type.VOICE -> handleIncomingVoice(frame)
            FrameProtocol.Type.IMAGE -> handleIncomingImage(frame)
            FrameProtocol.Type.SPEED_TEST -> handleSpeedTest(frame)
            FrameProtocol.Type.CALL_INVITE -> handleCallInvite(frame.payload)
            FrameProtocol.Type.CALL_ACCEPT -> handleCallAccept()
            FrameProtocol.Type.CALL_REJECT -> handleCallReject(frame.payload)
            FrameProtocol.Type.CALL_END -> handleCallEnd()
            FrameProtocol.Type.CALL_AUDIO -> handleCallAudio(frame)
        }
    }

    private fun handleHello(frame: FrameProtocol.Frame) {
        if (role is Role.Peripheral && pendingIncomingPeer != null) return
        val session = crypto ?: Crypto.Session().also { crypto = it }
        if (session.hasKey && peerProfile != null) {
            if (role is Role.Peripheral) sendHello()
            return
        }
        val hello = HelloCodec.decode(frame.payload) ?: run {
            Log.w(TAG, "hello decode failed")
            return
        }
        val derived = runCatching { session.deriveKey(hello.publicKey) }.isSuccess
        if (!derived) {
            Log.w(TAG, "hello key derivation failed")
            failActiveSession("握手失败：对方公钥无效", allowAutoReconnect = false)
            return
        }
        when (role) {
            is Role.Peripheral -> {
                pendingIncomingPeer = hello.profile
                startSessionTimeout(
                    BleConstants.CONNECT_CONFIRM_TIMEOUT_MS,
                    timeoutMessage = "连接确认超时，已自动关闭",
                    allowAutoReconnectOnTimeout = false,
                )
                _ui.update { it.copy(incomingConnectRequest = hello.profile, notice = null) }
                Log.d(TAG, "incoming connect request from ${hello.profile.nickname} awaiting local confirm")
            }
            is Role.Central -> {
                peerProfile = hello.profile
                helloJob?.cancel()
                helloJob = null
                openChat(hello.profile)
            }
            Role.None -> Unit
        }
    }

    private fun handleConnectReject(payload: ByteArray) {
        if (role !is Role.Central) return
        val message = when (payload.firstOrNull()?.toInt()) {
            BleConstants.CONNECT_REJECT_REASON_TIMEOUT -> "对方未及时确认连接，已关闭"
            else -> "对方拒绝了连接请求"
        }
        Log.d(TAG, "peer rejected connection request reason=${payload.firstOrNull()?.toInt()}")
        failActiveSession(message, allowAutoReconnect = false)
    }

    fun acceptIncomingConnection() {
        val pending = pendingIncomingPeer ?: return
        if (role !is Role.Peripheral) return
        pendingIncomingPeer = null
        helloJob?.cancel()
        helloJob = null
        peerProfile = pending
        _ui.update { it.copy(incomingConnectRequest = null, notice = null) }
        sendHello()
        openChat(pending)
        Log.d(TAG, "accepted incoming connection peer=${pending.deviceId}")
    }

    fun rejectIncomingConnection() {
        rejectIncomingConnectionInternal(BleConstants.CONNECT_REJECT_REASON_USER, "已拒绝对方的连接请求")
    }

    private fun rejectIncomingConnectionInternal(reasonCode: Int, localNotice: String) {
        if (role !is Role.Peripheral || pendingIncomingPeer == null) return
        pendingIncomingPeer = null
        helloJob?.cancel()
        helloJob = null
        val rejectFrame = FrameProtocol.Frame(
            FrameProtocol.Type.CONNECT_REJECT,
            allocateMessageId(),
            byteArrayOf(reasonCode.toByte()),
        )
        enqueueFrame(FrameProtocol.encode(rejectFrame))
        val sessionRole = role
        _ui.update { it.copy(incomingConnectRequest = null) }
        rejectFlushJob?.cancel()
        rejectFlushJob = scope.launch {
            delay(BleConstants.BYE_FLUSH_MS)
            rejectFlushJob = null
            if (role === sessionRole && role is Role.Peripheral) {
                endLocalSession(cancelServerConnection = true)
                _ui.update { it.copy(notice = localNotice) }
                syncDiscovery()
            }
        }
    }

    private fun openChat(peer: Profile) {
        nextAutoReconnectAt = 0L
        cancelAutoReconnect()
        val history = store.loadMessages(peer.deviceId)
        _ui.update { state ->
            val existing = state.chat
            if (existing != null) {
                state.copy(
                    screen = AppScreen.CHAT,
                    chat = existing.copy(
                        peer = peer,
                        link = LinkState.CONNECTED,
                        disconnectReason = null,
                        signalRssi = null,
                        mtu = negotiatedMtu,
                    ),
                    connectingPeerId = null,
                    awaitingPeerConfirm = false,
                    notice = null,
                )
            } else {
                state.copy(
                    screen = AppScreen.CHAT,
                    chat = ChatState(peer = peer, messages = history, link = LinkState.CONNECTED, mtu = negotiatedMtu),
                    connectingPeerId = null,
                    awaitingPeerConfirm = false,
                    notice = null,
                )
            }
        }
        startSignalMonitoring()
        startRateMonitoring()
    }

    private fun startRateMonitoring() {
        rateMeterJob?.cancel()
        rateMeter.reset()
        rateMeterJob = scope.launch {
            while (isActive) {
                if (_ui.value.chat?.link != LinkState.CONNECTED || role == Role.None) break
                val (tx, rx) = rateMeter.rates(SystemClock.elapsedRealtime())
                _ui.update { st ->
                    val c = st.chat ?: return@update st
                    if (c.link != LinkState.CONNECTED) return@update st
                    if (c.txBps == tx && c.rxBps == rx && c.mtu == negotiatedMtu) return@update st
                    st.copy(chat = c.copy(txBps = tx, rxBps = rx, mtu = negotiatedMtu))
                }
                delay(500)
            }
        }
    }

    private fun startSignalMonitoring() {
        signalJob?.cancel()
        signalJob = null
        if (role !is Role.Central || _ui.value.chat?.link != LinkState.CONNECTED) return
        signalJob = scope.launch {
            while (isActive) {
                if (role !is Role.Central || _ui.value.chat?.link != LinkState.CONNECTED || gattClient == null) break
                readRemoteRssiSafely()
                delay(BleConstants.SIGNAL_RSSI_INTERVAL_MS)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun readRemoteRssiSafely() {
        val gatt = gattClient ?: return
        try {
            gatt.readRemoteRssi()
        } catch (_: Exception) {
            // Next interval will retry.
        }
    }

    private fun handleRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
        if (!isActiveClient(gatt)) return
        if (status != BluetoothGatt.GATT_SUCCESS || rssi !in -127..-1) return
        if (role !is Role.Central || _ui.value.chat?.link != LinkState.CONNECTED) return
        _ui.update { state ->
            val chat = state.chat ?: return@update state
            state.copy(chat = chat.copy(signalRssi = rssi))
        }
        val frame = FrameProtocol.Frame(FrameProtocol.Type.SIGNAL, allocateMessageId(), byteArrayOf(rssi.toByte()))
        enqueueFrame(FrameProtocol.encode(frame))
    }

    private fun handleSignalReport(payload: ByteArray) {
        if (role !is Role.Peripheral || payload.size != 1) return
        val rssi = payload[0].toInt()
        if (rssi !in -127..-1 || _ui.value.chat?.link != LinkState.CONNECTED) return
        _ui.update { state ->
            val chat = state.chat ?: return@update state
            state.copy(chat = chat.copy(signalRssi = rssi))
        }
    }

    private fun handleAck(messageId: Int) {
        val pending = pendingMessages.remove(messageId)
        if (pending != null) {
            pending.ackJob?.cancel()
            updateMessageStatus(pending.localId, MessageStatus.DELIVERED)
        } else if (!handleVoicePartAck(messageId)) {
            handleImagePartAck(messageId)
        }
    }

    private fun handleText(frame: FrameProtocol.Frame) {
        val session = crypto ?: return
        if (!session.hasKey) return
        val chat = _ui.value.chat ?: return
        if (chat.link != LinkState.CONNECTED) return
        val plaintext = try {
            session.decrypt(frame.payload, FrameProtocol.aad(FrameProtocol.Type.TEXT, frame.messageId))
        } catch (_: Exception) {
            return
        }
        if (frame.messageId in recentIncomingIds) {
            sendAck(frame.messageId)
            return
        }
        recentIncomingIds += frame.messageId
        while (recentIncomingIds.size > BleConstants.MAX_RECENT_IDS) {
            recentIncomingIds.remove(recentIncomingIds.first())
        }
        val text = String(plaintext, Charsets.UTF_8)
        appendMessage(
            ChatMessage(
                localId = UUID.randomUUID().toString(),
                messageId = frame.messageId,
                direction = MessageDirection.INCOMING,
                text = text,
                timestamp = System.currentTimeMillis(),
                status = MessageStatus.DELIVERED,
            ),
        )
        sendAck(frame.messageId)
    }

    private fun appendMessage(message: ChatMessage) {
        val chat = _ui.value.chat ?: return
        val messages = (chat.messages + message).takeLast(BleConstants.MAX_HISTORY)
        _ui.update { state ->
            val current = state.chat ?: return@update state
            state.copy(chat = current.copy(messages = messages))
        }
        persistCurrentChatMessages()
    }

    private fun updateMessageStatus(
        localId: String,
        status: MessageStatus,
        messageId: Int? = null,
        progress: Int? = null,
    ) {
        val chat = _ui.value.chat ?: return
        var changed = false
        val targetProgress = if (status == MessageStatus.SENDING) progress else null
        val updated = chat.messages.map { message ->
            if (message.localId == localId &&
                (message.status != status ||
                    (messageId != null && message.messageId != messageId) ||
                    message.progress != targetProgress)
            ) {
                changed = true
                message.copy(status = status, messageId = messageId ?: message.messageId, progress = targetProgress)
            } else {
                message
            }
        }
        if (!changed) return
        _ui.update { state ->
            val current = state.chat ?: return@update state
            state.copy(chat = current.copy(messages = updated))
        }
        persistCurrentChatMessages()
    }

    private fun persistCurrentChatMessages() {
        val chat = _ui.value.chat ?: return
        store.saveMessages(chat.peer.deviceId, chat.messages)
    }

    private fun scheduleAckTimeout(messageId: Int) {
        val pending = pendingMessages[messageId] ?: return
        pending.ackJob?.cancel()
        pending.ackJob = scope.launch {
            delay(BleConstants.ACK_TIMEOUT_MS)
            val current = pendingMessages[messageId] ?: return@launch
            if (current.attempts < BleConstants.ACK_MAX_RETRIES) {
                current.attempts++
                enqueueFrame(current.frame)
                scheduleAckTimeout(messageId)
            } else {
                pendingMessages.remove(messageId)
                updateMessageStatus(current.localId, MessageStatus.FAILED)
            }
        }
    }

    private fun failActiveSession(reason: String, allowAutoReconnect: Boolean = true) {
        Log.w(TAG, "end session: $reason")
        val hadChat = _ui.value.chat != null
        val wasPeripheral = role is Role.Peripheral
        endLocalSession(cancelServerConnection = wasPeripheral)
        if (hadChat) {
            if (allowAutoReconnect) {
                nextAutoReconnectAt = System.currentTimeMillis() + BleConstants.AUTO_RECONNECT_RETRY_MS
            } else {
                nextAutoReconnectAt = 0L
                cancelAutoReconnect()
            }
            _ui.update { state ->
                val chat = state.chat
                if (chat == null) {
                    state.copy(notice = reason)
                } else {
                    state.copy(
                        screen = AppScreen.CHAT,
                        chat = chat.copy(
                            link = if (allowAutoReconnect) LinkState.WAITING else LinkState.DISCONNECTED,
                            disconnectReason = reason,
                            messages = chat.messages.map { message ->
                                if (message.direction == MessageDirection.OUTGOING && message.status == MessageStatus.SENDING) {
                                    message.copy(status = MessageStatus.FAILED, progress = null)
                                } else {
                                    message
                                }
                            },
                        ),
                        notice = null,
                    )
                }
            }
            persistCurrentChatMessages()
            Log.d(TAG, "chat link -> ${if (allowAutoReconnect) "WAITING" else "DISCONNECTED"}")
        } else {
            _ui.update { it.copy(notice = reason) }
        }
        syncDiscovery()
    }

    private fun resetTransportState() {
        rejectFlushJob?.cancel()
        rejectFlushJob = null
        pendingIncomingPeer = null
        _ui.update { it.copy(incomingConnectRequest = null, awaitingPeerConfirm = false) }
        cancelAutoReconnect()
        helloJob?.cancel()
        helloJob = null
        signalJob?.cancel()
        signalJob = null
        callTimeoutJob?.cancel()
        callTimeoutJob = null
        stopRinging()
        stopCallAudio()
        val droppedCall = _ui.value.chat?.call
        _ui.update { state ->
            val chat = state.chat
            if (chat != null && (chat.signalRssi != null || chat.call != null || chat.speedTest != null || chat.pingStats != null || chat.pingRunning || chat.txBps != 0L || chat.rxBps != 0L)) {
                val messages = if (droppedCall != null) {
                    val outcome = when {
                        droppedCall.phase == CallPhase.ACTIVE -> CallOutcome.INTERRUPTED
                        droppedCall.incoming -> CallOutcome.MISSED
                        else -> CallOutcome.INTERRUPTED
                    }
                    val record = CallRecords.buildMessage(
                        callId = droppedCall.id,
                        incoming = droppedCall.incoming,
                        outcome = outcome,
                        connectedAt = droppedCall.connectedAt,
                        detail = if (outcome == CallOutcome.MISSED) "连接中断" else "",
                    )
                    CallRecords.appendIfAbsent(chat.messages, record, BleConstants.MAX_HISTORY)
                } else {
                    chat.messages
                }
                state.copy(
                    chat = chat.copy(
                        signalRssi = null,
                        call = null,
                        messages = messages,
                        txBps = 0L,
                        rxBps = 0L,
                        speedTest = null,
                        pingStats = null,
                        pingRunning = false,
                    ),
                )
            } else {
                state
            }
        }
        if (droppedCall != null) persistCurrentChatMessages()
        serverNotifyJob?.cancel()
        serverNotifyJob = null
        lastServerNotifyAtMs = 0L
        serverNotifyCallbackSeen = false
        mtuJob?.cancel()
        mtuJob = null
        centralHelloStarted = false
        mtuFallbackTried = false
        negotiatedMtu = BleConstants.DEFAULT_ATT_MTU
        pendingMessages.values.forEach { it.ackJob?.cancel() }
        pendingMessages.clear()
        pendingVoiceParts.values.forEach { it.ackJob?.cancel() }
        pendingVoiceParts.clear()
        activeVoiceSend = null
        voiceSendQueue.clear()
        incomingVoiceBuffers.clear()
        pendingImageParts.values.forEach { it.ackJob?.cancel() }
        pendingImageParts.clear()
        activeImageSend = null
        imageSendQueue.clear()
        incomingImageBuffers.clear()
        clientWriteQueue.clear()
        clientNormalWriteFirstFailMs = 0L
        serverNotifyQueue.clear()
        clientAudioQueue.clear()
        serverAudioQueue.clear()
        clientBulkQueue.clear()
        serverBulkQueue.clear()
        clientSpeedQueue.clear()
        serverSpeedQueue.clear()
        audioWriteJob?.cancel()
        audioWriteJob = null
        speedWriteRetryJob?.cancel()
        speedWriteRetryJob = null
        normalWriteRetryJob?.cancel()
        normalWriteRetryJob = null
        bulkWriteRetryJob?.cancel()
        bulkWriteRetryJob = null
        clientWriting = false
        clientWritingAudio = false
        clientWritingBulk = false
        clientWritingSpeed = false
        assembler = FrameProtocol.Assembler()
        crypto = null
        peerProfile = null
        nextMessageId = 1
        recentIncomingIds.clear()
        clientRx = null
        clientTx = null
    }

    private fun endLocalSession(cancelServerConnection: Boolean) {
        val currentRole = role
        val deviceToCancel = (currentRole as? Role.Peripheral)?.device ?: serverDevice
        val client = gattClient
        resetTransportState()
        role = Role.None
        gattClient = null
        serverDevice = null
        _ui.update { it.copy(connectingPeerId = null) }
        if (cancelServerConnection && deviceToCancel != null) cancelGattServerConnection(deviceToCancel)
        if (client != null) {
            try {
                client.disconnect()
                client.close()
            } catch (_: Exception) {
                // Ignore.
            }
        }
    }

    private fun hasPermissions(): Boolean = requiredPermissions.all { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun isLocationEnabled(): Boolean {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.isLocationEnabled
        } else {
            Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF,
            ) != Settings.Secure.LOCATION_MODE_OFF
        }
    }
}
