import SwiftUI

struct RootView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        ZStack {
            AppTheme.background.ignoresSafeArea()
            switch model.ui.screen {
            case .discovery:
                DiscoveryView()
            case .profile:
                ProfileEditView(initial: model.ui.profile)
            case .chat:
                ChatView()
            }
        }
        .overlay(alignment: .bottom) {
            if let notice = model.ui.notice {
                Text(notice)
                    .font(.subheadline)
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(Color.black.opacity(0.82), in: Capsule())
                    .padding(.horizontal, 24)
                    .padding(.bottom, 28)
                    .onTapGesture { model.clearNotice() }
            }
        }
        .animation(.easeInOut(duration: 0.2), value: model.ui.notice)
        .onAppear {
            model.refreshEnvironment()
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                model.setForeground(true)
                model.refreshEnvironment()
            } else {
                model.setForeground(false)
            }
        }
        .onChange(of: model.ui.notice) { _, newValue in
            guard let notice = newValue else { return }
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.8) {
                if model.ui.notice == notice {
                    model.clearNotice()
                }
            }
        }
    }
}
