import Combine
import CoreBluetooth
import Foundation
import UIKit

/// Single-peer BLE transport. Both phones advertise while on the discovery screen;
/// the phone that taps a card becomes the GATT central, the other one the GATT server.
/// No bonding or passkey is used: the link is secured with an app-layer P-256 ECDH handshake.
final class AppModel: NSObject, ObservableObject {
    @Published private(set) var ui: UiState

    private let store: LocalStore
    private var centralManager: CBCentralManager!
    private var peripheralManager: CBPeripheralManager!

    private var gattService: CBMutableService?
    private var rxCharacteristic: CBMutableCharacteristic?
    private var txCharacteristic: CBMutableCharacteristic?
    private var serviceAdded = false

    private enum Role {
        case none
        case central(CBPeripheral)
        case peripheral(CBCentral)
    }
    private var role: Role = .none

    private final class PendingOutgoing {
        let localId: String
        let frame: Data
        var attempts = 0
        var ackWork: DispatchWorkItem?

        init(localId: String, frame: Data) {
            self.localId = localId
            self.frame = frame
        }
    }

    private var appInForeground = true
    private var scanning = false
    private var advertising = false
    private var pruneTimer: Timer?
    private var devices: [String: CBPeripheral] = [:]

    private var centralPeripheral: CBPeripheral?
    private var clientRx: CBCharacteristic?
    private var clientTx: CBCharacteristic?
    private var clientWriting = false
    private var clientWriteQueue: [Data] = []

    private var subscribedCentral: CBCentral?
    private var serverNotifying = false
    private var serverNotifyQueue: [Data] = []

    private var assembler = FrameProtocol.Assembler()
    private var crypto: Crypto.Session?
    private var sessionTimeoutWork: DispatchWorkItem?
    private var nextMessageId = 1
    private var pendingMessages: [Int: PendingOutgoing] = [:]
    private var recentIncomingIds: [Int] = []
    private var byeWork: DispatchWorkItem?

    override init() {
        let store = LocalStore()
        self.store = store
        self.ui = UiState(profile: store.loadOrCreateProfile())
        super.init()
        centralManager = CBCentralManager(delegate: self, queue: .main)
        peripheralManager = CBPeripheralManager(delegate: self, queue: .main)
    }

    // MARK: - Public API

    func refreshEnvironment() {
        let state: BleAvailability
        let auth = CBManager.authorization
        if centralManager.state == .unsupported || peripheralManager.state == .unsupported {
            state = .unsupported
        } else if auth == .denied || auth == .restricted || auth == .notDetermined {
            state = .needsPermission
        } else if centralManager.state == .poweredOff || peripheralManager.state == .poweredOff {
            state = .bluetoothOff
        } else if centralManager.state == .poweredOn && peripheralManager.state == .poweredOn {
            state = .ready
        } else {
            state = .checking
        }
        let previous = ui.availability
        update { $0.availability = state }
        if state != .ready {
            stopScanInternal()
            stopAdvertisingInternal()
            if !roleIsNone {
                failActiveSession(reason: state == .bluetoothOff ? "蓝牙已关闭" : "蓝牙不可用")
            }
        } else {
            ensureGattService()
        }
        if previous != state || state == .ready {
            syncDiscovery()
        }
    }

    func requestBluetoothAccess() {
        let auth = CBManager.authorization
        if auth == .denied || auth == .restricted {
            if let url = URL(string: UIApplication.openSettingsURLString) {
                UIApplication.shared.open(url)
            }
            return
        }
        if auth == .notDetermined {
            // Instantiating the managers already triggers the system prompt; this nudges
            // CoreBluetooth if the user dismissed the prompt earlier.
            centralManager.scanForPeripherals(
                withServices: nil,
                options: [CBCentralManagerScanOptionAllowDuplicatesKey: true]
            )
        }
        refreshEnvironment()
    }

