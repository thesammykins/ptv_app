import MapKit
import SwiftUI

/// Finds where a trip starts or ends, or where the rider's home or work is.
struct SearchScreen: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    let search: Search
    @State private var typed = ""
    @State private var isTyping = true

    var body: some View {
        PlaceList(parts: parts, planner: planner, search: search, not: search == .from ? screens.journey?.to : search == .to ? screens.journey?.from : nil, typed: typed, onPick: pick)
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
        case .save(let tag):
            guard let place else { return }
            parts.saved.save(place, as: tag)
            return screens.go(to: place)
        case .to: screens.journey?.to = place
        case .from: screens.journey?.from = place
        }
        screens.path.removeLast()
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
            Image(.search).foregroundStyle(.secondary).accessibilityHidden(true)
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

/// The places that fit what the rider typed. Saved places and the last few come first, and then stops and addresses alike, the nearest first.
struct PlaceList: View {
    let parts: Parts
    let planner: Planner
    let search: Search
    /// The other end of the trip, which is no place to pick.
    var not: Place?
    let typed: String
    /// Nil is where the rider is.
    let onPick: (Place?) -> Void
    /// The stops that fit what the rider typed, and what that was.
    @State private var stops: (text: String, said: Matches)?
    @State private var maps = Addresses()
    @State private var addresses: Addresses.Answer?
    /// The middle of each suburb that an address was in. Apple's maps don't say where an address is.
    @State private var middles: [String: Here] = [:]
    /// The address that the rider picked, until Apple's maps say where it is.
    @State private var picked: Address?
    @State private var isLost = false
    @ScaledMetric(relativeTo: .body) private var symbol = 24

    private struct Row: Identifiable {
        let id: String
        let symbol: ImageResource
        let name: String
        let detail: String
        /// Nil is where the rider is, unless it's an address.
        let place: Place?
        var address: Address?
        /// How far it is from the rider, in metres, when somebody knows.
        var away: Double?
        /// An address is only as far as its suburb, so it's no nearer than a kilometre.
        var distance: String? { away.map { $0 < 950 && address == nil ? "\(max(1, Int(($0 / 100).rounded())) * 100) m" : "\(max(1, Int(($0 / 1_000).rounded()))) km" } }
    }

