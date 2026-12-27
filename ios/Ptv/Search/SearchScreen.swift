import MapKit
import SwiftUI

/// Finds a place to go to or from. Saved places and the last few come first.
struct SearchScreen: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    let search: Search
    /// The stops that fit what the rider typed, and what that was.
    @State private var stops: (text: String, places: [Place])?
    @State private var addresses = Addresses()
    @State private var isLost = false

    private struct Row: Identifiable {
        let id: String
        let symbol: String
        let name: String
        let detail: String
        /// Nil is where the rider is, unless Apple's maps found it.
        let place: Place?
        var address: MKLocalSearchCompletion?
    }

    private var text: String { screens.typed.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        let rows = rows
        ScrollView {
            VStack(spacing: 0) {
                if let why = isLost ? "That address can’t be looked up now" : rows.isEmpty ? nothing : nil { Text(why).font(.subheadline).foregroundStyle(.secondary).padding(24).frame(maxWidth: .infinity, alignment: .leading) }
                VStack(spacing: 0) {
                    ForEach(rows) { row in
                        Button { pick(row) } label: {
                            HStack(spacing: 14) {
                                Image(systemName: row.symbol).foregroundStyle(.secondary).frame(width: 24).accessibilityHidden(true)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(row.name)
                                    if !row.detail.isEmpty { Text(row.detail).font(.footnote).foregroundStyle(.secondary) }
                                }
                                .multilineTextAlignment(.leading)
                                Spacer(minLength: 0)
                            }
                            .padding(.horizontal, 16).padding(.vertical, 10).frame(minHeight: 56).contentShape(.rect)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .background(Color.item, in: .rect(cornerRadius: corner))
            }
            .padding(.horizontal, 16).padding(.bottom, 12)
        }
        .scrollIndicators(.hidden).scrollDismissesKeyboard(.interactively)
        .task(id: text) { await look() }
    }

    private var rows: [Row] {
        let to = search.trips?.to
        let saved = parts.saved.places.filter { !$0.place.isSame(to) && (text.isEmpty || "\($0.name) \($0.detail)".fits(text)) }
        var all = text.isEmpty && to != nil ? [Row(id: "here", symbol: "location", name: "Your location", detail: "", place: nil)] : []
        all += saved.map { Row(id: "saved \($0.place.key)", symbol: $0.tag?.symbol ?? "star", name: $0.name, detail: $0.detail, place: $0.place) }
        if text.isEmpty {
            all += parts.saved.recent.filter { !$0.isSame(to) && parts.saved.find($0) == nil }.map { Row(id: $0.key, symbol: "clock", name: stopName($0.name), detail: $0.suburb, place: $0) }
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

    private func pick(_ row: Row) {
        guard let address = row.address else { return withAnimation(.move) { pick(row.place) } }
        Task {
            let place = await address.place()
            // They may have closed this, or picked something else, in the meantime.
            guard screens.top == .search(search) else { return }
            if let place { withAnimation(.move) { pick(place) } } else { isLost = true }
        }
    }

    private func pick(_ place: Place?) {
        if let place { parts.saved.went(to: place) }
        if var trips = search.trips {
            trips.from = place
            screens.back()
            screens.replace(.trips(trips))
        } else if let place {
            if let tag = search.save { parts.saved.save(place, as: tag) }
            screens.replace(.trips(Journey(to: place)))
        }
    }
}

private extension String {
    /// Whether each word that the rider typed starts one of these.
    func fits(_ typed: String) -> Bool {
        let split = { (text: String) in text.lowercased().split { !$0.isLetter && !$0.isNumber } }, words = split(self)
        return split(typed).allSatisfy { start in words.contains { $0.hasPrefix(start) } }
    }
}

/// Where the rider types, above the keyboard. The first screen's dock turns into it.
struct SearchField: View {
    @Bindable var screens: Screens
    let question: String
    @FocusState private var isTyping: Bool

    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: "magnifyingglass").font(.title3.weight(.medium)).padding(.leading, 18).padding(.trailing, 8).accessibilityHidden(true)
            TextField(question, text: $screens.typed).focused($isTyping).autocorrectionDisabled().textInputAutocapitalization(.words).submitLabel(.search).frame(minHeight: 56)
            Button("Close", systemImage: "xmark") { withAnimation(.move) { screens.back() } }.labelStyle(.iconOnly).font(.body.weight(.semibold)).frame(width: 52, height: 56).contentShape(.rect).buttonStyle(.plain)
        }
        .glassEffect(.regular.interactive(), in: .capsule).onAppear { isTyping = true }
    }
}