    func setForeground(_ inForeground: Bool) {
        if appInForeground == inForeground { return }
        appInForeground = inForeground
        if inForeground {
            refreshEnvironment()
        } else {
            stopScanInternal()
            stopAdvertisingInternal()
        }
    }

    func setProfileVisible(_ visible: Bool) {
        if ui.profileVisible == visible { return }
        update { $0.profileVisible = visible }
        syncDiscovery()
    }

    func openProfile() {
        if !roleIsNone || ui.connectingPeerId != nil { return }
        update { $0.screen = .profile }
        syncDiscovery()
    }

    func closeProfile() {
        update { $0.screen = .discovery }
        syncDiscovery()
    }

    func saveProfile(_ profile: Profile) {
        let trimmed = profile.nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        let nickname = trimmed.isEmpty ? "新用户" : String(trimmed.prefix(16))
        var draft = profile
        draft.nickname = nickname
        draft.shortCode = ShortCodes.fromNickname(nickname)
        draft.age = min(max(profile.age, 18), 80)
        let sanitized = store.saveProfile(draft)
        update { state in
            state.profile = sanitized
            state.screen = .discovery
        }
        syncDiscovery()
    }

    func updateFilter(_ filter: DiscoveryFilter) {
        update { $0.filter = filter }
    }

    func clearNotice() {
        update { $0.notice = nil }
    }

    func connectTo(peerId: String) {
        guard ui.screen == .discovery,
              ui.connectingPeerId == nil,
              roleIsNone,
              ui.availability == .ready else { return }
        guard let peripheral = devices[peerId] else {
            update { $0.notice = "设备已离开附近，请刷新列表" }
            return
        }
        stopScanInternal()
        stopAdvertisingInternal()
        resetTransportState()
        role = .central(peripheral)
        centralPeripheral = peripheral
        crypto = Crypto.Session()
        peripheral.delegate = self
        update { state in
            state.connectingPeerId = peerId
            state.notice = nil
        }
        centralManager.connect(peripheral, options: nil)
        startSessionTimeout(ms: BleConstants.connectTimeoutMs)
    }

    func sendText(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let text = String(trimmed.prefix(BleConstants.maxTextChars))
        guard !text.isEmpty else { return }
        guard let chat = ui.chat,
              chat.link == .connected,
              let session = crypto,
              session.hasKey else { return }
        let messageId = allocateMessageId()
        let aad = FrameProtocol.aad(type: FrameType.text, messageId: messageId)
        guard let payload = try? session.encrypt(Data(text.utf8), aad: aad) else {
            update { $0.notice = "消息加密失败" }
            return
        }
        let frame = Frame(type: FrameType.text, messageId: messageId, payload: payload)
        guard let frameBytes = try? FrameProtocol.encode(frame) else { return }
        let message = ChatMessage(
            localId: UUID().uuidString.lowercased(),
            messageId: messageId,
            direction: .outgoing,
            text: text,
            timestamp: nowMs(),
            status: .sending
        )
        appendMessage(message)
        pendingMessages[messageId] = PendingOutgoing(localId: message.localId, frame: frameBytes)
        enqueueFrame(frameBytes)
        scheduleAckTimeout(messageId)
    }

