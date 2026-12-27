import SwiftUI

/// Ways to get somewhere, drawn to one scale so that they're easy to compare.
struct TripsScreen: View {
    let parts: Parts
    let planner: Planner
    let opened: Opened
    let screens: Screens
    let journey: Journey
    let now: Int
    let clock: Clock
    @Environment(\.isLarge) private var isLarge
    @State private var answer = Answer.notYet
    @State private var chosen: Int?
    @State private var asksWhen = false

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
            HeadAndRest {
                head
            } rest: {
                VStack(alignment: .leading, spacing: 10) {
                    switch answer {
                    case .notYet: ProgressView().frame(maxWidth: .infinity).padding(32)
                    case .noLocation: note("Your phone can’t find where you are")
                    case .tooFar(let from): note("No stop is within 1 km of \(from.map(parts.saved.name) ?? "you")")
                    case .found(let trips, let lost):
                        if !lost.isEmpty { Text(lost.map(words).reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }.joined(separator: "\n")).font(.footnote).foregroundStyle(Color.warning).padding(.horizontal, 16) }
                        if trips.isEmpty { note(nothing) } else { self.list(trips) }
                    }
                }
            }
            .onChange(of: chosen) { if let chosen { withAnimation(.move) { list.scrollTo(chosen) } } }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) { Color.clear.frame(height: chosen == nil ? 0 : 64) }
        .overlay(alignment: .bottom) {
            if let chosen, case .found(let trips, _) = answer, trips.indices.contains(chosen) {
                GoButton { withAnimation(.move) { go(trips[chosen]) } }.padding(.horizontal, edge).padding(.bottom, 4)
            }
        }
        .task(id: journey) { await ask() }
        .onChange(of: chosen != nil) { screens.isChoosing = chosen != nil }
        .onDisappear { screens.isChoosing = false }
        .sheet(isPresented: $asksWhen) { WhenSheet(time: journey.time, now: now, opened: opened) { time in screens.replace(.trips(Journey(from: journey.from, to: journey.to, time: time))) } }
    }

    private var head: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(parts.saved.name(of: journey.to)).font(.title2.bold()).lineLimit(isLarge ? nil : 2).frame(maxWidth: .infinity, alignment: .leading)
                save
            }
            // Beside the way back.
            .padding(.leading, 60).frame(minHeight: 48)
            (isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 8))) {
                Button { withAnimation(.move) { screens.open(.search(Search(trips: journey))) } } label: { Text(journey.from.map(parts.saved.name) ?? "Your location").lineLimit(1).frame(maxWidth: .infinity, alignment: .leading) }
                Button(when) { asksWhen = true }.lineLimit(1)
            }
            .buttonStyle(Piece())
        }
    }

    private struct Piece: ButtonStyle {
        func makeBody(configuration: Configuration) -> some View { configuration.label.padding(.horizontal, 16).frame(minHeight: 48).background(Color.item, in: .capsule).opacity(configuration.isPressed ? 0.6 : 1) }
    }

    /// Keeps the place as home, as work or by its own name, or forgets it.
    private var save: some View {
        let saved = parts.saved.find(journey.to)
        return Menu {
            if saved != nil {
                Button("Remove", systemImage: "star.slash", role: .destructive) { parts.saved.remove(journey.to) }
            } else {
                Section("Save as") {
                    ForEach(Tag.allCases, id: \.self) { tag in
                        Button { parts.saved.save(journey.to, as: tag) } label: {
                            Text(tag.name)
                            if let before = parts.saved.places.first(where: { $0.tag == tag })?.place { Text("Now \(stopName(before.name))") }
                            Image(systemName: tag.symbol)
                        }
                    }
                    Button(stopName(journey.to.name), systemImage: "star") { parts.saved.save(journey.to, as: nil) }
                }
            }
        } label: { Label(saved.map { "Saved as \($0.name)" } ?? "Save this place", systemImage: saved == nil ? "star" : "star.fill").labelStyle(.iconOnly).font(.title3).frame(width: 44, height: 44) }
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

    private func note(_ text: String) -> some View { Text(text).font(.subheadline).foregroundStyle(.secondary).padding(16) }

    private func list(_ trips: [Itinerary]) -> some View {
        let timed = trips.filter { $0.bused == nil }, scale = timed.isEmpty ? nil : Scale(over: timed)
        return VStack(spacing: 6) {
            // Above a trip without times it would have nothing to measure.
            if let scale, timed.count == trips.count { TimeAxis(scale: scale, clock: clock).staysCompact().padding(.horizontal, 16) }
            VStack(spacing: 0) {
                ForEach(Array(trips.enumerated()), id: \.offset) { i, trip in
                    card(trip, scale, isOpen: i == chosen) { chosen = i == chosen ? nil : i }.id(i)
                }
            }
            .background(Color.item).clipShape(.rect(cornerRadius: corner))
        }
    }

    private func card(_ trip: Itinerary, _ scale: Scale?, isOpen: Bool, _ act: @escaping () -> Void) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { withAnimation(.move, act) } label: {
                VStack(alignment: .leading, spacing: 8) {
                    if let bused = trip.bused { self.bused(trip, bused) } else if let scale {
                        HStack(alignment: .firstTextBaseline) {
                            Text("\(clock.time(trip.depart)) – \(clock.time(trip.arrive))").font(.title3.weight(.semibold))
                            Spacer()
                            Text(length(trip.depart, trip.arrive)).font(.subheadline).foregroundStyle(.secondary)
                        }
                        .monospacedDigit()
                        TripBar(trip: trip, scale: scale)
                        let warnings = [trip.warning].compactMap(\.self) + trip.trip.trouble
                        if !warnings.isEmpty { Text(warnings.joined(separator: "\n")).font(.footnote).foregroundStyle(Color.warning) }
                    }
                }
                .multilineTextAlignment(.leading).padding(.horizontal, 16).padding(.vertical, 12).contentShape(.rect)
            }
            .buttonStyle(.plain).accessibilityHint(isOpen ? "Hides the steps" : "Shows the steps").accessibilityAddTraits(isOpen ? .isSelected : [])
            if isOpen { StageList(trip: trip, clock: clock).padding(.bottom, 8).transition(.opacity) }
        }
        .background(isOpen ? AnyShapeStyle(.fill.tertiary) : AnyShapeStyle(.clear))
    }

    /// The way on buses that suddenly replace trains. Only the rides before them have times.
    @ViewBuilder private func bused(_ trip: Itinerary, _ bused: Bused) -> some View {
        let after = bused.after.map { Itinerary($0).rides } ?? []
        let parts = trip.rides.map { ($0.line, "\(clock.time($0.depart)) to \(shortName($0.to.name))") } + [(bused.line, "\(shortName(bused.from)) to \(shortName(bused.to))")] + after.map { ($0.line, "\(shortName($0.from.name)) to \(shortName($0.to.name))") }
        ViewThatFits {
            HStack(alignment: .firstTextBaseline) { Text("Replacement bus").font(.title3.weight(.semibold)); Spacer(); Text("No set times").font(.footnote).foregroundStyle(.secondary) }
            VStack(alignment: .leading) { Text("Replacement bus").font(.title3.weight(.semibold)); Text("No set times").font(.footnote).foregroundStyle(.secondary) }
        }
        ForEach(Array(parts.enumerated()), id: \.offset) { _, part in LineAnd(line: part.0, passage: nil) { Text(part.1).font(.subheadline) } }
        Text([bused.notice.title, bused.notice.allow].compactMap(\.self).joined(separator: ". ")).font(.footnote).foregroundStyle(Color.warning)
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
        if journey.from == nil {
            if parts.whereabouts.leave == .unasked { parts.whereabouts.ask() }
            // A phone can take a few seconds to find where it is.
            for _ in 0..<50 where parts.whereabouts.here == nil && parts.whereabouts.leave != .refused { try? await Task.sleep(for: .milliseconds(200)) }
            if parts.whereabouts.here == nil { return answer = .noLocation }
        }
        let now = parts.now()
        var plan = Plan(from: journey.from?.id ?? "", here: journey.from == nil ? parts.whereabouts.here : journey.from?.spot, to: journey.to.id, there: journey.to.spot, now: now)
        switch journey.time { case .now: plan.leave = now; case .leave(let at): plan.leave = at; case .arrive(let at): plan.arrive = at }
        do {
            let said = try await parts.timetables.ask(planner) { try await $0.plan(plan) }
            withAnimation(.move) { answer = said.far.isEmpty ? .found((said.bused.map { [Itinerary($0, now: now)] } ?? []) + said.trips.map { Itinerary($0) }, said.lost) : .tooFar(said.far == "to" ? journey.to : journey.from) }
        } catch is RefusedError {
            answer = .found([], [])
        } catch {}
    }

    private func go(_ trip: Itinerary) {
        parts.follower.start(Following(itinerary: trip, to: journey.to, planner: planner))
        screens.setOff(on: trip.rides.first?.line)
    }
}
