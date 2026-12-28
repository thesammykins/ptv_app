import SwiftUI

/// Asks before joining, because any web page can open the app with an invitation.
struct JoinSheet: View {
    let server: Server
    let invitation: Invitation
    let onJoin: () -> Void
    @State private var isJoining = false
    @State private var problem: String?
    @State private var height: CGFloat = 260
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                Text("Join \(invitation.host)?").font(.plex(.title2, .bold)).padding(.top, 32)
                Text("Whoever runs it can see which lines you look up and when you travel, so roughly where you go.").foregroundStyle(.secondary)
                if let problem { Text(problem).foregroundStyle(.red) }
                VStack(spacing: 4) {
                    Button(action: join) { Text(isJoining ? "Joining" : "Join").font(.plex(.headline, .semibold)).frame(maxWidth: .infinity, minHeight: 34) }.buttonStyle(.glassProminent).disabled(isJoining)
                    Button { dismiss() } label: { Text("Not now").fontWeight(.medium).frame(maxWidth: .infinity, minHeight: 44).contentShape(.rect) }.buttonStyle(.plain).foregroundStyle(.tint)
                }
                .buttonBorderShape(.capsule).padding(.top, 16)
            }
            .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 24).fixedSize(horizontal: false, vertical: true)
            .onGeometryChange(for: CGFloat.self, of: \.size.height) { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize).font(.plex(.body))
        .presentationDetents([.height(height)]).presentationDragIndicator(.visible)
    }

    private func join() {
        (isJoining, problem) = (true, nil)
        Task {
            switch await server.join(invitation, name: UIDevice.current.name) {
            case .joined:
                dismiss()
                onJoin()
            case .spent: problem = "That link has been used, or is too old"
            case .unreachable: problem = "Couldn’t reach it"
            }
            isJoining = false
        }
    }
}