    func leaveChat() {
        guard let chat = ui.chat else {
            if !roleIsNone { endLocalSession() }
            finishLeaving()
            return
        }
        if case .peripheral = role, chat.link != .disconnected {
            sendByeFrame()
            byeWork?.cancel()
            let work = DispatchWorkItem { [weak self] in
                guard let self else { return }
                self.endLocalSession()
                self.finishLeaving()
            }
            byeWork = work
            DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(BleConstants.byeFlushMs), execute: work)
            return
        }
        endLocalSession()
        finishLeaving()
    }

    // MARK: - Discovery / advertising

    private var roleIsNone: Bool {
        if case .none = role { return true }
        return false
    }

    private func finishLeaving() {
        update { state in
            state.screen = .discovery
            state.chat = nil
            state.connectingPeerId = nil
        }
        syncDiscovery()
    }

    private func syncDiscovery() {
        let active = ui.screen == .discovery
            && appInForeground
            && ui.availability == .ready
            && roleIsNone
        if active {
            startScanInternal()
            if ui.profileVisible {
                startAdvertisingInternal()
            } else {
                stopAdvertisingInternal()
            }
        } else {
            stopScanInternal()
            stopAdvertisingInternal()
        }
    }

    private func startScanInternal() {
        if scanning || !roleIsNone { return }
        guard ui.availability == .ready, centralManager.state == .poweredOn else { return }
        centralManager.scanForPeripherals(
            withServices: nil,
            options: [CBCentralManagerScanOptionAllowDuplicatesKey: true]
        )
        scanning = true
        update { $0.scanning = true }
        pruneTimer?.invalidate()
        pruneTimer = Timer.scheduledTimer(withTimeInterval: BleConstants.scanPruneSeconds, repeats: true) { [weak self] _ in
            self?.prunePeers()
        }
    }

    private func stopScanInternal() {
        pruneTimer?.invalidate()
        pruneTimer = nil
        guard scanning else { return }
        scanning = false
        centralManager.stopScan()
        update { $0.scanning = false }
    }

    private func prunePeers() {
        let cutoff = nowMs() - BleConstants.peerStaleMs
        update { state in
            state.nearby.removeAll { $0.lastSeen < cutoff }
        }
    }

    private func handleScanResult(peripheral: CBPeripheral, advertisementData: [String: Any], rssi: Int) {
        guard scanning, roleIsNone else { return }
        guard let uuids = advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] else { return }
        guard let advertised = uuids.compactMap({ AdvertiseCodec.decode($0.data) }).first else { return }
        let id = peripheral.identifier.uuidString
        devices[id] = peripheral
        let peer = NearbyPeer(id: id, advertised: advertised, rssi: rssi, lastSeen: nowMs())
        update { state in
            state.nearby.removeAll { $0.id == id }
            state.nearby.append(peer)
            state.nearby.sort { lhs, rhs in
                if lhs.rssi != rhs.rssi { return lhs.rssi > rhs.rssi }
                return lhs.advertised.shortCode < rhs.advertised.shortCode
            }
        }
    }

    private func startAdvertisingInternal() {
        if advertising || !roleIsNone { return }
        guard ui.availability == .ready, ui.profileVisible, peripheralManager.state == .poweredOn else { return }
        ensureGattService()
        let advertised = ui.profile.advertised(nonce: Crypto.randomNonce16())
        let uuidString = AdvertiseCodec.toUuidString(AdvertiseCodec.encode(advertised))
        let data: [String: Any] = [CBAdvertisementDataServiceUUIDsKey: [CBUUID(string: uuidString)]]
        peripheralManager.startAdvertising(data)
        advertising = true
        update { $0.advertising = true }
    }

    private func stopAdvertisingInternal() {
        if advertising || peripheralManager.isAdvertising {
            advertising = false
            peripheralManager.stopAdvertising()
        }
        if ui.advertising {
            update { $0.advertising = false }
        }
    }

    // MARK: - GATT server (peripheral role)

    private func ensureGattService() {
        guard let peripheralManager, peripheralManager.state == .poweredOn, !serviceAdded else { return }
        serviceAdded = true
        let rx = CBMutableCharacteristic(
            type: BleConstants.rxUUID,
            properties: [.write],
            value: nil,
            permissions: [.writeable]
        )
        let tx = CBMutableCharacteristic(
            type: BleConstants.txUUID,
            properties: [.notify, .read],
            value: nil,
            permissions: [.readable]
        )
        let service = CBMutableService(type: BleConstants.serviceUUID, primary: true)
        service.characteristics = [rx, tx]
        rxCharacteristic = rx
        txCharacteristic = tx
        gattService = service
        peripheralManager.add(service)
    }

    private func acceptPeripheralCentral(_ central: CBCentral) -> Bool {
        switch role {
        case .none:
            beginPeripheralSession(central: central)
            return true
        case .peripheral(let active):
            if active.identifier == central.identifier {
                subscribedCentral = central
                return true
            }
            return false
        case .central:
            return false
        }
    }

    private func beginPeripheralSession(central: CBCentral) {
        resetTransportState()
        role = .peripheral(central)
        subscribedCentral = central
        crypto = Crypto.Session()
        startHelloTimeout()
        update { state in
            state.connectingPeerId = nil
            state.notice = nil
        }
        syncDiscovery()
    }

    private func handleServerChunk(_ data: Data) {
        guard case .peripheral = role else { return }
        for frame in assembler.feed(data) {
            if roleIsNone { break }
            handleFrame(frame)
        }
    }

    private func pumpServerNotifications() {
        guard serviceAdded,
              !serverNotifying,
              let central = subscribedCentral,
              let tx = txCharacteristic,
              !serverNotifyQueue.isEmpty else { return }
        serverNotifying = true
        let chunk = serverNotifyQueue.removeFirst()
        let queued = peripheralManager.updateValue(chunk, for: tx, onSubscribedCentrals: [central])
        if queued {
            DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(BleConstants.notifyPaceMs)) { [weak self] in
                self?.serverNotifying = false
                self?.pumpServerNotifications()
            }
        } else {
            serverNotifyQueue.insert(chunk, at: 0)
            serverNotifying = false
        }
    }

    // MARK: - GATT client (central role)

    private func isActiveCentral(_ peripheral: CBPeripheral) -> Bool {
        guard case .central(let active) = role else { return false }
        return active === peripheral || active.identifier == peripheral.identifier
    }

    private func handleClientChunk(_ data: Data) {
        guard case .central = role else { return }
        for frame in assembler.feed(data) {
            if roleIsNone { break }
            handleFrame(frame)
        }
    }

    private func pumpClientWrites() {
        guard !clientWriting,
              case .central(let peripheral) = role,
              let rx = clientRx,
              !clientWriteQueue.isEmpty else { return }
        clientWriting = true
        let chunk = clientWriteQueue[0]
        peripheral.writeValue(chunk, for: rx, type: .withResponse)
    }

    // MARK: - Framing / handshake / messages

    private func enqueueFrame(_ frame: Data) {
        let chunks = FrameProtocol.chunks(frame, chunkSize: BleConstants.chunkSize)
        switch role {
        case .central:
            clientWriteQueue.append(contentsOf: chunks)
            pumpClientWrites()
        case .peripheral:
            serverNotifyQueue.append(contentsOf: chunks)
            pumpServerNotifications()
        case .none:
            break
        }
    }

    private func allocateMessageId() -> Int {
        var candidate = nextMessageId & 0xFFFF
        var attempts = 0
        while (candidate == 0 || pendingMessages[candidate] != nil) && attempts < 0xFFFF {
            candidate = (candidate + 1) & 0xFFFF
            attempts += 1
        }
        nextMessageId = (candidate + 1) & 0xFFFF
        return candidate
    }

    private func startHelloTimeout() {
        startSessionTimeout(ms: BleConstants.helloTimeoutMs)
    }

    private func startSessionTimeout(ms: Int) {
        sessionTimeoutWork?.cancel()
        let work = DispatchWorkItem { [weak self] in
            guard let self else { return }
            if !self.roleIsNone && self.ui.chat == nil {
                self.failActiveSession(reason: "对方未响应，连接已关闭")
            }
        }
        sessionTimeoutWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(ms), execute: work)
    }

    private func sendHello() {
        guard let session = crypto else { return }
        let payload = HelloCodec.encode(profile: ui.profile, publicKey: session.publicKeyRaw)
        guard !payload.isEmpty else { return }
        let frame = Frame(type: FrameType.hello, messageId: allocateMessageId(), payload: payload)
        guard let encoded = try? FrameProtocol.encode(frame) else { return }
        enqueueFrame(encoded)
    }

    private func sendAck(_ messageId: Int) {
        let frame = Frame(type: FrameType.ack, messageId: messageId, payload: Data())
        guard let encoded = try? FrameProtocol.encode(frame) else { return }
        enqueueFrame(encoded)
    }

    private func sendByeFrame() {
        if roleIsNone { return }
        let frame = Frame(type: FrameType.bye, messageId: allocateMessageId(), payload: Data())
        guard let encoded = try? FrameProtocol.encode(frame) else { return }
        enqueueFrame(encoded)
    }

    private func handleFrame(_ frame: Frame) {
        if frame.type == FrameType.hello {
            handleHello(frame)
        } else if frame.type == FrameType.text {
            handleText(frame)
        } else if frame.type == FrameType.ack {
            handleAck(frame.messageId)
        } else if frame.type == FrameType.bye {
            failActiveSession(reason: "对方已结束聊天")
        }
    }

    private func handleHello(_ frame: Frame) {
        if ui.chat != nil {
            if case .peripheral = role { sendHello() }
            return
        }
        let session: Crypto.Session
        if let existing = crypto {
            session = existing
        } else {
            let created = Crypto.Session()
            crypto = created
            session = created
        }
        guard let hello = HelloCodec.decode(frame.payload) else { return }
        do {
            try session.deriveKey(peerPublicKeyRaw: hello.publicKey)
        } catch {
            failActiveSession(reason: "握手失败：对方公钥无效")
            return
        }
        sessionTimeoutWork?.cancel()
        sessionTimeoutWork = nil
        switch role {
        case .peripheral:
            sendHello()
        case .central:
            break
        case .none:
            return
        }
        openChat(peer: hello.profile)
    }

    private func openChat(peer: Profile) {
        let history = store.loadMessages(peerDeviceId: peer.deviceId)
        update { state in
            if var existing = state.chat {
                existing.peer = peer
                existing.link = .connected
                existing.disconnectReason = nil
                state.chat = existing
            } else {
                state.chat = ChatState(peer: peer, messages: history, link: .connected)
            }
            state.screen = .chat
            state.connectingPeerId = nil
            state.notice = nil
        }
    }

    private func handleAck(_ messageId: Int) {
        guard let pending = pendingMessages.removeValue(forKey: messageId) else { return }
        pending.ackWork?.cancel()
        updateMessageStatus(localId: pending.localId, status: .delivered)
    }

    private func handleText(_ frame: Frame) {
        guard let session = crypto, session.hasKey else { return }
        guard let chat = ui.chat, chat.link == .connected else { return }
        let aad = FrameProtocol.aad(type: FrameType.text, messageId: frame.messageId)
        guard let plaintext = try? session.decrypt(frame.payload, aad: aad) else { return }
        if recentIncomingIds.contains(frame.messageId) {
            sendAck(frame.messageId)
            return
        }
        recentIncomingIds.append(frame.messageId)
        if recentIncomingIds.count > BleConstants.maxRecentIds {
            recentIncomingIds.removeFirst(recentIncomingIds.count - BleConstants.maxRecentIds)
        }
        let text = String(decoding: plaintext, as: UTF8.self)
        appendMessage(
            ChatMessage(
                localId: UUID().uuidString.lowercased(),
                messageId: frame.messageId,
                direction: .incoming,
                text: text,
                timestamp: nowMs(),
                status: .delivered
            )
        )
        sendAck(frame.messageId)
    }

    private func appendMessage(_ message: ChatMessage) {
        guard var chat = ui.chat else { return }
        chat.messages.append(message)
        if chat.messages.count > BleConstants.maxHistory {
            chat.messages.removeFirst(chat.messages.count - BleConstants.maxHistory)
        }
        update { $0.chat = chat }
        persistCurrentChatMessages()
    }

    private func updateMessageStatus(localId: String, status: MessageStatus) {
        guard var chat = ui.chat else { return }
        var changed = false
        for index in chat.messages.indices
        where chat.messages[index].localId == localId && chat.messages[index].status != status {
            chat.messages[index].status = status
            changed = true
        }
        guard changed else { return }
        update { $0.chat = chat }
        persistCurrentChatMessages()
    }

    private func persistCurrentChatMessages() {
        guard let chat = ui.chat else { return }
        store.saveMessages(peerDeviceId: chat.peer.deviceId, messages: chat.messages)
    }

    private func scheduleAckTimeout(_ messageId: Int) {
        guard let pending = pendingMessages[messageId] else { return }
        pending.ackWork?.cancel()
        let work = DispatchWorkItem { [weak self] in
            guard let self, let current = self.pendingMessages[messageId] else { return }
            if current.attempts < BleConstants.ackMaxRetries {
                current.attempts += 1
                self.enqueueFrame(current.frame)
                self.scheduleAckTimeout(messageId)
            } else {
                self.pendingMessages.removeValue(forKey: messageId)
                self.updateMessageStatus(localId: current.localId, status: .failed)
            }
        }
        pending.ackWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(BleConstants.ackTimeoutMs), execute: work)
    }

    private func failActiveSession(reason: String) {
        let hadChat = ui.chat != nil
        endLocalSession()
        if hadChat {
            update { state in
                if var chat = state.chat {
                    chat.link = .disconnected
                    chat.disconnectReason = reason
                    for index in chat.messages.indices
                    where chat.messages[index].direction == .outgoing && chat.messages[index].status == .sending {
                        chat.messages[index].status = .failed
                    }
                    state.chat = chat
                    state.screen = .chat
                    state.notice = nil
                } else {
                    state.notice = reason
                }
            }
            persistCurrentChatMessages()
        } else {
            update { $0.notice = reason }
        }
        syncDiscovery()
    }

    private func resetTransportState() {
        sessionTimeoutWork?.cancel()
        sessionTimeoutWork = nil
        for pending in pendingMessages.values {
            pending.ackWork?.cancel()
        }
        pendingMessages.removeAll()
        byeWork?.cancel()
        byeWork = nil
        clientWriteQueue.removeAll()
        serverNotifyQueue.removeAll()
        clientWriting = false
        serverNotifying = false
        assembler.reset()
        crypto = nil
        nextMessageId = 1
        recentIncomingIds.removeAll()
        clientRx = nil
        clientTx = nil
    }

    private func endLocalSession() {
        let previousRole = role
        resetTransportState()
        role = .none
        subscribedCentral = nil
        clientPeripheralCleanup(previousRole)
        update { $0.connectingPeerId = nil }
    }

    private func clientPeripheralCleanup(_ previousRole: Role) {
        if case .central(let peripheral) = previousRole {
            peripheral.delegate = nil
            centralManager.cancelPeripheralConnection(peripheral)
        }
        centralPeripheral = nil
    }

    private func update(_ transform: (inout UiState) -> Void) {
        var state = ui
        transform(&state)
        ui = state
    }

    private func nowMs() -> TimeInterval {
        Date().timeIntervalSince1970 * 1000
    }
}

