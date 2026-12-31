import SwiftUI

struct ProfileEditView: View {
    @EnvironmentObject private var model: AppModel
    @State private var draft: Profile

    init(initial: Profile) {
        _draft = State(initialValue: initial)
    }

    private var previewCode: String {
        ShortCodes.fromNickname(draft.nickname)
    }

    private let avatarColumns = Array(repeating: GridItem(.flexible(), spacing: 4), count: 8)

    var body: some View {
        VStack(spacing: 0) {
            topBar
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    sectionTitle("昵称")
                    nicknameField
                    sectionTitle("性别")
                    genderRow
                    ageCard
                    sectionTitle("预设头像")
                    avatarGrid
                    sectionTitle("意向标签")
                    FlowLayout(spacing: 8) {
                        ForEach(ProfileTags.intents) { option in
                            SelectChip(
                                title: option.label,
                                selected: draft.intentMask & option.mask != 0
                            ) {
                                draft.intentMask ^= option.mask
                            }
                        }
                    }
                    sectionTitle("兴趣标签")
                    FlowLayout(spacing: 8) {
                        ForEach(ProfileTags.interests) { option in
                            SelectChip(
                                title: option.label,
                                selected: draft.interestsMask & option.mask != 0
                            ) {
                                draft.interestsMask ^= option.mask
                            }
                        }
                    }
                    infoNote
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, 24)
            }
            .scrollDismissesKeyboard(.interactively)
        }
    }

    private var topBar: some View {
        HStack(spacing: 4) {
            Button {
                model.closeProfile()
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(AppTheme.textPrimary)
                    .frame(width: 38, height: 40)
            }
            .buttonStyle(.plain)
            Text("编辑名片")
                .font(.title3.weight(.semibold))
                .foregroundStyle(AppTheme.textPrimary)
            Spacer()
            Button("保存") {
                model.saveProfile(draft)
            }
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(AppTheme.primary)
            .padding(.vertical, 8)
        }
        .padding(.horizontal, 12)
        .padding(.top, 6)
        .padding(.bottom, 6)
    }

    private func sectionTitle(_ text: String) -> some View {
        Text(text)
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(AppTheme.textPrimary)
    }

    private var nicknameField: some View {
        VStack(alignment: .leading, spacing: 6) {
            TextField(
                "输入昵称",
                text: Binding(
                    get: { draft.nickname },
                    set: { draft.nickname = String($0.prefix(16)) }
                )
            )
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .foregroundStyle(AppTheme.textPrimary)
            .padding(.horizontal, 14)
            .padding(.vertical, 13)
            .background(AppTheme.surface, in: RoundedRectangle(cornerRadius: 14))
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(AppTheme.outline, lineWidth: 1))
            Text("蓝牙广播显示短码 #\(previewCode)，最多 16 个字")
                .font(.caption)
                .foregroundStyle(AppTheme.textSecondary)
                .padding(.horizontal, 4)
        }
    }

    private var genderRow: some View {
        FlowLayout(spacing: 8) {
            ForEach(Gender.allCases, id: \.rawValue) { gender in
                SelectChip(title: gender.label, selected: draft.gender == gender) {
                    draft.gender = gender
                }
            }
        }
    }

    private var ageCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("公开年龄")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(AppTheme.textPrimary)
                    Text("关闭后对方只能看到“年龄保密”")
                        .font(.caption)
                        .foregroundStyle(AppTheme.textSecondary)
                }
                Spacer()
                Toggle("", isOn: $draft.ageVisible)
                    .labelsHidden()
                    .tint(AppTheme.primary)
            }
            if draft.ageVisible {
                Text("\(draft.age) 岁")
                    .font(.headline)
                    .foregroundStyle(AppTheme.primary)
                Slider(
                    value: Binding(
                        get: { Double(draft.age) },
                        set: { draft.age = min(max(Int($0.rounded()), 18), 80) }
                    ),
                    in: 18...80,
                    step: 1
                )
                .tint(AppTheme.primary)
                HStack {
                    Text("18").font(.caption2).foregroundStyle(AppTheme.textSecondary)
                    Spacer()
                    Text("80").font(.caption2).foregroundStyle(AppTheme.textSecondary)
                }
            }
        }
        .padding(14)
        .background(AppTheme.surface, in: RoundedRectangle(cornerRadius: 18))
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(AppTheme.outline.opacity(0.3), lineWidth: 1))
    }

    private var avatarGrid: some View {
        LazyVGrid(columns: avatarColumns, spacing: 6) {
            ForEach(0..<ProfileTags.avatarCount, id: \.self) { avatarId in
                Button {
                    draft.avatarId = avatarId
                } label: {
                    ZStack {
                        AvatarView(avatarId: avatarId, size: 32)
                        if draft.avatarId == avatarId {
                            Circle()
                                .stroke(AppTheme.primary, lineWidth: 3)
                                .frame(width: 36, height: 36)
                        }
                    }
                    .frame(width: 36, height: 36)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private var infoNote: some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "info.circle.fill")
                .font(.system(size: 15))
                .foregroundStyle(AppTheme.onPrimaryContainer)
            Text("名片通过蓝牙广播公开给附近的人，不经过任何服务器。请只填写愿意展示的信息。")
                .font(.caption)
                .foregroundStyle(AppTheme.onPrimaryContainer)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.primaryContainer.opacity(0.55), in: RoundedRectangle(cornerRadius: 16))
    }
}
