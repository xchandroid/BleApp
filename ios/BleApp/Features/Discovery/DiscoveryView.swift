import SwiftUI

struct DiscoveryView: View {
    @EnvironmentObject private var model: AppModel

    private var filteredPeers: [NearbyPeer] {
        let filter = model.ui.filter
        return model.ui.nearby.filter { filter.matches($0) }
    }

    var body: some View {
        VStack(spacing: 0) {
            header
            ScrollView {
                LazyVStack(spacing: 12) {
                    MyProfileCard()
                    if model.ui.availability != .ready {
                        AvailabilityBanner(availability: model.ui.availability)
                    }
                    FilterRow()
                    if model.ui.availability == .ready {
                        statusLine
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    if filteredPeers.isEmpty {
                        EmptyDiscovery()
                    } else {
                        ForEach(filteredPeers) { peer in
                            PeerCard(
                                peer: peer,
                                connecting: model.ui.connectingPeerId == peer.id,
                                enabled: model.ui.connectingPeerId == nil && model.ui.availability == .ready
                            ) {
                                model.connectTo(peerId: peer.id)
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 4)
                .padding(.bottom, 24)
            }
        }
    }

    private var header: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 2) {
                Text("附近")
                    .font(.system(size: 30, weight: .bold))
                    .foregroundStyle(AppTheme.textPrimary)
                Text("蓝牙直连 · 无需联网")
                    .font(.caption)
                    .foregroundStyle(AppTheme.textSecondary)
            }
            Spacer()
            Button {
                model.openProfile()
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: "pencil").font(.system(size: 14, weight: .semibold))
                    Text("编辑名片").font(.subheadline.weight(.semibold))
                }
                .foregroundStyle(AppTheme.primary)
                .padding(.vertical, 8)
            }
            .disabled(model.ui.connectingPeerId != nil)
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 8)
    }

    private var statusLine: some View {
        HStack(spacing: 8) {
            Circle()
                .fill(model.ui.scanning ? AppTheme.success : AppTheme.outline)
                .frame(width: 8, height: 8)
            Text(statusText)
                .font(.caption.weight(.medium))
                .foregroundStyle(AppTheme.textSecondary)
        }
    }

    private var statusText: String {
        var text = model.ui.scanning ? "正在寻找附近的人" : "发现已暂停"
        if model.ui.scanning {
            text += model.ui.advertising ? " · 我的名片正在广播" : " · 我的名片已隐藏"
        }
        return text
    }
}

private struct MyProfileCard: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let profile = model.ui.profile
        let intents = ProfileTags.labels(for: profile.intentMask, options: ProfileTags.intents)
        let interests = ProfileTags.labels(for: profile.interestsMask, options: ProfileTags.interests)
        let shown = Array((intents + interests).prefix(4))
        let more = intents.count + interests.count - shown.count

        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .center, spacing: 14) {
                AvatarView(avatarId: profile.avatarId, size: 54)
                    .padding(2)
                    .overlay(Circle().stroke(Color.white.opacity(0.85), lineWidth: 2))
                VStack(alignment: .leading, spacing: 2) {
                    Text("我的名片")
                        .font(.caption)
                        .foregroundStyle(Color.white.opacity(0.78))
                    Text(profile.nickname)
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(.white)
                        .lineLimit(1)
                    Text("#\(profile.shortCode) · \(profile.gender.label) · \(ageLabel(profile.age, profile.ageVisible))")
                        .font(.caption)
                        .foregroundStyle(Color.white.opacity(0.88))
                }
                Spacer(minLength: 8)
                VStack(spacing: 4) {
                    Button {
                        model.setProfileVisible(!model.ui.profileVisible)
                    } label: {
                        ZStack(alignment: model.ui.profileVisible ? .trailing : .leading) {
                            Capsule()
                                .fill(model.ui.profileVisible ? Color.white : Color.white.opacity(0.28))
                                .frame(width: 50, height: 30)
                            Circle()
                                .fill(model.ui.profileVisible ? Color(hex: 0xFF2563EB) : Color.white)
                                .frame(width: 24, height: 24)
                                .padding(3)
                        }
                    }
                    .buttonStyle(.plain)
                    .disabled(model.ui.connectingPeerId != nil)
                    .animation(.easeInOut(duration: 0.15), value: model.ui.profileVisible)
                    Text(model.ui.profileVisible ? "附近可见" : "已隐藏")
                        .font(.caption2)
                        .foregroundStyle(.white)
                }
            }
            if !shown.isEmpty {
                FlowLayout(spacing: 6) {
                    ForEach(shown, id: \.self) { label in
                        Text(label)
                            .font(.caption2)
                            .foregroundStyle(.white)
                            .padding(.horizontal, 9)
                            .padding(.vertical, 3)
                            .background(Color.white.opacity(0.18), in: Capsule())
                    }
                    if more > 0 {
                        Text("+\(more)")
                            .font(.caption2)
                            .foregroundStyle(.white)
                            .padding(.horizontal, 9)
                            .padding(.vertical, 3)
                            .background(Color.white.opacity(0.18), in: Capsule())
                    }
                }
                .padding(.top, 12)
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            LinearGradient(
                colors: [AppTheme.gradientStart, AppTheme.gradientEnd],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            ),
            in: RoundedRectangle(cornerRadius: 24)
        )
    }
}