// MARK: - CBCentralManagerDelegate

extension AppModel: CBCentralManagerDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        refreshEnvironment()
    }

    func centralManager(
        _ central: CBCentralManager,
        didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any],
        rssi RSSI: NSNumber
    ) {
        handleScanResult(peripheral: peripheral, advertisementData: advertisementData, rssi: RSSI.intValue)
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        guard isActiveCentral(peripheral) else {
            central.cancelPeripheralConnection(peripheral)
            return
        }
        peripheral.delegate = self
        peripheral.discoverServices([BleConstants.serviceUUID])
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        guard isActiveCentral(peripheral) else { return }
        failActiveSession(reason: "无法发起连接")
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        guard isActiveCentral(peripheral) else { return }
        failActiveSession(reason: "对方已断开连接")
    }
}

// MARK: - CBPeripheralDelegate (central role)

extension AppModel: CBPeripheralDelegate {
    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        guard isActiveCentral(peripheral) else { return }
        if error != nil {
            failActiveSession(reason: "服务发现失败")
            return
        }
        guard let service = peripheral.services?.first(where: { $0.uuid == BleConstants.serviceUUID }) else {
            failActiveSession(reason: "对方不是兼容的 BleApp 设备")
            return
        }
        peripheral.discoverCharacteristics([BleConstants.rxUUID, BleConstants.txUUID], for: service)
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        guard isActiveCentral(peripheral) else { return }
        if error != nil {
            failActiveSession(reason: "服务发现失败")
            return
        }
        let characteristics = service.characteristics ?? []
        guard let rx = characteristics.first(where: { $0.uuid == BleConstants.rxUUID }),
              let tx = characteristics.first(where: { $0.uuid == BleConstants.txUUID }) else {
            failActiveSession(reason: "对方不是兼容的 BleApp 设备")
            return
        }
        clientRx = rx
        clientTx = tx
        peripheral.setNotifyValue(true, for: tx)
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        guard isActiveCentral(peripheral), characteristic.uuid == BleConstants.txUUID else { return }
        if error != nil {
            failActiveSession(reason: "无法启用消息通知")
            return
        }
        if characteristic.isNotifying {
            startHelloTimeout()
            sendHello()
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        guard isActiveCentral(peripheral) else { return }
        if error != nil {
            failActiveSession(reason: "消息发送失败")
            return
        }
        if !clientWriteQueue.isEmpty {
            clientWriteQueue.removeFirst()
        }
        clientWriting = false
        pumpClientWrites()
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        guard isActiveCentral(peripheral), characteristic.uuid == BleConstants.txUUID else { return }
        if error != nil {
            failActiveSession(reason: "接收消息失败")
            return
        }
        guard let data = characteristic.value, !data.isEmpty else { return }
        handleClientChunk(data)
    }
}

