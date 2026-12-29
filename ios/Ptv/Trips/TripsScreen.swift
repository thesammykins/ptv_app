import SwiftUI

/// What to call where the rider is.
private let here = "Your location"

/// Ways to get somewhere, drawn to one scale so that they're easy to compare.
struct TripsScreen: View {
    let parts: Parts
    let planner: Planner
    let opened: Opened
    let screens: Screens
    let journey: Journey
    let now: Int
    let clock: Clock
    @Binding var sights: Sights?
    @State private var answer = Answer.notYet
    /// What that's an answer to.
    @State private var asked: Journey?
    @State private var chosen: Int?
    @State private var asksWhen = false
    @ScaledMetric(relativeTo: .body) private var symbol = 22

    /// What the planner said.
    private enum Answer {
        case notYet
        case noLocation
        /// Nil is where the rider is.
        case tooFar(Place?)
        case found([Itinerary], [Lost])
    }

    var body: some View {
        ScrollViewReader { list in
            HeadAndRest(screens: screens) {
                ends
            } rest: {
                VStack(alignment: .leading, spacing: 10) {
                    switch answer {
                    case .notYet: ProgressView().frame(maxWidth: .infinity).padding(32)
                    case .noLocation: note("Your phone can’t find where you are")
                    case .tooFar(let from): note("No stop is within a 30 minute walk of \(from.map(parts.saved.name) ?? "you")")
                    case .found(let trips, let lost):
                        if !lost.isEmpty { Text(lost.map(words).reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }.joined(separator: "\n")).font(.plex(.footnote)).foregroundStyle(Color.warning).padding(.horizontal, edge) }
                        if trips.isEmpty { note(nothing) } else { self.list(trips) }
                    }
                }
            }
            .onChange(of: chosen) { if let chosen { withAnimation(.move) { list.scrollTo(chosen, anchor: .top) } } }
        }
        .safeAreaBar(edge: .bottom) { if let trip, screens.height != .low { GoButton { go(trip) } } }
        .toolbar {
            ToolbarItem(placement: .principal) { Button(when) { asksWhen = true }.lineLimit(1).minimumScaleFactor(0.75).buttonStyle(.glass) }
            if let to = journey.to { ToolbarItem(placement: .topBarTrailing) { save(to) } }
        }
        .task(id: journey) { if asked != journey { await ask() } }
        .task(id: Shown(journey: journey, trip: trip ?? trips.first)) { await draw(trip ?? trips.first) }
        .sheet(isPresented: $asksWhen) { WhenSheet(time: journey.time, now: now, opened: opened) { screens.journey?.time = $0 } }
    }

    private var trips: [Itinerary] { if case .found(let trips, _) = answer { trips } else { [] } }

    /// The one that the rider has opened.
    private var trip: Itinerary? { chosen.flatMap { trips.indices.contains($0) ? trips[$0] : nil } }

    private struct Shown: Hashable {
        let journey: Journey
        let trip: Itinerary?
    }

    /// Where it starts and where it ends, which the rider can change or swap.
    private var ends: some View {
        HStack(spacing: 10) {
            VStack(spacing: 0) {
                // They change places when they're swapped.
                ForEach([(journey.from, Search.from), (journey.to, .to)], id: \.0?.key) { place, search in
                    Button { screens.path.append(.search(search)) } label: {
                        HStack(spacing: 10) {
                            Image(place.map(parts.saved.symbol) ?? .here).foregroundStyle(.secondary).frame(width: symbol)
                            Name(text: place.map(parts.saved.name) ?? here, weight: .regular).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .padding(.horizontal, 14).frame(minHeight: 44).contentShape(.rect)
                    }
                    .buttonStyle(.plain).accessibilityLabel("\(search == .from ? "From" : "To") \(place.map(parts.saved.name) ?? here)")
                }
            }
            .background(.fill.tertiary, in: .rect(cornerRadius: 22))
            Button("Swap", image: .swap) { withAnimation(.move) { screens.journey = Journey(from: journey.to, to: journey.from, time: journey.time) } }
                .labelStyle(.iconOnly).font(.title3).buttonStyle(.plain).frame(width: 46, height: 46).background(.fill.tertiary, in: .circle).dynamicTypeSize(...DynamicTypeSize.xxxLarge)
        }
        .staysCompact().padding(.horizontal, 16)
    }

    /// Keeps the place as home, as work or by its own name, or forgets it.
    private func save(_ to: Place) -> some View {
        let saved = parts.saved.find(to)
        return Menu {
            if saved != nil {
                Button("Remove", image: .remove, role: .destructive) { parts.saved.remove(to) }
            } else {
                Section("Save as") {
                    ForEach(Tag.allCases, id: \.self) { tag in
                        Button { parts.saved.save(to, as: tag) } label: {
                            Text(tag.name)
                            if let before = parts.saved.places.first(where: { $0.tag == tag })?.place { Text("Now \(stopName(before.name))") }
                            Image(tag.symbol)
                        }
                    }
                    Button(stopName(to.name), image: .star) { parts.saved.save(to, as: nil) }
                }
            }
        } label: { Label(saved.map { "Saved as \($0.name)" } ?? "Save this place", image: saved == nil ? .star : .starred).labelStyle(.iconOnly) }
    }

    private var when: String {
        let (what, at): (String, Int)
        switch journey.time {
        case .now: return "Leave now"
        case .leave(let time): (what, at) = ("Leave", time)
        case .arrive(let time): (what, at) = ("By", time)
        }
        let on = day(of: at), today = day(of: now)
        return on == today ? "\(what) \(clock.time(at))" : "\(what) \(clock.full(at)) \(dayName(on, today: today))"
    }

    private var nothing: String { if case .arrive(let at) = journey.time { "It’s too late to get there by \(clock.time(at))" } else { "Nothing goes there then" } }

    private func note(_ text: String) -> some View { Text(text).foregroundStyle(.secondary).padding(.horizontal, edge).padding(.vertical, 12) }

    private func list(_ trips: [Itinerary]) -> some View {
        let timed = trips.filter { $0.bused == nil }, scale = timed.isEmpty ? nil : Scale(over: timed)
        return VStack(spacing: 6) {
            // Above a trip without times it would have nothing to measure.
            if let scale, timed.count == trips.count { TimeAxis(scale: scale, clock: clock).staysCompact().padding(.horizontal, edge) }
            VStack(spacing: 0) {
                ForEach(Array(trips.enumerated()), id: \.offset) { i, trip in
                    card(trip, scale, isOpen: i == chosen) { chosen = i == chosen ? nil : i }.id(i)
                }
            }
        }
    }

    private func card(_ trip: Itinerary, _ scale: Scale?, isOpen: Bool, _ act: @escaping () -> Void) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { withAnimation(.move, act) } label: {
                VStack(alignment: .leading, spacing: 8) {
                    if let bused = trip.bused { self.bused(trip, bused) } else if let scale {
                        WordsAndCount(alignment: .firstTextBaseline) {
                            Text("\(clock.time(trip.depart)) – \(clock.time(trip.arrive))").font(.plex(.title3, .semibold))
                        } count: {
                            Text(length(trip.depart, trip.arrive)).font(.plex(.subheadline)).foregroundStyle(.secondary)
                        }
                        TripBar(trip: trip, scale: scale)
                        let warnings = [trip.warning].compactMap(\.self) + trip.trip.trouble
                        if !warnings.isEmpty { Text(warnings.joined(separator: "\n")).font(.plex(.footnote)).foregroundStyle(Color.warning) }
                    }
                }
                .multilineTextAlignment(.leading).padding(.horizontal, edge).padding(.vertical, 12).contentShape(.rect)
            }
            .buttonStyle(.plain).accessibilityHint(isOpen ? "Hides the steps" : "Shows the steps").accessibilityAddTraits(isOpen ? .isSelected : [])
            if isOpen { StageList(trip: trip, goal: journey.to.map(parts.saved.name) ?? "where you are", clock: clock).padding(.bottom, 8).transition(.opacity) }
        }
    }

    /// The way on buses that suddenly replace trains. Only the rides before them have times.
    @ViewBuilder private func bused(_ trip: Itinerary, _ bused: Bused) -> some View {
        let after = bused.after.map { Itinerary($0).rides } ?? []
        let parts = trip.rides.map { ($0.line, "\(clock.time($0.depart)) to \(shortName($0.to.name))") } + [(bused.line, "\(shortName(bused.from)) to \(shortName(bused.to))")] + after.map { ($0.line, "\(shortName($0.from.name)) to \(shortName($0.to.name))") }
        ViewThatFits {
            HStack(alignment: .firstTextBaseline) { Text("Replacement bus").font(.plex(.title3, .semibold)); Spacer(); Text("No set times").font(.plex(.footnote)).foregroundStyle(.secondary) }
            VStack(alignment: .leading) { Text("Replacement bus").font(.plex(.title3, .semibold)); Text("No set times").font(.plex(.footnote)).foregroundStyle(.secondary) }
        }
        ForEach(Array(parts.enumerated()), id: \.offset) { _, part in LineAnd(line: part.0) { Name(text: part.1, style: .subheadline) } }
        Text([bused.notice.title, bused.notice.allow].compactMap(\.self).joined(separator: ". ")).font(.plex(.footnote)).foregroundStyle(Color.warning)
    }

    /// Says which trip won't work and why.
    private func words(_ lost: Lost) -> String {
        let vehicle = "\(clock.time(lost.at)) \(lost.kind.word)", next = "\(clock.time(lost.nextAt)) \(lost.nextKind)"
        let why = switch lost.why {
        case .cancelled: "Its \(vehicle) is cancelled."
        case .passes: "Its \(vehicle) won’t stop where you need it."
        case .suspended: "Buses are replacing its \(vehicle)."
        case .missed: lost.late >= 60 ? "Its \(lost.kind.word) is \(lost.late / 60) min late, so you’d miss the \(next)." : "The \(next) is leaving early, so you’d miss it."
        case .tooLate: "Its \(lost.kind.word) is running late."
        }
        return "The \(clock.time(lost.depart)) trip won’t make it. \(why)"
    }

    private func ask() async {
        (answer, chosen) = (.notYet, nil)
        defer { if !Task.isCancelled { asked = journey } }
        if journey.from == nil || journey.to == nil {
            if parts.whereabouts.leave == .unasked { parts.whereabouts.ask() }
            // A phone can take a few seconds to find where it is.
            for _ in 0..<50 where parts.whereabouts.here == nil && parts.whereabouts.leave != .refused { try? await Task.sleep(for: .milliseconds(200)) }
            if parts.whereabouts.here == nil { return answer = .noLocation }
        }
        let now = parts.now()
        let (from, to) = (journey.from, journey.to), rider = parts.whereabouts.here
        var plan = Plan(from: from?.id ?? "", here: from == nil ? rider : from?.spot, to: to?.id ?? "", there: to == nil ? rider : to?.spot, now: now)
        switch journey.time { case .now: plan.leave = now; case .leave(let at): plan.leave = at; case .arrive(let at): plan.arrive = at }
        do {
            let said = try await parts.plan(plan, planner)
            withAnimation(.move) { answer = said.far.isEmpty ? .found((said.bused.map { [Itinerary($0, now: now)] } ?? []) + said.trips.map { Itinerary($0) }, said.lost) : .tooFar(said.far == "to" ? to : from) }
            // A screen that's still opening can't scroll to the one from a widget yet.
            if let shown = journey.shown, let i = Itinerary.among(trips, shown), (try? await Task.sleep(for: .milliseconds(500))) != nil { withAnimation(.move) { chosen = i } }
        } catch is RefusedError {
            answer = .found([], [])
        } catch {}
    }

    /// Shows the way there on the map. Until there's a trip, that's its two ends.
    private func draw(_ trip: Itinerary?) async {
        // SwiftUI starts this once more as `setOff` takes the screen away.
        guard screens.top == .trips else { return }
        let rider = parts.whereabouts.here, about = "trips \(journey.from?.key ?? "") \(journey.to?.key ?? "")"
        let ends = [journey.from?.at ?? rider, journey.to?.at ?? rider].compactMap(\.self)
        if sights?.about != about { sights = Sights(about: about, rider: rider, start: journey.from, goal: journey.to, look: ends) }
        guard let trip else { return }
        let feet = trip.stages.compactMap(\.foot), paths = await parts.streets.paths(feet, by: .now + 4)
        if Task.isCancelled { return }
        // Without the street, it's a straight line.
        let walks = feet.map { paths[$0]?.path ?? [$0.start, $0.end] }
        var routes: [Sights.Route] = [], look = ends + walks.joined()
        for ride in trip.rides {
            guard let track = try? await parts.timetables.ask(planner, { try await $0.track(ride.keys) }) else { continue }
            if Task.isCancelled { return }
            routes.append(Sights.Route(line: ride.line, path: track.ride))
            look += track.stops
        }
        sights = Sights(about: about, routes: routes, walks: walks, rider: rider, start: journey.from, goal: journey.to, look: look)
    }

    private func go(_ trip: Itinerary) {
        let rider = parts.whereabouts.here
        guard let to = journey.to ?? rider.map({ Place(id: "", name: here, suburb: "", railway: false, lat: $0.lat, lon: $0.lon) }) else { return }
        parts.follower.start(Following(itinerary: trip, to: to, planner: planner))
        screens.show(.way)
    }
}