    private var text: String { typed.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        let rows = rows
        ScrollViewReader { list in
            List {
                if let why = isLost ? "That address can’t be looked up now" : rows.isEmpty ? nothing : nil { Text(why).foregroundStyle(.secondary).padding(.vertical, 12).plainRow() }
                ForEach(rows) { row in
                    Button { if let address = row.address { (picked, isLost) = (address, false) } else { pick(row.place) } } label: {
                        HStack(spacing: 14) {
                            Image(row.symbol).foregroundStyle(.secondary).frame(width: symbol).accessibilityHidden(true)
                            WordsAndCount {
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(row.name)
                                    if !row.detail.isEmpty { Text(row.detail).font(.plex(.subheadline)).foregroundStyle(.secondary) }
                                }
                                .multilineTextAlignment(.leading)
                            } count: {
                                if let distance = row.distance { Text(distance).font(.plex(.subheadline)).foregroundStyle(.secondary) }
                            }
                        }
                        .frame(minHeight: 40).contentShape(.rect)
                    }
                    .tint(.primary).plainRow()
                }
            }
            .listStyle(.plain).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
            // Other words start again at the top.
            .onChange(of: text) { if let first = rows.first { list.scrollTo(first.id, anchor: .top) } }
        }
        .task(id: text) { await look() }
        .task(id: maps.said) {
            guard let said = maps.said else { return }
            let new = Array(Set((said.found ?? []).compactMap(\.suburb)).subtracting(middles.keys))
            let at = new.isEmpty ? [] : (try? await parts.timetables.ask(planner) { try await $0.middles(of: new) }) ?? []
            if Task.isCancelled { return }
            for (suburb, at) in zip(new, at) { middles[suburb] = at }
            addresses = said
        }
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
        var all = text.isEmpty && search == .from && not != nil ? [Row(id: "here", symbol: .here, name: "Your location", detail: "", place: nil)] : []
        all += saved.map { Row(id: "saved \($0.place.key)", symbol: parts.saved.symbol(of: $0.place), name: $0.name, detail: $0.detail, place: $0.place) }
        if text.isEmpty { return all + parts.saved.recent.filter { !$0.isSame(not) && parts.saved.find($0) == nil }.map { Row(id: $0.key, symbol: .recent, name: stopName($0.name), detail: $0.suburb, place: $0) } }
        let here = parts.whereabouts.here
        let known = (stops?.said.places ?? []).filter { place in !place.isSame(not) && !saved.contains { $0.place.isSame(place) } }
            .map { place in Row(id: place.key, symbol: parts.saved.symbol(of: place), name: stopName(place.name), detail: place.suburb, place: place, away: here?.metres(to: place.at)) }
        let more = (addresses?.found ?? []).filter { address in !saved.contains { $0.place.id.isEmpty && $0.place.name == address.name && $0.place.suburb == address.suburb } }
            .map { address in Row(id: "\(address.name), \(address.detail)", symbol: .address, name: address.name, detail: address.detail, place: nil, address: address, away: address.suburb.flatMap { middles[$0] }.flatMap { here?.metres(to: $0) }) }
        // The last addresses stay for as long as they fit. Apple also suggests some that don't, and they come last.
        let fits = { (row: Row) in "\(row.name) \(row.detail)".fits(text) }
        let first = stops?.said.sure == true ? known : [], others = addresses?.text == text ? more.filter { !fits($0) } : []
        return all + first + (known.dropFirst(first.count) + more.filter(fits)).sorted { $0.away ?? .infinity < $1.away ?? .infinity } + others
    }

    /// Why there's nothing to pick, once that's sure.
    private var nothing: String? {
        guard !text.isEmpty, let stops, stops.text == text, stops.said.places.isEmpty, let addresses, addresses.text == text else { return nil }
        return addresses.found == nil ? "No stop has that name, and addresses can’t be looked up now" : "No stop or address has that name"
    }

    /// What the rider types goes to Apple's maps once they pause. The timetable's own stops are there at once.
    private func look() async {
        let text = text
        isLost = false
        if text.isEmpty { return stops = nil }
        guard let found = try? await parts.timetables.ask(planner, { try await $0.find(text, here: parts.whereabouts.here) }), !Task.isCancelled else { return }
        stops = (text, found)
        // A letter or two could be anything.
        if found.places.isEmpty || text.count > 2, (try? await Task.sleep(for: .milliseconds(400))) != nil { maps.look(for: text, around: parts.whereabouts.here) }
    }

    private func pick(_ place: Place?) {
        if let place { parts.saved.went(to: place) }
        onPick(place)
    }
}

extension Saved {
    /// What it looks like in a list.
    func symbol(of place: Place) -> ImageResource {
        if let saved = find(place) { return saved.tag?.symbol ?? .star }
        return place.id.isEmpty ? .address : place.railway ? .station : .stop
    }
}

/// How PTV and Apple shorten the ends of streets, which riders may type in full.
private let short = ["st": "street", "rd": "road", "av": "avenue", "ave": "avenue", "dr": "drive", "pde": "parade", "hwy": "highway", "cr": "crescent", "cres": "crescent", "ct": "court", "pl": "place", "ln": "lane", "bvd": "boulevard", "gr": "grove", "tce": "terrace", "cl": "close", "fwy": "freeway", "sq": "square"]

private extension String {
    /// Whether each word that the rider typed starts one of these.
    func fits(_ typed: String) -> Bool {
        let split = { (text: String) in text.lowercased().split { !$0.isLetter && !$0.isNumber }.map(String.init) }, words = split(self)
        return split(typed).allSatisfy { start in words.contains { $0.hasPrefix(start) || short[$0]?.hasPrefix(start) == true } }
    }
}
