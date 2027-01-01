import SwiftUI

/// The trip of a vehicle that the rider tapped, with where they can get on and off.
struct ServiceScreen: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    let service: Service
    let now: Int
    let clock: Clock
    @Binding var sights: Sights?
    /// All of the trip. The rider can change to another departure from their stop.
    @State private var ride: RideKey
    @State private var found: Boardable?
    @State private var on = On.unsaid
    @State private var off: Int?
    /// The first stop on the list. It stays put while the vehicle goes past more of them.
    @State private var first = 0
    @State private var isGoing = false
    @State private var isCut = false
    @State private var track: Track?
    @Environment(\.isLarge) private var isLarge

    /// Where the rider gets on, by its place among the stops.
    private enum On: Hashable {
        case unsaid
        /// They're on it already.
        case aboard
        case stop(Int)
    }

    init(parts: Parts, planner: Planner, screens: Screens, service: Service, now: Int, clock: Clock, sights: Binding<Sights?>) {
        (self.parts, self.planner, self.screens, self.service, self.now, self.clock) = (parts, planner, screens, service, now, clock)
        _sights = sights
        _ride = State(initialValue: service.ride)
    }

    private var calls: [Call] { found?.calls ?? [] }
    private var line: Line { found?.line ?? service.line }
    private var toward: String { line.replaces ? "Replacement bus" : sign(found?.toward ?? service.toward) }
    private var last: Int { calls.count - 1 }
    /// The first stop that it hasn't left, or the last once it has finished.
    private var next: Int { calls.firstIndex { !$0.passes && $0.at >= now } ?? last }
    /// The rider's own stop, while it's still to come.
    private var mine: Int? { found?.mine.flatMap { $0 < last && $0 >= next && calls[$0].at >= now && !calls[$0].passes ? $0 : nil } }
    private var start: Int? { if case .stop(let i) = on { i } else { nil } }
    /// Everything else that leaves from there on this line, with what's known about this one.
    private var due: Due? { departures.first { $0.ride.run == ride.run } }
    /// The next few from the rider's stop, without this one once it has left.
    private var departures: [Due] { found?.way?.next.filter { mine != nil || $0.ride.run != ride.run } ?? [] }
    private var spotted: Spotted? { parts.city.spotted[ride.run] }

    var body: some View {
        ScrollViewReader { list in
            HeadAndRest(screens: screens) {
                VStack(spacing: 10) {
                    WordsAndCount(alignment: .firstTextBaseline) {
                        VStack(alignment: .leading, spacing: 2) {
                            if isLarge || line.isLong || isCut { Name(text: toward) }
                            if found != nil { words }
                        }
                    } count: {
                        if let mine, start == mine { Countdown(due: due ?? Due(toward: "", platform: "", at: calls[mine].at, late: 0, gone: .no, ride: ride), now: now, clock: clock) }
                    }
                    .padding(.horizontal, edge)
                    if on != .aboard, departures.contains(where: { $0.ride.run != ride.run }) { times }
                }
            } rest: {
                if !calls.isEmpty {
                    if mine == nil { aboard }
                    StopList(calls: Array(calls[first...]), colour: line.stroke, from: (start.map(Double.init) ?? calls.along(now)) - Double(first), to: Double((off ?? last) - first), on: start.map { $0 - first }, off: off.map { $0 - first }, passed: calls[0].at <= now ? calls.along(now) - Double(first) : nil, clock: clock, onPick: { pick($0 + first) }, open: next - first) { VehicleMark(line: line) }
                        .animation(.move, value: now)
                }
            }
            // The map moves to show the ride, and the stop has to stay in what's left of the sheet.
            .onChange(of: off ?? start) { _, at in if let at { Task { try? await Task.sleep(for: .milliseconds(350)); withAnimation(.smooth) { list.scrollTo(StopRow.stop(at - first), anchor: .center) } } } }
        }
        .safeAreaBar(edge: .bottom) { if off != nil, screens.height != .low { GoButton { isGoing = true }.disabled(isGoing) } }
        .toolbar { ToolbarItem(placement: .principal) { LineTitle(line: line, toward: isLarge || line.isLong ? nil : toward, isCut: $isCut) } }
        .task(id: ride) { await load() }
        .task(id: Drawn(ride: ride, on: on, off: off, next: found == nil ? nil : next)) { await draw() }
        .onChange(of: parts.city.spotted) { see() }
        // The rider can't get on where it has already been.
        .onChange(of: next) { if let start, start < next { (on, off) = (.unsaid, nil) } }
        .modifier(BoardCheck(parts: parts, planner: planner, screens: screens, selection: off.map { ride.part(boardingAt, $0) }, checking: $isGoing, here: boardingFrom))
    }

    // MARK: What it says

    @ViewBuilder private var words: some View {
        switch on {
        case .unsaid:
            question("Where do you get on?", left ?? age)
        case .aboard:
            if let off { question("Get off at \(stopName(calls[off].name))", "\(some(off - next + 1, "stop")), \(clock.time(calls[off].at))") } else { question("Where do you get off?", "Next stop \(stopName(calls[next].name))") }
        case .stop(let i) where i == mine:
            Text(place(i)).foregroundStyle(isTooFar(i) ? AnyShapeStyle(Color.warning) : AnyShapeStyle(.secondary))
            if let late = late(due?.late) ?? age { Text(late).foregroundStyle(due?.late ?? 0 >= 60 ? AnyShapeStyle(Color.warning) : AnyShapeStyle(.secondary)) }
        case .stop(let i):
            question(off.map { "Get off at \(stopName(calls[$0].name))" } ?? "Where do you get off?", "On at \(stopName(calls[i].name)), \(clock.time(calls[i].at))")
        }
    }

    @ViewBuilder private func question(_ text: String, _ then: String?) -> some View {
        Text(text).font(.plex(.title3, .bold)).fixedSize(horizontal: false, vertical: true)
        if let then { Text(then).foregroundStyle(.secondary) }
    }

    /// When it was at the rider's stop, if it has been.
    private var left: String? { found?.mine.flatMap { $0 < next || calls[$0].at < now ? "Left \(stopName(calls[$0].name)) at \(clock.time(calls[$0].at))" : nil } }
    private var age: String? { spotted?.age(now) }

    /// Such as `Clifton Hill Station, platform 2` or `Gold St, 2 min walk`.
    private func place(_ i: Int) -> String {
        let name = due?.platform.isEmpty ?? true ? lastStreet(calls[i].name) : stopName(calls[i].name), walk = found?.way?.walk ?? 0
        if let platform = due?.platform, !platform.isEmpty { return "\(name), \(platform.first!.isNumber ? "platform \(platform)" : platform)" }
        return walk > 0 ? "\(name), \(walk) min walk" : name
    }

    /// Whether it leaves before the rider can walk there.
    private func isTooFar(_ i: Int) -> Bool { (found?.way?.walk ?? 0) * 60 > calls[i].at - now }

    private var times: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(Array(departures.enumerated()), id: \.element.ride) { i, due in
                    let isThis = due.ride.run == ride.run && start == mine && start != nil, button = Button { change(to: due) } label: { Text((mine == nil && i == 0 ? "Next " : "") + clock.time(due.at)).strikethrough(due.gone != .no) }
                    Group { if isThis { button.buttonStyle(.borderedProminent) } else { button.buttonStyle(.bordered).tint(.secondary) } }.disabled(due.gone != .no).accessibilityAddTraits(isThis ? .isSelected : [])
                }
            }
            .buttonBorderShape(.capsule).padding(.horizontal, edge)
        }
        .scrollIndicators(.hidden)
    }

    /// For someone on board, who doesn't get on anywhere.
    private var aboard: some View {
        let isIt = on == .aboard
        return Button { withAnimation(.move) { (on, off, screens.height) = (isIt ? .unsaid : .aboard, nil, .half) } } label: {
            HStack(spacing: 10) {
                VehicleMark(line: line).frame(width: 32, height: 32).padding(.leading, -6)
                Text("I’m on it").fontWeight(isIt ? .semibold : .medium)
                Spacer(minLength: 0)
            }
            .padding(.vertical, 4).contentShape(.rect)
        }
        .tint(isIt ? .primary : .accentColor).padding(.horizontal, edge).accessibilityAddTraits(isIt ? .isSelected : [])
    }

    // MARK: What the rider picks

    private func pick(_ i: Int) {
        withAnimation(.move) {
            switch on {
            case .unsaid: if i < last { on = .stop(i) }
            case .stop(let start) where i == start: if i != mine { (on, off) = (.unsaid, nil) }
            case .stop(let start) where i < start: (on, off) = (.stop(i), nil)
            default: off = i == off ? nil : i
            }
            screens.height = .half
        }
    }

    private func change(to due: Due) {
        if due.ride.run == ride.run { return withAnimation(.move) { (on, off) = (mine.map(On.stop) ?? .unsaid, nil) } }
        withAnimation(.move) { (ride, on, off) = (due.ride.whole, .unsaid, nil) }
    }

    private var boardingAt: Int { start ?? max(0, next - 1) }

    private var boardingFrom: Here? {
        guard off != nil, calls.indices.contains(boardingAt) else { return nil }
        let here = parts.whereabouts.here, stop = track?.stops.first
        // Someone who couldn't walk there in time will get there some other way.
        let isNear = start != nil && (start == mine || here.flatMap { me in stop.map { me.metres(to: $0) / 60 < Double(calls[boardingAt].at - now) / 60 } } ?? false)
        return isNear ? here : nil
    }

    // MARK: What it knows

    /// Where to look for the vehicle from. PTV saw it a minute or two ago, which can be a few stops before the last that it left.
    private var back: Int { max(0, next - 4) }

    private func load() async {
        var isFirst = true
        while !Task.isCancelled {
            let here = parts.whereabouts.here
            if let said = try? await parts.timetables.ask(planner, { try await $0.boarding(ride, here: here, now: parts.now()) }), !Task.isCancelled {
                withAnimation(found == nil ? nil : .move) {
                    found = said
                    if isFirst {
                        first = max(0, next - 1)
                        if on == .unsaid, let mine { on = .stop(mine) }
                    }
                }
                isFirst = false
            }
            try? await Task.sleep(for: .seconds(isFirst ? 5 : 30))
        }
    }

    private struct Drawn: Hashable {
        let ride: RideKey
        let on: On
        let off: Int?
        let next: Int?
    }

    /// Asks where the line and the rider's part of it go.
    private func draw() async {
        guard found != nil else { return }
        guard let said = try? await parts.timetables.ask(planner, { try await $0.track([ride.part(start ?? back, off ?? last)]) }), !Task.isCancelled else { return }
        track = said
        see()
    }

    private func see() {
        guard screens.top == .service(service), let track else { return }
        let car = spotted?.at, rider = parts.whereabouts.here, stops = start == nil ? Array(track.stops.dropFirst(max(0, next - 1) - back)) : track.stops
        guard let first = stops.first, let end = stops.last else { return }
        // Until the rider says where they're going, the next few stops say which way it goes.
        let ahead = off != nil ? [end] : start != nil && start == mine ? [rider].compactMap(\.self) : Array(stops.prefix(4))
        // The part that it has already been over isn't the rider's.
        let ride = start == nil ? track.ride.from(car) : track.ride
        sights = Sights(about: "service \(self.ride.run) \(on) \(off ?? 0)", line: line, track: Track(whole: track.whole, ride: ride, stops: stops), ends: off != nil, names: [start == nil ? "" : stopName(calls[start!].name), off.map { stopName(calls[$0].name) } ?? ""], rides: [self.ride], seen: spotted.map { Seen(lat: $0.at.lat, lon: $0.at.lon, at: $0.seen) }, rider: rider, look: [car, first].compactMap(\.self) + ahead)
    }
}

private extension [Here] {
    /// What's left of this path from where something is on it.
    func from(_ at: Here?) -> [Here] {
        guard let at, let place = Footpath(seconds: 0, path: self, turns: []).place(of: at) else { return self }
        return [at] + self[place.next...]
    }
}
