import SwiftUI

struct ChatView: View {
    @EnvironmentObject private var model: AppModel
    @State private var input = ""

    var body: some View {
        if let chat = model.ui.chat {
            VStack(spacing: 0) {
                topBar(chat: chat)
                if chat.messages.isEmpty {
                    emptyState(chat: chat)
                } else {
                    messageList(chat: chat)
                }
                bottomBar(connected: chat.link == .connected)
            }
            .background(AppTheme.background.ignoresSafeArea())
            .onChange(of: input) { _, newValue in
                if newValue.count > BleConstants.maxTextChars {
                    input = String(newValue.prefix(BleConstants.maxTextChars))
                }
            }
        }
    }

    private func topBar(chat: ChatState) -> some View {
        let peerSummary = "\(chat.peer.gender.label) · \(ageLabel(chat.peer.age, chat.peer.ageVisible))"
        let statusText: String
        let statusColor: Color
        switch chat.link {
        case .connected:
            statusText = "\(peerSummary) · 端到端加密"
            statusColor = AppTheme.success
        case .handshaking:
            statusText = "正在建立加密通道…"
            statusColor = AppTheme.warning
        case .connecting:
            statusText = "正在连接…"
            statusColor = AppTheme.warning
        case .disconnected:
            statusText = chat.disconnectReason ?? "连接已断开"
            statusColor = AppTheme.error
        }
        return HStack(spacing: 8) {
            Button {
                model.leaveChat()
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(AppTheme.textPrimary)
                    .frame(width: 36, height: 40)
            }
            .buttonStyle(.plain)
            AvatarView(avatarId: chat.peer.avatarId, size: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(chat.peer.nickname)
                    .font(.headline)
                    .foregroundStyle(AppTheme.textPrimary)
                    .lineLimit(1)
                HStack(spacing: 5) {
                    Circle().fill(statusColor).frame(width: 7, height: 7)
                    Text(statusText)
                        .font(.caption2)
                        .foregroundStyle(AppTheme.textSecondary)
                        .lineLimit(1)
                }
            }
            Spacer(minLength: 8)
        }
        .padding(.horizontal, 12)
        .padding(.top, 6)
        .padding(.bottom, 8)
    }

    private func emptyState(chat: ChatState) -> some View {
        VStack(spacing: 0) {
            Spacer()
            AvatarView(avatarId: chat.peer.avatarId, size: 76)
            Text("已与 #\(chat.peer.shortCode) 建立连接")
                .font(.headline)
                .foregroundStyle(AppTheme.textPrimary)
                .padding(.top, 16)
            Text("消息通过蓝牙直接发送，并使用端到端加密，不经过服务器。")
                .font(.subheadline)
                .foregroundStyle(AppTheme.textSecondary)
                .multilineTextAlignment(.center)
                .padding(.top, 6)
                .padding(.horizontal, 32)
            Spacer()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func messageList(chat: ChatState) -> some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 10) {
                    ForEach(chat.messages) { message in
                        MessageBubble(message: message).id(message.localId)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
            .onAppear {
                let last = chat.messages.last?.localId
                DispatchQueue.main.async {
                    if let last {
                        proxy.scrollTo(last, anchor: .bottom)
                    }
                }
            }
            .onChange(of: chat.messages.count) { _, _ in
                guard let last = chat.messages.last?.localId else { return }
                withAnimation(.easeOut(duration: 0.2)) {
                    proxy.scrollTo(last, anchor: .bottom)
                }
            }
        }
    }

    private func bottomBar(connected: Bool) -> some View {
        VStack(spacing: 0) {
            Divider().overlay(AppTheme.outline.opacity(0.4))
            if connected {
                HStack(alignment: .bottom, spacing: 8) {
                    TextField("输入消息…", text: $input, axis: .vertical)
                        .lineLimit(1...4)
                        .font(.body)
                        .foregroundStyle(AppTheme.textPrimary)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(AppTheme.surface, in: RoundedRectangle(cornerRadius: 22))
                        .overlay(RoundedRectangle(cornerRadius: 22).stroke(AppTheme.outline, lineWidth: 1))
                    Button {
                        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
                        if !text.isEmpty {
                            model.sendText(text)
                            input = ""
                        }
                    } label: {
                        Image(systemName: "arrow.up")
                            .font(.system(size: 17, weight: .bold))
                            .foregroundStyle(AppTheme.onPrimary)
                            .frame(width: 46, height: 46)
                            .background(
                                AppTheme.primary.opacity(
                                    input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? 0.4 : 1
                                ),
                                in: Circle()
                            )
                    }
                    .disabled(input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(AppTheme.surface)
            } else {
                HStack(spacing: 8) {
                    Text("连接已断开，无法继续发送")
                        .font(.subheadline)
                        .foregroundStyle(AppTheme.textSecondary)
                    Spacer()
                    Button("返回发现") {
                        model.leaveChat()
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(AppTheme.primary)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .background(AppTheme.surface)
            }
        }
    }
}

private struct MessageBubble: View {
    let message: ChatMessage

    var body: some View {
        let outgoing = message.direction == .outgoing
        let bubbleColor = outgoing ? AppTheme.primary : AppTheme.surface
        let textColor = outgoing ? AppTheme.onPrimary : AppTheme.textPrimary
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: 18,
            bottomLeadingRadius: outgoing ? 18 : 4,
            bottomTrailingRadius: outgoing ? 4 : 18,
            topTrailingRadius: 18
        )
        VStack(alignment: outgoing ? .trailing : .leading, spacing: 3) {
            Text(message.text)
                .font(.body)
                .foregroundStyle(textColor)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 14)
                .padding(.vertical, 9)
                .background(shape.fill(bubbleColor))
                .overlay(
                    shape.stroke(
                        outgoing ? Color.clear : AppTheme.outline.opacity(0.3),
                        lineWidth: 1
                    )
                )
                .frame(maxWidth: 292, alignment: outgoing ? .trailing : .leading)
            HStack(spacing: 6) {
                Text(formatChatTime(message.timestamp))
                    .font(.caption2)
                    .foregroundStyle(AppTheme.textSecondary)
                if outgoing {
                    if message.status == .sending {
                        Text("发送中…")
                            .font(.caption2)
                            .foregroundStyle(AppTheme.textSecondary)
                    } else if message.status == .delivered {
                        Text("已送达")
                            .font(.caption2)
                            .foregroundStyle(AppTheme.success)
                    } else if message.status == .failed {
                        Text("发送失败")
                            .font(.caption2)
                            .foregroundStyle(AppTheme.error)
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: outgoing ? .trailing : .leading)
    }
}

private let chatTimeFormatter: DateFormatter = {
    let formatter = DateFormatter()
    formatter.dateFormat = "HH:mm"
    return formatter
}()

private func formatChatTime(_ timestampMs: TimeInterval) -> String {
    chatTimeFormatter.string(from: Date(timeIntervalSince1970: timestampMs / 1000))
}
