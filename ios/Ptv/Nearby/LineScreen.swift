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
    let space: Namespace.ID?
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

    private var way: Way { near.ways[min(at, near.ways.count - 1)] }
    private var line: Line { way.bus.isEmpty ? near.line : near.line.asBus }
    /// Buses that suddenly replace trains have no times.
    private var due: Due? { way.next.first { $0.ride == chosen } ?? way.best(now) ?? way.next.first }
    private var off: Int? { due?.gone == .no ? calls.indices.first { $0 > 0 && calls[$0].name == offAt && !calls[$0].passes } : nil }
    private var passage: Passage { Passage(line: near.line.id, space: space, isHere: true) }

    var body: some View {
        ScrollViewReader { list in
            HeadAndRest {
                VStack(spacing: 6) {
                    card
                    if way.next.count > 1 || near.line.replaces { times.arrives(from: 12) }
                }
            } rest: {
                VStack(spacing: 12) {
                    ForEach(near.line.replaces ? [] : near.notices.filter(\.trouble)) { NoticeSlab(notice: $0) }
                    if let due, due.gone != .cancelled, !calls.isEmpty {
                        StopList(calls: calls, colour: line.stroke, from: 0, to: Double(off ?? calls.count - 1), off: off, clock: clock, onPick: due.gone == .no ? { i in withAnimation(.move) { offAt = i == off ? nil : calls[i].name } } : nil) {}
                    }
                    ForEach(near.notices.filter { !$0.trouble }) { Planned(notice: $0) }
                }
                .arrives()
            }
            // The button that comes up could cover the stop that brought it.
            .onChange(of: off) { if let off { withAnimation(.move) { list.scrollTo(StopRow.stop(off)) } } }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) { Color.clear.frame(height: off == nil ? 0 : 64) }
        .overlay(alignment: .bottom) {
            if off != nil {
                GoButton(act: go).disabled(isGoing).padding(.horizontal, edge).padding(.bottom, 4)
            }
        }
        .onAppear { chosen = way.best(now)?.ride }
        .onChange(of: at) { (chosen, offAt) = (way.best(now)?.ride, nil) }
        .onChange(of: off != nil) { screens.isChoosing = off != nil }
        .task(id: due?.ride) { await load() }
        .task(id: Chosen(ride: due?.ride, off: off)) { await draw() }
        .onDisappear { screens.isChoosing = false }
    }

    /// A line in its own colour: which way it goes, where to get on, and how long until the chosen one leaves.
    private var card: some View {
        Hero(line: line, passage: passage, floods: true) {
            LineAnd(line: line, turned: true, passage: passage) {
                let title = near.line.replaces ? "Replacement bus" : due.map { sign($0.toward) } ?? shortName(way.bus)
                if near.ways.count > 1 {
                    Button { withAnimation(.move) { screens.turn(near, to: (at + 1) % near.ways.count) } } label: { HStack(spacing: 6) { Text(title).multilineTextAlignment(.leading); Image(systemName: "arrow.left.arrow.right").font(.footnote.weight(.semibold)) } }
                        .buttonStyle(.plain).accessibilityHint("Turns around")
                } else {
                    Text(title)
                }
            }
            .font(.callout)
            WordsAndCount(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 2) { ForEach([place, status].compactMap(\.self), id: \.self) { Text($0) } }.font(.subheadline.weight(.medium)).padding(.bottom, 8).arrives(from: 0, after: 0.2)
            } count: {
                if let due { Countdown(due: due, now: now, clock: clock, huge: true).grows(from: 0.5, anchor: .trailing).travels("count", passage, anchor: .trailing) }
            }
            .padding(.top, 4)
        }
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
            HStack(spacing: 6) {
                ForEach(way.next, id: \.ride) { due in
                    let on = due == self.due
                    Button { withAnimation(.quick) { chosen = due.ride } } label: {
                        Text(near.line.replaces ? "\(clock.time(due.at)) to \(sign(due.toward))" : clock.time(due.at)).font(on ? .callout.bold() : .subheadline).monospacedDigit().strikethrough(due.gone != .no)
                            .padding(.horizontal, on ? 26 : 14).frame(minWidth: 64, minHeight: 44)
                            .foregroundStyle(on ? Color.item : due.gone == .no ? .primary : .secondary).background(on ? Color.primary : .item, in: .capsule)
                    }
                    .buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
                }
            }
        }
        .scrollIndicators(.hidden).scrollClipDisabled()
        // They go on to the edge of the screen, or of the map beside it.
        .mask { Rectangle().padding(.horizontal, -edge) }
    }

    private struct Chosen: Hashable {
        let ride: RideKey?
        let off: Int?
    }

    private func load() async {
        guard let due, due.gone != .cancelled else { return }
        if let found = try? await parts.timetables.ask(planner, { try await $0.calls(due.ride) }) { withAnimation(calls.isEmpty ? .move : nil) { calls = found } }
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
        guard let track, let stop = track.stops.first else { return }
        let rider = parts.whereabouts.here
        // A vehicle that's still a long way off would leave nothing else to see.
        let near = [rider, seen?.spot].compactMap(\.self).filter { abs($0.lat - stop.lat) < 0.02 && abs($0.lon - stop.lon) < 0.025 }
        sights = Sights(line: line, track: track, ends: off != nil, seen: seen, rider: rider, look: [stop] + near)
    }

    private func go() {
        guard let due, let off else { return }
        let ride = RideKey(trip: due.ride.trip, day: due.ride.day, on: due.ride.on, off: due.ride.on + off, stay: due.ride.stay)
        isGoing = true
        Task {
            defer { isGoing = false }
            let here = way.metres < far ? parts.whereabouts.here : nil
            guard let trip = try? await parts.timetables.ask(planner, { try await $0.board(ride, here: here, now: parts.now()) }) else { return }
            withAnimation(.move) {
                parts.follower.start(Following(itinerary: Itinerary(trip.trip), to: trip.to, planner: planner))
                screens.setOff(on: near.line)
            }
        }
    }
}