private struct AvailabilityBanner: View {
    @EnvironmentObject private var model: AppModel
    let availability: BleAvailability

    private struct BannerInfo {
        let title: String
        let message: String
        let button: String?
    }

    private var info: BannerInfo {
        switch availability {
        case .needsPermission:
            return BannerInfo(
                title: "需要蓝牙权限",
                message: "允许“蓝牙”权限后，才能发现附近的人并被对方发现。",
                button: "授予权限"
            )
        case .bluetoothOff:
            return BannerInfo(
                title: "蓝牙未开启",
                message: "请在控制中心或“设置”中开启蓝牙，应用会自动继续发现附近的人。",
                button: "重新检查"
            )
        case .unsupported:
            return BannerInfo(
                title: "设备不支持",
                message: "当前设备不支持低功耗蓝牙（BLE），无法使用 BleApp。",
                button: nil
            )
        case .checking:
            return BannerInfo(
                title: "正在检查蓝牙…",
                message: "正在确认蓝牙与权限状态。",
                button: nil
            )
        case .ready:
            return BannerInfo(title: "", message: "", button: nil)
        }
    }

    var body: some View {
        let banner = info
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                ZStack {
                    Circle().fill(AppTheme.primaryContainer).frame(width: 34, height: 34)
                    Image(systemName: "info.circle.fill")
                        .font(.system(size: 18))
                        .foregroundStyle(AppTheme.onPrimaryContainer)
                }
                Text(banner.title)
                    .font(.headline)
                    .foregroundStyle(AppTheme.textPrimary)
            }
            Text(banner.message)
                .font(.subheadline)
                .foregroundStyle(AppTheme.textSecondary)
            if let label = banner.button {
                Button(label) {
                    if availability == .needsPermission {
                        model.requestBluetoothAccess()
                    } else {
                        model.refreshEnvironment()
                    }
                }
                .buttonStyle(.borderedProminent)
                .tint(AppTheme.primary)
                .clipShape(RoundedRectangle(cornerRadius: 12))
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.surface, in: RoundedRectangle(cornerRadius: 20))
        .overlay(RoundedRectangle(cornerRadius: 20).stroke(AppTheme.outline.opacity(0.3), lineWidth: 1))
    }
}

private struct FilterRow: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    SelectChip(title: "全部", selected: model.ui.filter.gender == nil) {
                        var filter = model.ui.filter
                        filter.gender = nil
                        model.updateFilter(filter)
                    }
                    ForEach(Gender.allCases, id: \.rawValue) { gender in
                        let selected = model.ui.filter.gender == gender
                        SelectChip(title: gender.label, selected: selected) {
                            var filter = model.ui.filter
                            filter.gender = selected ? nil : gender
                            model.updateFilter(filter)
                        }
                    }
                }
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    SelectChip(title: "只看公开年龄", selected: model.ui.filter.onlyWithAge) {
                        var filter = model.ui.filter
                        filter.onlyWithAge.toggle()
                        model.updateFilter(filter)
                    }
                }
            }
        }
    }
}

private struct EmptyDiscovery: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let searching = model.ui.availability == .ready && model.ui.scanning
        VStack(spacing: 0) {
            ZStack {
                Circle().fill(AppTheme.primaryContainer).frame(width: 76, height: 76)
                if searching {
                    ProgressView()
                        .tint(AppTheme.primary)
                        .scaleEffect(1.25)
                } else {
                    Image(systemName: "person.fill")
                        .font(.system(size: 36))
                        .foregroundStyle(AppTheme.onPrimaryContainer)
                }
            }
            Text(searching ? "正在寻找附近的人…" : "还没有发现附近的人")
                .font(.headline)
                .foregroundStyle(AppTheme.textPrimary)
                .padding(.top, 16)
            Text("让对方打开 BleApp 并停留在发现页\n双方都需开启蓝牙，发现距离通常为几米到十几米")
                .font(.subheadline)
                .foregroundStyle(AppTheme.textSecondary)
                .multilineTextAlignment(.center)
                .padding(.top, 6)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 36)
        .padding(.bottom, 24)
    }
}

