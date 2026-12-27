import SwiftUI

/// How far off a stop can be, in metres, for a trip from it to start with the walk there.
private let far = 2_000

/// The next few departures of one line, where the chosen one stops, and what PTV says about it.
struct LineScreen: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    let near: NearbyLine
    let at: Int
    let now: Int
    let clock: Clock
    @Binding var sights: Sights?
    @State private var chosen: RideKey?
    @State private var calls: [Call] = []
    /// Another departure can stop at different places, so this is a name.
    @State private var offAt: String?
    @State private var isGoing = false
    @State private var track: Track?
    @State private var seen: Seen?
    @Environment(\.isLarge) private var isLarge

    private var way: Way { near.ways[min(at, near.ways.count - 1)] }
    private var line: Line { way.bus.isEmpty ? near.line : near.line.asBus }
    /// Buses that suddenly replace trains have no times.
    private var due: Due? { way.next.first { $0.ride == chosen } ?? way.best(now) ?? way.next.first }
    private var off: Int? { due?.gone == .no ? calls.indices.first { $0 > 0 && calls[$0].name == offAt && !calls[$0].passes } : nil }
    private var toward: String { near.line.replaces ? "Replacement bus" : due.map { sign($0.toward) } ?? shortName(way.bus) }

    var body: some View {
        ScrollViewReader { list in
            HeadAndRest(screens: screens) {
                VStack(spacing: 10) {
                    WordsAndCount(alignment: .firstTextBaseline) {
                        VStack(alignment: .leading, spacing: 2) {
                            if isLarge { Text(toward).font(.headline) }
                            if let place { Text(place).foregroundStyle(.secondary) }
                            if let status { Text(status).foregroundStyle(due?.gone == .no ? AnyShapeStyle(Color.warning) : due == nil ? AnyShapeStyle(.secondary) : AnyShapeStyle(.red)) }
                        }
                    } count: {
                        if let due { Countdown(due: due, now: now, clock: clock) }
                    }
                    .padding(.horizontal, edge)
                    if way.next.count > 1 || near.line.replaces { times }
                }
            } rest: {
                ForEach(near.line.replaces ? [] : near.notices.filter(\.trouble)) { notice in
                    VStack(alignment: .leading, spacing: 4) {
                        Text(notice.title).fontWeight(.semibold).foregroundStyle(Color.warning)
                        if !notice.rest.isEmpty { Text(notice.rest) }
                    }
                    .font(.subheadline).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, edge)
                }
                if let due, due.gone != .cancelled, !calls.isEmpty {
                    StopList(calls: calls, colour: line.stroke, from: 0, to: Double(off ?? calls.count - 1), off: off, clock: clock, onPick: due.gone == .no ? { i in withAnimation(.move) { (offAt, screens.height) = (i == off ? nil : calls[i].name, .half) } } : nil) {}
                }
                ForEach(near.notices.filter { !$0.trouble }) { Planned(notice: $0) }
            }
            // The map moves to show the ride, and the stop has to stay in what's left of the sheet.
            .onChange(of: off) { if let off { Task { try? await Task.sleep(for: .milliseconds(350)); withAnimation(.smooth) { list.scrollTo(StopRow.stop(off), anchor: .center) } } } }
        }
        .safeAreaBar(edge: .bottom) { if off != nil, screens.height != .low { GoButton(act: go).disabled(isGoing) } }
        .toolbar {
            ToolbarItem(placement: .principal) { LineTitle(line: line, toward: isLarge ? nil : toward) }
            if near.ways.count > 1 { ToolbarItem(placement: .topBarTrailing) { Button("Turn around", systemImage: "arrow.left.arrow.right") { withAnimation(.move) { screens.turn(near) } } } }
        }
        .onAppear { chosen = way.best(now)?.ride }
        .onChange(of: at) { (chosen, offAt) = (way.best(now)?.ride, nil) }
        .task(id: due?.ride) { await load() }
        .task(id: Chosen(ride: due?.ride, off: off)) { await draw() }
    }

    /// Where to get on, such as `Platform 2` or `Gold St, 2 min walk`.
    private var place: String? {
        guard let due, !near.line.replaces else { return nil }
        if due.platform.isEmpty { return street(way.stop) + (way.walk > 0 ? ", \(way.walk) min walk" : "") }
        return due.platform.first!.isNumber ? "Platform \(due.platform)" : due.platform
    }

    /// What is different about the chosen one.
    private var status: String? {
        guard let due else { return "The replacement buses have no set times" }
        if near.line.replaces { return "Buses replace trains from \(shortName(way.stop)) to \(sign(way.ends.last ?? due.toward)) \(tonight(due.at))" }
        switch due.gone {
        case .no: return late(due.late)
        case .cancelled: return "Cancelled"
        case .ends: return "Ends at \(stopName(way.stop))"
        case .passes, .suspended: return "Won’t stop at \(stopName(way.stop))"
        }
    }

    private var times: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(way.next, id: \.ride) { due in
                    let on = due == self.due, button = Button { withAnimation(.move) { chosen = due.ride } } label: { Text(near.line.replaces ? "\(clock.time(due.at)) to \(sign(due.toward))" : clock.time(due.at)).monospacedDigit().strikethrough(due.gone != .no) }
                    Group { if on { button.buttonStyle(.borderedProminent) } else { button.buttonStyle(.bordered).tint(.secondary) } }.accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .buttonBorderShape(.capsule).padding(.horizontal, edge)
        }
        .scrollIndicators(.hidden)
    }

    private struct Chosen: Hashable {
        let ride: RideKey?
        let off: Int?
    }

    private func load() async {
        guard let due, due.gone != .cancelled else { return }
        if let found = try? await parts.timetables.ask(planner, { try await $0.calls(due.ride) }) { withAnimation(calls.isEmpty ? nil : .move) { calls = found } }
        while !Task.isCancelled {
            let found = try? await parts.timetables.ask(planner) { try await $0.seen([due.ride]) }
            if Task.isCancelled { return }
            seen = found.flatMap { $0.isFresh(parts.now()) ? $0 : nil }
            see()
            try? await Task.sleep(for: .seconds(30))
        }
    }

    /// Asks where the line and the rider's part of it go.
    private func draw() async {
        guard let due, due.gone != .cancelled else { return }
        let ride = off.map { RideKey(trip: due.ride.trip, day: due.ride.day, on: due.ride.on, off: due.ride.on + $0, stay: false) } ?? due.ride
        guard let found = try? await parts.timetables.ask(planner, { try await $0.track([ride]) }), !Task.isCancelled else { return }
        track = found
        see()
    }

    private func see() {
        // SwiftUI starts what calls this once more as `setOff` takes the screen away.
        guard case .line = screens.top, let track, let stop = track.stops.first else { return }
        let rider = parts.whereabouts.here
        // The whole ride once they've said where they get off, and until then where they get on. A vehicle that's still a long way off would leave nothing else to see.
        let look = off == nil ? [stop] + [rider, seen?.spot].compactMap(\.self).filter { $0.isBeside(stop) } : track.stops
        sights = Sights(about: "\(near.line.id) \(at) \(off ?? 0)", line: line, track: track, ends: off != nil, seen: seen, rider: rider, look: look)
    }

    private func go() {
        guard let due, let off else { return }
        let ride = RideKey(trip: due.ride.trip, day: due.ride.day, on: due.ride.on, off: due.ride.on + off, stay: due.ride.stay)
        isGoing = true
        Task {
            defer { isGoing = false }
            let here = way.metres < far ? parts.whereabouts.here : nil
            let boarded = try? await parts.streets.settled(within: 2, feet: { (said: Boarded) in said.trip.feet }) { walked in
                try await parts.timetables.ask(planner) { try await $0.board(ride, here: here, now: parts.now(), walked: walked.first?.seconds) }
            }
            guard let trip = boarded else { return }
            parts.follower.start(Following(itinerary: Itinerary(trip.trip), to: trip.to, planner: planner))
            screens.setOff()
        }
    }
}

/// Work that PTV planned, and closed car parks. It opens when the rider wants to know more.
private struct Planned: View {
    let notice: Notice
    @State private var isOpen = false

    var body: some View {
        DisclosureGroup(isExpanded: $isOpen.animation(.move)) {
            Text(notice.rest).font(.footnote).foregroundStyle(.secondary).padding(.top, 6).frame(maxWidth: .infinity, alignment: .leading)
        } label: { Text(notice.title).font(.subheadline).multilineTextAlignment(.leading) }
            .tint(.primary).padding(.horizontal, edge)
    }
}
