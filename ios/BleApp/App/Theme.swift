import SwiftUI
import UIKit

enum AppTheme {
    static let primary = Color(light: 0xFF2563EB, dark: 0xFF93C5FD)
    static let onPrimary = Color(light: 0xFFFFFFFF, dark: 0xFF0B2A6B)
    static let primaryContainer = Color(light: 0xFFDBEAFE, dark: 0xFF1E40AF)
    static let onPrimaryContainer = Color(light: 0xFF1E3A8A, dark: 0xFFDBEAFE)
    static let secondaryContainer = Color(light: 0xFFCCFBF1, dark: 0xFF115E59)
    static let onSecondaryContainer = Color(light: 0xFF115E59, dark: 0xFFCCFBF1)
    static let background = Color(light: 0xFFF6F8FC, dark: 0xFF0B1220)
    static let surface = Color(light: 0xFFFFFFFF, dark: 0xFF111A2C)
    static let surfaceVariant = Color(light: 0xFFEEF2F7, dark: 0xFF1B2740)
    static let textPrimary = Color(light: 0xFF0F172A, dark: 0xFFE5EDF8)
    static let textSecondary = Color(light: 0xFF5B6B82, dark: 0xFFA9B7CC)
    static let outline = Color(light: 0xFFCBD5E1, dark: 0xFF334155)
    static let error = Color(light: 0xFFDC2626, dark: 0xFFFCA5A5)
    static let success = Color(light: 0xFF16A34A, dark: 0xFF4ADE80)
    static let warning = Color(light: 0xFFF59E0B, dark: 0xFFFBBF24)
    static let gradientStart = Color(hex: 0xFF2563EB)
    static let gradientEnd = Color(hex: 0xFF0D9488)
}

extension Color {
    init(hex: UInt32) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: 1
        )
    }

    init(light: UInt32, dark: UInt32) {
        self.init(uiColor: UIColor { traits in
            let hex = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(
                red: CGFloat((hex >> 16) & 0xFF) / 255,
                green: CGFloat((hex >> 8) & 0xFF) / 255,
                blue: CGFloat(hex & 0xFF) / 255,
                alpha: 1
            )
        })
    }
}

func ageLabel(_ age: Int, _ ageVisible: Bool) -> String {
    ageVisible ? "\(age)岁" : "年龄保密"
}

struct AvatarView: View {
    let avatarId: Int
    let size: CGFloat

    var body: some View {
        ZStack {
            Circle().fill(Color(hex: ProfileTags.avatarColor(avatarId)))
            Image(systemName: "person.fill")
                .font(.system(size: size * 0.5))
                .foregroundStyle(.white)
        }
        .frame(width: size, height: size)
        .accessibilityLabel("头像 \(avatarId + 1)")
    }
}

struct SelectChip: View {
    let title: String
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) {
                if selected {
                    Image(systemName: "checkmark").font(.system(size: 11, weight: .bold))
                }
                Text(title).font(.subheadline)
            }
            .foregroundStyle(selected ? AppTheme.onSecondaryContainer : AppTheme.textPrimary)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(selected ? AppTheme.secondaryContainer : Color.clear, in: Capsule())
            .overlay(Capsule().stroke(selected ? Color.clear : AppTheme.outline, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }
}

struct FlowLayout: Layout {
    var spacing: CGFloat = 6

    func makeCache(subviews: Subviews) -> () {
        ()
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        var contentWidth: CGFloat = 0
        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > maxWidth {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
            contentWidth = max(contentWidth, x - spacing)
        }
        let width = proposal.width ?? contentWidth
        return CGSize(width: width, height: y + rowHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let maxWidth = bounds.width
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > maxWidth {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            subview.place(
                at: CGPoint(x: bounds.minX + x, y: bounds.minY + y),
                anchor: .topLeading,
                proposal: ProposedViewSize(width: size.width, height: size.height)
            )
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }
}
