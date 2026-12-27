import SwiftUI

/// What to do now, and every stop still to come. The trip carries on when the rider goes back.
struct WayScreen: View {
    let parts: Parts
    let following: Following
    let screens: Screens
    let now: Int
    let clock: Clock
    @State private var showsOthers = false
    @Environment(\.isLarge) private var isLarge

    private var trip: Itinerary { following.itinerary }
    private var ride: Riding? { trip.rides.first { now < $0.arrive } }
    private var isOver: Bool { now >= trip.arrive && trip.bused == nil }

    var body: some View {
        let step = following.step(at: now, clock: clock), line = step.line ?? (step.arrived ? trip.rides.last?.line : nil)
        ScrollViewReader { list in
            HeadAndRest(screens: screens) {
                VStack(alignment: .leading, spacing: 10) {
                    if isLarge, line != nil { Text(sign(step.toward)) }
                    StepWords(step: step, isTitle: true)
                    if isPartWay { goal }
                    if !isOver, following.ways(now).count > 1 { Button("Other ways") { showsOthers = true }.fontWeight(.medium).buttonStyle(.bordered).buttonBorderShape(.capsule) }
                }
                .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, edge)
            } rest: {
                if let ride { stops(ride) }
                if let ride, let next = trip.stages.firstIndex(of: .ride(ride)).map({ $0 + 1 }), next < trip.stages.count || trip.bused != nil {
                    StageList(trip: trip, from: next, clock: clock)
                } else if ride == nil, let bused = trip.bused {
                    StageList(trip: trip, from: trip.stages.count, clock: clock)
                    if bused.after == nil, let then = step.then { Text(then).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, edge) }
                }
            }
            // Keeps the vehicle in sight, with the stop that it has just left. Without room for both, what to do now matters more.
            .onChange(of: ride?.along(now).map(Int.init), initial: true) { _, at in if !isLarge, let at { withAnimation(.move) { list.scrollTo(StopRow.stop(max(0, at - 1)), anchor: .top) } } }
        }
        .toolbar {
            ToolbarItem(placement: .principal) { if let line { LineTitle(line: line, toward: isLarge ? nil : sign(step.toward)) } }
            ToolbarItem(placement: .topBarTrailing) {
                Button(isOver ? "Done" : "End", role: isOver ? .confirm : .destructive) {
                    if !isOver { screens.ended = following }
                    parts.follower.stop()
                }
                .accessibilityLabel(isOver ? "Done" : "End trip")
            }
        }
        .sheet(isPresented: $showsOthers) { OtherWays(following: following, now: now, clock: clock) { way in withAnimation(.move) { parts.follower.take(way) } } }
    }

    /// Whether more comes after this ride. Until then the words say where the rider gets off, which is as good as there.
    private var isPartWay: Bool { !isOver && trip.bused == nil && (ride == nil || trip.stages.last?.ride != ride || following.change != nil) }

    /// Where the trip ends and when, after when it would have before it changed.
    private var goal: some View {
        HStack(spacing: 8) {
            Text(following.destination).lineLimit(isLarge ? nil : 1)
            if let was = following.change?.was, clock.time(was) != clock.time(trip.arrive) { Text(clock.time(was)).strikethrough().foregroundStyle(.secondary).accessibilityLabel("was \(clock.time(was))") }
            Text(clock.on(trip.arrive, now: now)).fontWeight(.semibold)
        }
        .monospacedDigit().accessibilityElement(children: .combine)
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
            Text(step.todo).font((isTitle ? Font.title2 : .title3).bold()).contentTransition(.opacity)
            if !step.detail.isEmpty { Text(step.detail).foregroundStyle(.secondary).contentTransition(.numericText()) }
            ForEach([step.warning, isTitle ? step.thenWarning : nil].compactMap(\.self), id: \.self) { Text($0).font(.subheadline.weight(.semibold)).foregroundStyle(Color.warning) }
        }
        .monospacedDigit().multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true).animation(.move, value: step)
    }
}