private struct SignalBadge: View {
    let rssi: Int

    private static let barHeights: [CGFloat] = [5, 8, 11]

    private var activeBars: Int {
        if rssi >= -62 { return 3 }
        if rssi >= -76 { return 2 }
        return 1
    }

    private var label: String {
        switch activeBars {
        case 3: return "很强"
        case 2: return "良好"
        default: return "较弱"
        }
    }

    var body: some View {
        VStack(alignment: .trailing, spacing: 2) {
            HStack(alignment: .bottom, spacing: 2) {
                ForEach(0..<3, id: \.self) { index in
                    RoundedRectangle(cornerRadius: 2)
                        .fill(index < activeBars ? AppTheme.primary : AppTheme.outline.opacity(0.5))
                        .frame(width: 4, height: Self.barHeights[index])
                }
            }
            .frame(height: 11, alignment: .bottom)
            Text(label)
                .font(.caption2)
                .foregroundStyle(AppTheme.textSecondary)
        }
    }
}

private func genderTagColors(_ gender: Gender) -> (background: Color, foreground: Color) {
    switch gender {
    case .male: return (Color(hex: 0xFFDBEAFE), Color(hex: 0xFF1D4ED8))
    case .female: return (Color(hex: 0xFFFCE7F3), Color(hex: 0xFFBE185D))
    case .other: return (Color(hex: 0xFFEDE9FE), Color(hex: 0xFF6D28D9))
    case .secret: return (Color(hex: 0xFFE5E7EB), Color(hex: 0xFF374151))
    }
}

private struct PeerCard: View {
    let peer: NearbyPeer
    let connecting: Bool
    let enabled: Bool
    let onConnect: () -> Void

    var body: some View {
        let advertised = peer.advertised
        let intents = ProfileTags.labels(for: advertised.intentMask, options: ProfileTags.intents)
        let interests = ProfileTags.labels(for: advertised.interestsMask, options: ProfileTags.interests)
        let shownIntents = Array(intents.prefix(3))
        let shownInterests = Array(interests.prefix(3))
        let more = (intents.count - shownIntents.count) + (interests.count - shownInterests.count)
        let colors = genderTagColors(advertised.gender)

        Button(action: onConnect) {
            HStack(alignment: .center, spacing: 12) {
                ZStack {
                    AvatarView(avatarId: advertised.avatarId, size: 54)
                    if connecting {
                        Circle()
                            .stroke(AppTheme.primary.opacity(0.25), lineWidth: 2)
                            .frame(width: 62, height: 62)
                        ProgressView().tint(AppTheme.primary)
                    }
                }
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 8) {
                        Text("#\(advertised.shortCode)")
                            .font(.headline)
                            .foregroundStyle(AppTheme.textPrimary)
                        Text(advertised.gender.label)
                            .font(.caption2)
                            .foregroundStyle(colors.foreground)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(colors.background, in: Capsule())
                    }
                    Text(ageLabel(advertised.age, advertised.ageVisible))
                        .font(.subheadline)
                        .foregroundStyle(AppTheme.textSecondary)
                    if !shownIntents.isEmpty || !shownInterests.isEmpty {
                        FlowLayout(spacing: 6) {
                            ForEach(shownIntents, id: \.self) { label in
                                Text(label)
                                    .font(.caption2)
                                    .foregroundStyle(AppTheme.onPrimaryContainer)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(AppTheme.primaryContainer, in: Capsule())
                            }
                            ForEach(shownInterests, id: \.self) { label in
                                Text(label)
                                    .font(.caption2)
                                    .foregroundStyle(AppTheme.textSecondary)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(AppTheme.surfaceVariant, in: Capsule())
                            }
                            if more > 0 {
                                Text("+\(more)")
                                    .font(.caption2)
                                    .foregroundStyle(AppTheme.textSecondary)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(AppTheme.surfaceVariant, in: Capsule())
                            }
                        }
                        .padding(.top, 6)
                    }
                }
                Spacer(minLength: 4)
                VStack(alignment: .trailing, spacing: 8) {
                    SignalBadge(rssi: peer.rssi)
                    Text(connecting ? "连接中…" : "连接")
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(AppTheme.primary)
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AppTheme.surface, in: RoundedRectangle(cornerRadius: 20))
            .overlay(RoundedRectangle(cornerRadius: 20).stroke(AppTheme.outline.opacity(0.25), lineWidth: 1))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }
}