// MARK: - CBPeripheralManagerDelegate (peripheral role)

extension AppModel: CBPeripheralManagerDelegate {
    func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        if peripheral.state == .poweredOn {
            ensureGattService()
        } else {
            serviceAdded = false
        }
        refreshEnvironment()
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, didAdd service: CBService, error: Error?) {
        if error != nil {
            serviceAdded = false
        }
    }

    func peripheralManagerDidStartAdvertising(_ peripheral: CBPeripheralManager, error: Error?) {
        if let error = error {
            advertising = false
            update { state in
                state.advertising = false
                state.notice = "蓝牙广播启动失败：\(error.localizedDescription)"
            }
        }
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral, didSubscribeTo characteristic: CBCharacteristic) {
        guard characteristic.uuid == BleConstants.txUUID else { return }
        _ = acceptPeripheralCentral(central)
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral, didUnsubscribeFrom characteristic: CBCharacteristic) {
        guard characteristic.uuid == BleConstants.txUUID else { return }
        if case .peripheral(let active) = role, active.identifier == central.identifier {
            failActiveSession(reason: "对方已断开连接")
        }
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
        var validData: [Data] = []
        for request in requests {
            guard request.characteristic.uuid == BleConstants.rxUUID,
                  acceptPeripheralCentral(request.central) else {
                peripheral.respond(to: request, withResult: .requestNotSupported)
                continue
            }
            validData.append(request.value ?? Data())
            peripheral.respond(to: request, withResult: .success)
        }
        guard case .peripheral = role else { return }
        for data in validData {
            handleServerChunk(data)
            if roleIsNone { break }
        }
    }

    func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveRead request: CBATTRequest) {
        if request.characteristic.uuid == BleConstants.txUUID && request.offset == 0 {
            request.value = Data()
            peripheral.respond(to: request, withResult: .success)
        } else {
            peripheral.respond(to: request, withResult: .invalidOffset)
        }
    }

    func peripheralManagerIsReady(toUpdateSubscribers peripheral: CBPeripheralManager) {
        pumpServerNotifications()
    }
}
