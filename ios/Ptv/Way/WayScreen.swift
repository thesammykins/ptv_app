import SwiftUI

/// What to do now, and every turn or stop still to come. The trip carries on when the rider goes back.
struct WayScreen: View {
    let parts: Parts
    let following: Following
    let screens: Screens
    let now: Int
    let clock: Clock
    @State private var showsOthers = false
    @State private var hasOpened = false
    @State private var asks = false
    @Environment(\.scenePhase) private var phase
    @Environment(\.isLarge) private var isLarge

    private var trip: Itinerary { following.itinerary }
    private var ride: Riding? { trip.rides.first { now < $0.arrive } }
    /// Which stage the rider is on or waiting for.
    private var at: Int? { trip.stages.firstIndex { now < $0.arrive } }
    private var isOver: Bool { now >= trip.arrive && trip.bused == nil }

    var body: some View {
        let step = following.step(at: now, clock: clock), line = step.line ?? (step.arrived ? trip.rides.last?.line : nil)
        ScrollViewReader { list in
            HeadAndRest(screens: screens) {
                VStack(alignment: .leading, spacing: 10) {
                    if let line, isLarge || line.isLong { Name(text: sign(step.toward)) }
                    HStack(alignment: isLarge ? .top : .center, spacing: 14) {
                        StepWords(step: step, isTitle: true).frame(maxWidth: .infinity, alignment: .leading)
                        if !isOver { Speaker(speech: following.speech ?? parts.speech.usual, usual: parts.speech.usual, hasHeadphones: parts.voice.hasHeadphones, onChange: parts.follower.hear) }
                    }
                    if isPartWay, !following.noStepFreeAlternative { goal }
                    if !isOver, following.ways(now).count > 1 { Button("Other ways") { showsOthers = true }.fontWeight(.medium).buttonStyle(.bordered).buttonBorderShape(.capsule) }
                }
                .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, edge)
            } rest: {
                if !following.noStepFreeAlternative { rest(step) }
            }
            // Keeps the vehicle in sight, with the stop that it has just left. Without room for both, what to do now matters more.
            .task(id: ride?.along(now).map(Int.init)) {
                guard !isLarge, let at = ride?.along(now) else { return }
                // A screen that's still opening has nothing to scroll yet.
                if !hasOpened { try? await Task.sleep(for: .milliseconds(300)) }
                hasOpened = true
                withAnimation(.move) { list.scrollTo(StopRow.stop(max(0, Int(at) - 1)), anchor: .top) }
            }
        }
        .toolbar {
            ToolbarItem(placement: .principal) { if let line { LineTitle(line: line, toward: isLarge || line.isLong ? nil : sign(step.toward)) } }
            ToolbarItem(placement: .topBarTrailing) {
                Button(isOver ? "Done" : "End", role: isOver ? .confirm : .destructive) {
                    if !isOver { screens.ended = following }
                    parts.follower.stop()
                }
                .accessibilityLabel(isOver ? "Done" : "End trip")
            }
        }
        .sheet(isPresented: $asks) { SpeechSheet(choice: parts.speech, voice: parts.voice) }
        // The trip comes in first. When iOS has a question too, its own is in front of this one.
        .task(id: phase) { if phase == .active, parts.speech.said == nil, (try? await Task.sleep(for: .seconds(1))) != nil { asks = true } }
        .sheet(isPresented: $showsOthers) { OtherWays(following: following, now: now, clock: clock) { way in withAnimation(.move) { parts.follower.take(way) } } }
    }

    /// Whether more comes after this. Until then the words say where the rider gets off or walks to, and when.
    private var isPartWay: Bool { !isOver && trip.bused == nil && (at.map { $0 + 1 < trip.stages.count } ?? false || following.change != nil) }

    /// Where the trip ends and when, after when it would have before it changed.
    private var goal: some View {
        HStack(spacing: 8) {
            Name(text: following.destination, weight: .regular).lineLimit(isLarge ? nil : 1)
            if let was = following.change?.was, clock.time(was) != clock.time(trip.arrive) { Text(clock.time(was)).strikethrough().foregroundStyle(.secondary).accessibilityLabel("was \(clock.time(was))") }
            Text(clock.on(trip.arrive, now: now)).fontWeight(.semibold)
        }
        .accessibilityElement(children: .combine)
    }

    /// What the rider goes past now, and then the rest of the trip.
    @ViewBuilder private func rest(_ step: Step) -> some View {
        let walk = at.flatMap { trip.stages[$0].foot }.flatMap(parts.streets.path)
        // A walk that has no turns shows the stops of the ride after it.
        let last = walk != nil ? at! : ride.flatMap { trip.stages.firstIndex(of: .ride($0)) } ?? trip.stages.count - 1
        if let walk { TurnList(walk: walk, goal: end(of: last), gone: gone(walk, trip.stages[last])) } else if let ride { stops(ride) }
        if last + 1 < trip.stages.count || trip.bused != nil { StageList(trip: trip, from: last + 1, goal: following.destination, clock: clock) }
        if ride == nil, let bused = trip.bused, bused.after == nil, let then = step.then { Text(then).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, edge) }
    }

    /// Where a walk goes.
    private func end(of walk: Int) -> String {
        if walk + 1 < trip.stages.count, let ride = trip.stages[walk + 1].ride { return stopName(ride.from.name) }
        return trip.bused.map { stopName($0.from) } ?? following.destination
    }

    /// How much of a walk is behind the rider, in metres. Without their location, that goes by the time.
    private func gone(_ walk: Footpath, _ stage: Stage) -> Double {
        if let here = parts.whereabouts.here { return walk.place(of: here)?.metres ?? 0 }
        return (walk.turns.last?.at ?? 0) * Double(now - stage.depart) / Double(max(1, stage.arrive - stage.depart))
    }

    private func stops(_ ride: Riding) -> some View {
        let along = ride.along(now), line = ride.part(at: now).line
        return StopList(calls: ride.calls, colour: line.stroke, from: along ?? 0, to: Double(ride.calls.count - 1), off: ride.calls.count - 1, passed: along, clock: clock, stays: ride.stays.map(\.at)) { VehicleMark(line: line) }
            .animation(.move, value: along)
    }
}

/// What to do now, when that is, and what could go wrong with it.
struct StepWords: View {
    let step: Step
    /// Whether it's what the screen is about, and not one row of it.
    var isTitle = false

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(step.todo).font(.plex(isTitle ? .title2 : .title3, .bold)).contentTransition(.opacity)
            if !step.detail.isEmpty { Text(step.detail).foregroundStyle(.secondary).contentTransition(.numericText()) }
            ForEach([step.warning, isTitle ? step.thenWarning : nil].compactMap(\.self), id: \.self) { Text($0).font(.plex(.subheadline, .semibold)).foregroundStyle(Color.warning) }
        }
        .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true).animation(.move, value: step)
    }
}