/// A card in a line's own colour, which the line's row grows into.
struct Hero<Content: View>: View {
    let line: Line
    let passage: Passage?
    /// Whether it starts as the colour of a row.
    var floods = false
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(.horizontal, 16).padding(.vertical, 14).frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(line.ink)
            .background {
                Flood(shape: .rect(cornerRadius: corner), colour: line.fill, from: floods ? .item : nil)
                    .travels("card", passage, resizes: true)
            }
    }
}

/// A card that starts in the colour that it had on the last screen, if it was there.
struct Flood<Card: Shape>: View {
    let shape: Card
    let colour: Color
    let from: Color?
    @State private var isOver = false

    var body: some View { shape.fill(colour).overlay { if let from { shape.fill(from).opacity(isOver ? 0 : 1) } }.onAppear { withAnimation(.easeOut(duration: 0.2)) { isOver = true } } }
}

/// All that PTV says about what is wrong now.
private struct NoticeSlab: View {
    let notice: Notice

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(notice.title).fontWeight(.semibold).foregroundStyle(Color.warning)
            if !notice.rest.isEmpty { Text(notice.rest) }
        }
        .font(.subheadline).padding(16).frame(maxWidth: .infinity, alignment: .leading).background(Color.item, in: .rect(cornerRadius: corner))
    }
}

/// Work that PTV planned, and closed car parks. It opens when the rider wants to know more.
private struct Planned: View {
    let notice: Notice
    @State private var isOpen = false

    var body: some View {
        DisclosureGroup(isExpanded: $isOpen.animation(.move)) {
            Text(notice.rest).font(.footnote).foregroundStyle(.quiet).padding(.top, 6).frame(maxWidth: .infinity, alignment: .leading)
        } label: { Text(notice.title).font(.subheadline).multilineTextAlignment(.leading) }
            .tint(.primary).padding(16).background(Color.item, in: .rect(cornerRadius: corner))
    }
}
