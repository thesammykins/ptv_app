import SwiftUI

/// Joins a server with the link that it gave, or shows the one that this phone has joined.
struct ServerPage: View {
    let parts: Parts
    let onJoin: (Invitation) -> Void
    /// What the page shows, which stays as it was on its way out.
    @State private var shown: Joined?

    init(parts: Parts, onJoin: @escaping (Invitation) -> Void) {
        (self.parts, self.onJoin) = (parts, onJoin)
        _shown = State(initialValue: parts.server.joined)
    }

    var body: some View {
        Group { if let shown { Member(parts: parts, joined: shown) } else { LinkField(onJoin: onJoin) } }
            .onChange(of: parts.server.joined) { if let now = $1 { shown = now } }
    }
}

private struct LinkField: View {
    let onJoin: (Invitation) -> Void
    @State private var typed = ""
    @State private var isWrong = false

    var body: some View {
        Form {
            Section { TextField("Link from the server", text: $typed).textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL).onSubmit(join) } footer: { if isWrong { Text("That isn’t a link from a server").foregroundStyle(.red) } }
        }
        .barTitle("Server")
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Join", action: join).disabled(typed.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty) } }
        .onChange(of: typed) { isWrong = false }
    }

    private func join() { if let invitation = Invitation(typed) { onJoin(invitation) } else { isWrong = true } }
}

private struct Member: View {
    let parts: Parts
    let joined: Joined
    @State private var isAdding = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Form {
            if let trouble { Section { Text(trouble) } }
            if joined.standing != .removed {
                Section {
                    if joined.alerts { NavigationLink { AlertsPage(push: parts.push) } label: { LabeledContent("Alerts", value: alerts) } }
                    Button("Add a phone") { isAdding = true }
                }
            }
            Section {
                Button("Leave server", role: .destructive) {
                    Task { await parts.server.leave() }
                    dismiss()
                }
            }
        }
        .barTitle(joined.host)
        .task { await parts.server.check() }
        // The first alert can take a few seconds.
        .task {
            while !Task.isCancelled {
                parts.push.check()
                try? await Task.sleep(for: .seconds(1))
            }
        }
        .sheet(isPresented: $isAdding) { AddPhone(server: parts.server) }
    }

    private var alerts: String { parts.follows.lines.isEmpty ? "" : parts.push.reader == .ntfy && !parts.push.isRefused ? "In ntfy" : parts.push.isOn ? "Within a minute" : "When iOS allows" }

    private var trouble: String? {
        let instead = parts.keys.live == nil ? "Times are from the timetable." : "Your own key is giving live times."
        switch joined.standing {
        case .answers: return nil
        case .silent: return "Can’t reach it. \(instead)"
        case .removed: return "This phone was removed. \(instead)"
        }
    }
}

/// Picks where the rider reads alerts that come from the server.
private struct AlertsPage: View {
    @Bindable var push: Push

    var body: some View {
        Form {
            Section {
                Picker("Read them in", selection: $push.reader) {
                    Text("This app").tag(Push.Reader.app)
                    Text("ntfy").tag(Push.Reader.ntfy)
                }
                .pickerStyle(.inline).labelsHidden()
            }
            if push.isRefused {
                Section { Text("This server is too old for ntfy") }
            } else if push.reader == .ntfy {
                Section {
                    Button { UIPasteboard.general.string = push.topic } label: { LabeledContent { Text("Copy") } label: { Text(push.topic).foregroundStyle(Color.primary) } }
                    Link("Get ntfy", destination: URL(string: "https://apps.apple.com/app/id1625396347")!)
                } header: { Text("Add this topic in ntfy") } footer: { Text("ntfy can read these alerts, and so can anyone who knows the topic") }
            }
        }
        .barTitle("Alerts")
    }
}

/// Shows a code that lets one more phone join, and a new one when that runs out.
private struct AddPhone: View {
    let server: Server
    @State private var invited: Invited?
    @State private var hasFailed = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 24) {
                    // A code has to be dark on light for some phones to read it, with room for 4 squares around it.
                    RoundedRectangle(cornerRadius: 20).fill(invited == nil ? AnyShapeStyle(.fill.tertiary) : AnyShapeStyle(.white)).frame(width: 240, height: 240)
                        .overlay { if let invited { Code(squares: invited.qr) } }
                        .opacity(hasFailed ? 0 : 1)
                    if let link = invited.flatMap({ URL(string: $0.link) }) { ShareLink("Send a link", item: link).labelStyle(.titleOnly).fontWeight(.medium).buttonStyle(.glass).controlSize(.large) }
                }
                .frame(maxWidth: .infinity).padding(.vertical, 16)
            }
            .scrollBounceBehavior(.basedOnSize).barTitle(hasFailed ? "Can’t reach the server" : "Scan with the other phone")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done", image: .done) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .task {
            while !Task.isCancelled {
                invited = await server.invite()
                hasFailed = invited == nil
                try? await Task.sleep(for: .seconds(invited?.seconds ?? 5))
            }
        }
    }
}

private struct Code: View {
    let squares: String

    var body: some View {
        Canvas { context, size in
            let side = Int(Double(squares.utf8.count).squareRoot()), scale = context.environment.displayScale
            // Squares of whole pixels have no gaps between them.
            let step = (size.width * scale / Double(side + 8)).rounded(.down) / scale, from = ((size.width - step * Double(side)) / 2 * scale).rounded(.down) / scale
            for (i, square) in squares.utf8.enumerated() where square == UInt8(ascii: "1") { context.fill(Path(CGRect(x: from + Double(i % side) * step, y: from + Double(i / side) * step, width: step, height: step)), with: .color(.black)) }
        }
        .accessibilityElement().accessibilityLabel("QR code").accessibilityAddTraits(.isImage)
    }
}
