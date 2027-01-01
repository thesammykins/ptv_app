import SwiftUI
import WidgetKit

/// The rider's keys and places, and what the app has to work with.
struct SettingsSheet: View {
    let parts: Parts
    let opened: Opened
    let clock: Clock
    @Binding var invitation: Invitation?
    let onGo: (Place) -> Void
    let onLine: (FollowedLine) -> Void
    /// A line stays here after a tap on its bell, for whoever didn't mean it.
    @State private var followed: [FollowedLine]
    @State private var asksWhen = false
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    init(parts: Parts, opened: Opened, clock: Clock, invitation: Binding<Invitation?>, onGo: @escaping (Place) -> Void, onLine: @escaping (FollowedLine) -> Void) {
        (self.parts, self.opened, self.clock, self.onGo, self.onLine) = (parts, opened, clock, onGo, onLine)
        _invitation = invitation
        _followed = State(initialValue: parts.follows.lines)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    NavigationLink { ServerPage(parts: parts) { invitation = $0 } } label: { LabeledContent("Server", value: server) }
                    NavigationLink { LiveKeyPage(keys: parts.keys, feeds: parts.feeds) } label: { LabeledContent("Live times", value: parts.hasLiveTimes ? "On" : "Add key") }
                    NavigationLink { NoticesKeyPage(keys: parts.keys, feeds: parts.feeds) } label: { LabeledContent("Bus and V/Line notices", value: parts.hasNotices ? "On" : "Add key") }
                }
                if !followed.isEmpty {
                    Section {
                        if !parts.watcher.isAllowed { Button { openURL(URL(string: UIApplication.openNotificationSettingsURLString)!) } label: { LabeledContent("Alerts", value: "Not allowed") }.tint(.primary) }
                        Button { asksWhen = true } label: { LabeledContent("Travel times", value: "\(parts.follows.travel.names)\n\(parts.follows.travel.times(clock))") }.tint(.primary)
                        ForEach(followed, id: \.line.id) { line in
                            HStack {
                                Button {
                                    dismiss()
                                    onLine(line)
                                } label: { LineChip(line: line.line).frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect) }
                                FollowButton(watcher: parts.watcher, line: line.line, spot: line.spot).font(.title3)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                Section {
                    NavigationLink { SpeechPage(choice: parts.speech, voice: parts.voice) } label: { LabeledContent(spokenDirections, value: parts.speech.usual.detail.label) }
                    Toggle(isOn: Binding(get: { parts.stepFree }, set: {
                        parts.stepFree = $0
                        WidgetCenter.shared.reloadTimelines(ofKind: "trip")
                    })) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Step-free trips")
                            Text("Avoid stairs at stations and steps when getting on or off. Connie asks before showing trips if PTV hasn’t confirmed access.")
                                .font(.footnote).foregroundStyle(.secondary)
                        }
                    }
                }
                Section {
                    LabeledContent {
                        Text("Until \(dayAndMonth(opened.lastDay))")
                    } label: {
                        Text("Timetable")
                        Text("Last updated \(dayAndMonth(day(of: opened.builtAt)))")
                    }
                    Button { if parts.whereabouts.leave == .unasked { parts.whereabouts.ask() } else { openURL(URL(string: UIApplication.openSettingsURLString)!) } } label: {
                        LabeledContent("Location", value: parts.whereabouts.leave == .given ? "Allowed" : "Not allowed")
                    }
                    .tint(.primary)
                }
                if !parts.saved.places.isEmpty {
                    Section {
                        ForEach(parts.saved.places, id: \.place.key) { saved in
                            Button {
                                dismiss()
                                onGo(saved.place)
                            } label: { LabeledContent(saved.name, value: saved.detail) }
                                .tint(.primary)
                        }
                        .onDelete { $0.map { parts.saved.places[$0].place }.forEach(parts.saved.remove) }
                    }
                }
            }
            .barTitle("Settings")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done", image: .done) { dismiss() } } }
        }
        .sheet(isPresented: $asksWhen) { TravelSheet(follows: parts.follows) }
        .sheet(item: $invitation) { JoinSheet(server: parts.server, invitation: $0) {} }
        .task { await parts.server.check() }
    }

    private var server: String {
        switch parts.server.joined?.standing {
        case nil: "None"
        case .answers: parts.server.joined!.host
        case .silent: "Can’t reach it"
        case .removed: "Removed"
        }
    }
}

private struct LiveKeyPage: View {
    let keys: Keys
    let feeds: LiveFeeds

    var body: some View {
        KeyPage(title: "Live times", names: ["Your Open Data key"], portal: "https://opendata.transport.vic.gov.au/", refused: "That key didn’t work", isSaved: keys.live != nil, check: { await feeds.check($0[0]) }, onSave: { keys.live = $0?[0] })
    }
}

private struct NoticesKeyPage: View {
    let keys: Keys
    let feeds: LiveFeeds

    var body: some View {
        KeyPage(title: "Bus and V/Line notices", names: ["Your developer ID", "Your Timetable API key"], portal: "https://www.vic.gov.au/public-transport-timetable-api", refused: "That ID and key didn’t work", isSaved: keys.timetable != nil,
                check: { await feeds.check(TimetableKey(id: $0[0], secret: $0[1])) }, onSave: { keys.timetable = $0.map { TimetableKey(id: $0[0], secret: $0[1]) } })
    }
}

/// Takes one of the rider's own keys, and keeps it only if it works. A key that's here already can be removed.
private struct KeyPage: View {
    let title: String
    let names: [String]
    let portal: String
    let refused: String
    let isSaved: Bool
    let check: ([String]) async -> LiveFeeds.Check
    let onSave: ([String]?) -> Void
    @State private var typed: [String]
    @State private var isChecking = false
    @State private var problem: String?
    @Environment(\.dismiss) private var dismiss

    init(title: String, names: [String], portal: String, refused: String, isSaved: Bool, check: @escaping ([String]) async -> LiveFeeds.Check, onSave: @escaping ([String]?) -> Void) {
        (self.title, self.names, self.portal, self.refused, self.isSaved, self.check, self.onSave) = (title, names, portal, refused, isSaved, check, onSave)
        _typed = State(initialValue: names.map { _ in "" })
    }

    var body: some View {
        Form {
            if isSaved {
                Section { Text("Key saved") }
                Section {
                    Button("Remove key", role: .destructive) {
                        onSave(nil)
                        dismiss()
                    }
                }
            } else {
                Section {
                    ForEach(names.indices, id: \.self) { i in
                        Group { if i == names.count - 1 { SecureField(names[i], text: $typed[i]) } else { TextField(names[i], text: $typed[i]) } }.textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                } footer: { if let problem { Text(problem).foregroundStyle(.red) } }
                Section { Link("Get a free key", destination: URL(string: portal)!) }
            }
        }
        .barTitle(title)
        .toolbar { if !isSaved { ToolbarItem(placement: .confirmationAction) { Button(isChecking ? "Checking" : "Save", action: save).disabled(isChecking || words.contains("")) } } }
    }

    private var words: [String] { typed.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) } }

    private func save() {
        let words = words
        (isChecking, problem) = (true, nil)
        Task {
            switch await check(words) {
            case .works:
                onSave(words)
                dismiss()
            case .refused: problem = refused
            case .offline: problem = "Couldn’t reach Transport Victoria"
            }
            isChecking = false
        }
    }
}
