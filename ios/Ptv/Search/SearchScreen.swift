import MapKit
import SwiftUI

/// Finds where a trip starts, or where the rider's home or work is.
struct SearchScreen: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    let search: Search
    @State private var typed = ""
    @State private var isTyping = true

    var body: some View {
        PlaceList(parts: parts, planner: planner, search: search, not: search == .from ? screens.journey?.to : nil, typed: typed, onPick: pick)
            .safeAreaBar(edge: .top) {
                HStack(spacing: 10) {
                    Button("Back", systemImage: "chevron.left") { screens.path.removeLast() }.labelStyle(.iconOnly).fontWeight(.semibold).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
                    PlaceField(question: search.question, typed: $typed, isTyping: $isTyping)
                }
                .staysCompact().padding(.horizontal, 16).padding(.top, 18).padding(.bottom, 4)
            }
            .toolbarVisibility(.hidden, for: .navigationBar)
    }

    private func pick(_ place: Place?) {
        switch search {
        case .to, .save:
            guard let place else { return }
            if case .save(let tag) = search { parts.saved.save(place, as: tag) }
            screens.go(to: place)
        case .from:
            screens.journey?.from = place
            screens.path.removeLast()
        }
    }
}

/// Where the rider types what they're looking for.
struct PlaceField: View {
    let question: String
    @Binding var typed: String
    @Binding var isTyping: Bool
    /// Only brings the keyboard up. In a bar over a list, iOS 26 never says here that it is, so the field itself does.
    @FocusState private var hasKeyboard: Bool

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(.secondary).accessibilityHidden(true)
            TextField(question, text: $typed, onEditingChanged: { isTyping = $0 }).focused($hasKeyboard).accessibilityLabel(question).autocorrectionDisabled().textInputAutocapitalization(.words).submitLabel(.search)
            if !typed.isEmpty { Button("Clear", systemImage: "xmark.circle.fill") { typed = "" }.labelStyle(.iconOnly).buttonStyle(.plain).foregroundStyle(.secondary) }
        }
        .padding(.horizontal, 14).frame(maxWidth: .infinity, minHeight: 46).background(.fill.tertiary, in: .capsule)
        .onChange(of: isTyping, initial: true) {
            hasKeyboard = isTyping
            // iOS 26 leaves up what it never knew was there.
            if !isTyping { UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil) }
        }
    }
}

/// The places that fit what the rider typed. Saved places and the last few come first.
struct PlaceList: View {
    let parts: Parts
    let planner: Planner
    let search: Search
    /// Where they're going already, which is no place to start from.
    var not: Place?
    let typed: String
    /// Nil is where the rider is.
    let onPick: (Place?) -> Void
    /// The stops that fit what the rider typed, and what that was.
    @State private var stops: (text: String, places: [Place])?
    @State private var addresses = Addresses()
    /// The address that the rider picked, until Apple's maps say where it is.
    @State private var picked: MKLocalSearchCompletion?
    @State private var isLost = false
    @ScaledMetric(relativeTo: .body) private var symbol = 24

    private struct Row: Identifiable {
        let id: String
        let symbol: String
        let name: String
        let detail: String
        /// Nil is where the rider is, unless Apple's maps found it.
        let place: Place?
        var address: MKLocalSearchCompletion?
    }

    private var text: String { typed.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        let rows = rows
        List {
            if let why = isLost ? "That address can’t be looked up now" : rows.isEmpty ? nothing : nil { Text(why).foregroundStyle(.secondary).padding(.vertical, 12).plainRow() }
            ForEach(rows) { row in
                Button { if let address = row.address { (picked, isLost) = (address, false) } else { pick(row.place) } } label: {
                    HStack(spacing: 14) {
                        Image(systemName: row.symbol).foregroundStyle(.secondary).frame(width: symbol).accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(row.name)
                            if !row.detail.isEmpty { Text(row.detail).font(.subheadline).foregroundStyle(.secondary) }
                        }
                        .multilineTextAlignment(.leading)
                        Spacer(minLength: 0)
                    }
                    .frame(minHeight: 40).contentShape(.rect)
                }
                .tint(.primary).plainRow()
            }
        }
        .listStyle(.plain).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .task(id: text) { await look() }
        // Going back in the meantime ends this.
        .task(id: picked) {
            guard let address = picked else { return }
            let place = await address.place()
            if Task.isCancelled { return }
            if let place { pick(place) } else { (picked, isLost) = (nil, true) }
        }
    }

    private var rows: [Row] {
        let saved = parts.saved.places.filter { !$0.place.isSame(not) && (text.isEmpty || "\($0.name) \($0.detail)".fits(text)) }
        var all = text.isEmpty && search == .from ? [Row(id: "here", symbol: "location", name: "Your location", detail: "", place: nil)] : []
        all += saved.map { Row(id: "saved \($0.place.key)", symbol: $0.tag?.symbol ?? "star", name: $0.name, detail: $0.detail, place: $0.place) }
        if text.isEmpty {
            all += parts.saved.recent.filter { !$0.isSame(not) && parts.saved.find($0) == nil }.map { Row(id: $0.key, symbol: "clock", name: stopName($0.name), detail: $0.suburb, place: $0) }
        } else if let stops, !stops.places.isEmpty {
            all += stops.places.filter { place in !saved.contains { $0.place.isSame(place) } }.map { Row(id: $0.key, symbol: $0.railway ? "tram" : "signpost.right", name: stopName($0.name), detail: $0.suburb, place: $0) }
        } else if let said = addresses.said {
            // The last addresses stay for as long as they fit.
            all += (said.found ?? []).filter { said.text == text || "\($0.title) \($0.detail)".fits(text) }.map { Row(id: "\($0.title), \($0.subtitle)", symbol: "mappin.and.ellipse", name: $0.title, detail: $0.detail, place: nil, address: $0) }
        }
        return all
    }

    /// Why there's nothing to pick, once that's sure.
    private var nothing: String? {
        guard !text.isEmpty, let stops, stops.text == text, stops.places.isEmpty, let said = addresses.said, said.text == text else { return nil }
        return said.found == nil ? "No stop has that name, and addresses can’t be looked up now" : "No stop or address has that name"
    }

    /// Text that no stop matches goes to Apple's maps once the rider pauses, and nothing else that they type leaves the phone.
    private func look() async {
        let text = text
        isLost = false
        if text.isEmpty { return stops = nil }
        guard let found = try? await parts.timetables.ask(planner, { try await $0.find(text, here: parts.whereabouts.here) }).places, !Task.isCancelled else { return }
        stops = (text, found)
        if found.isEmpty, (try? await Task.sleep(for: .milliseconds(400))) != nil { addresses.look(for: text) }
    }

    private func pick(_ place: Place?) {
        if let place { parts.saved.went(to: place) }
        onPick(place)
    }
}

private extension String {
    /// Whether each word that the rider typed starts one of these.
    func fits(_ typed: String) -> Bool {
        let split = { (text: String) in text.lowercased().split { !$0.isLetter && !$0.isNumber } }, words = split(self)
        return split(typed).allSatisfy { start in words.contains { $0.hasPrefix(start) } }
    }
}
