import SwiftUI

/// The lines that leave near the rider. It stays behind the other screens, so that a line can come back to its place.
struct NearbyScreen: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    /// Nil when nothing should fly across the screen.
    let space: Namespace.ID?
    let now: Int
    let clock: Clock
    @Binding var sights: Sights?
    let onSettings: () -> Void
    @Environment(\.isWide) private var isWide
    @Environment(\.accessibilityReduceMotion) private var isStill

    private var isHere: Bool { screens.top == .near }

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                if parts.keys.live == nil { link("Add live times", onSettings) }
                switch parts.whereabouts.leave {
                case .unasked: link("Show lines near me") { parts.whereabouts.ask() }
                case .refused: link("Show lines near me") { UIApplication.shared.open(URL(string: UIApplication.openSettingsURLString)!) }
                case .given:
                    if let lines = screens.nearby {
                        if lines.isEmpty { Text("Nothing leaves near here in the next hour and a half").font(.subheadline).foregroundStyle(.quiet).padding(24) } else { rows(lines) }
                    }
                }
            }
            .padding(.horizontal, 16)
        }
        .scrollClipDisabled(!isHere)
        .scrollIndicators(.hidden)
        .task(id: Drawn(isOn: isWide && isHere, lines: screens.nearby, ways: screens.ways)) { await draw() }
        .task(id: [parts.whereabouts.here.hashValue, parts.keys.live.hashValue, ObjectIdentifier(planner).hashValue]) {
            while let here = parts.whereabouts.here, !Task.isCancelled {
                if let lines = try? await parts.timetables.ask(planner, { try await $0.near(Near(lat: here.lat, lon: here.lon, now: parts.now())) }) { withAnimation(screens.nearby == nil ? .move : nil) { screens.nearby = lines } }
                try? await Task.sleep(for: .seconds(30))
            }
        }
    }

    /// What the map beside it shows, which changes as often as the lines do.
    private struct Drawn: Hashable {
        let isOn: Bool
        let lines: [NearbyLine]?
        let ways: [String: Int]
    }

    /// Shows every line near the rider and the next vehicle on each.
    private func draw() async {
        guard isWide, isHere, let here = parts.whereabouts.here else { return }
        var near: [Sights.Route] = []
        for line in screens.nearby ?? [] {
            let at = min(screens.ways[line.line.id] ?? 0, line.ways.count - 1)
            guard at >= 0, let ride = line.ways[at].best(parts.now())?.ride, let track = try? await parts.timetables.ask(planner, { try await $0.track([ride]) }) else { continue }
            let seen = try? await parts.timetables.ask(planner) { try await $0.seen([ride]) }
            if Task.isCancelled { return }
            near.append(Sights.Route(line: line.line, whole: track.whole, seen: seen.flatMap { $0.isFresh(parts.now()) ? $0 : nil }))
        }
        if !Task.isCancelled { sights = Sights(near: near, rider: here, look: [here], least: 2_000) }
    }

    private func link(_ text: String, _ act: @escaping () -> Void) -> some View {
        Button(text, action: act).font(.subheadline.weight(.medium)).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).padding(.horizontal, 14).gives(way: !isHere)
    }

    /// Trains, trams and buses are each a group. The planner lists them in that order.
    private func rows(_ lines: [NearbyLine]) -> some View {
        let middle = lines.firstIndex { $0.line.id == screens.pivot } ?? 0
        return VStack(spacing: 0) {
            Axis().staysCompact().padding(.horizontal, 14).padding(.bottom, 6).gives(way: !isHere)
            ForEach(Array(lines.enumerated()), id: \.element.line.id) { i, near in
                let first = i == 0 || lines[i - 1].group != near.group, last = i == lines.count - 1 || lines[i + 1].group != near.group
                let pivot = near.line.id == screens.pivot
                LineRow(near: near, screens: screens, passage: Passage(line: near.line.id, space: space, isHere: isHere), now: now, clock: clock, first: first, last: last)
                    .padding(.bottom, last ? 16 : 0)
                    // The other lines move out of the way of the one that opens, and close in again behind it.
                    .offset(y: isHere || pivot || isStill ? 0 : i < middle ? -28 : 28)
                    .gives(way: !isHere && !pivot)
                    .zIndex(pivot ? 1 : 0)
            }
        }
    }
}

private extension NearbyLine {
    /// The buses that stand in for a train sit under it.
    var group: Kind { line.replaces ? .train : line.kind == .coach ? .bus : line.kind }
}

/// A line and its next half hour. A drag to the side turns it around.
private struct LineRow: View {
    let near: NearbyLine
    let screens: Screens
    let passage: Passage
    let now: Int
    let clock: Clock
    let first: Bool
    let last: Bool
    @State private var by: CGFloat = 0
    /// Whether the finger that's on it has moved it, which isn't a tap.
    @State private var wasDragged = false
    /// Whether it's on its way to one side, where the row's edges hide it. What goes to another screen has to leave the row.
    @State private var isTurning = false
    @GestureState private var isHeld = false
    @State private var wide: CGFloat = 0

    /// Whether the rider has just come back from this line.
    private var isBack: Bool { screens.pivot == near.line.id && [2, 0.8].contains(screens.lastCount) }
    private var at: Int { min(screens.ways[near.line.id] ?? 0, near.ways.count - 1) }

    var body: some View {
        if near.ways.indices.contains(at) {
            let ends = UnevenRoundedRectangle(topLeadingRadius: first ? corner : 0, bottomLeadingRadius: last ? corner : 0, bottomTrailingRadius: last ? corner : 0, topTrailingRadius: first ? corner : 0)
            Button { if !wasDragged { withAnimation(.move) { screens.open(.line(near, way: at)) } } } label: { content(near.ways[at]).offset(x: by).clipShape(Rectangle().inset(by: isTurning ? 0 : -2_000)) }
                .buttonStyle(Row(card: ends, isHere: passage.isHere))
                .background { Flood(shape: ends, colour: .item, from: isBack ? near.line.fill : nil).travels("card", passage, resizes: true) }
                .onGeometryChange(for: CGFloat.self, of: \.size.width) { wide = $0 }
                .simultaneousGesture(turning, isEnabled: near.ways.count > 1)
                .onChange(of: isHeld) {
                    if isHeld { return }
                    // The list can take the finger over to scroll, and then the drag never ends.
                    if by != 0 { withAnimation(.move) { by = 0 } }
                    // The button hears about the same finger, and may be after this.
                    Task {
                        try? await Task.sleep(for: .milliseconds(100))
                        wasDragged = false
                        try? await Task.sleep(for: .milliseconds(400))
                        if !isHeld { isTurning = false }
                    }
                }
                .accessibilityAction(named: "Turn around", turn)
        }
    }

    private func content(_ way: Way) -> some View {
        let line = way.bus.isEmpty ? near.line : near.line.asBus, best = way.best(now), due = best ?? way.next.first
        return VStack(alignment: .leading, spacing: 0) {
            WordsAndCount {
                LineAnd(line: line, passage: passage) { Text(toward(way, due)).font(.callout).multilineTextAlignment(.leading) }
            } count: {
                Group { if let due { Countdown(due: due, now: now, clock: clock) } else { Text("No set times").font(.subheadline.weight(.medium)) } }.grows(from: isBack ? screens.lastCount! : 1, anchor: .trailing).travels("count", passage, anchor: .trailing)
            }
            .frame(minHeight: 36)
            Group {
                if line.replaces { Text(way.street.isEmpty ? "Replacement bus" : "Replacement bus on \(way.street)").foregroundStyle(.quiet).padding(.top, 4) }
                if !way.next.isEmpty { Strip(line: line, way: way, now: now, clock: clock).padding(.top, 6) }
                if let gone = way.gone(now, best) { Text("\(clock.time(gone.at)) \(gone.gone.word)").foregroundStyle(.red).padding(.top, 4) }
                if let trouble = near.trouble { Text(trouble.title).foregroundStyle(Color.warning).padding(.top, 4) }
            }
            .font(.footnote).gives(way: !passage.isHere, back: 0.22)
        }
        .padding(.horizontal, 14).padding(.top, 12).padding(.bottom, 14)
        .contentShape(.rect)
    }

    private func toward(_ way: Way, _ due: Due?) -> String { way.bus.isEmpty ? near.line.replaces ? list(way.ends.map(sign)) : due.map { sign($0.toward) } ?? "" : shortName(way.bus) }

    private func turn() { screens.ways[near.line.id] = (at + 1) % near.ways.count }

    /// Follows a finger sideways. When it has gone far enough, or fast enough, the other way comes in from the far side.
    private var turning: some Gesture {
        DragGesture(minimumDistance: 14)
            .updating($isHeld) { _, isHeld, _ in isHeld = true }
            .onChanged {
                guard abs($0.translation.width) > abs($0.translation.height) || by != 0 else { return }
                (by, wasDragged, isTurning) = ($0.translation.width, true, true)
            }
            .onEnded { drag in
                guard wasDragged else { return }
                let from = drag.translation.width
                if abs(drag.predictedEndTranslation.width) > 110 {
                    turn()
                    by = from + (from < 0 ? 1 : -1) * wide
                }
                withAnimation(.move) { by = 0 }
            }
    }

    private struct Row: ButtonStyle {
        let card: UnevenRoundedRectangle
        let isHere: Bool

        func makeBody(configuration: Configuration) -> some View { configuration.label.background { if configuration.isPressed, isHere { card.fill(.fill.quaternary).transition(.identity) } } }
    }
}

extension NearbyLine {
    /// What is wrong on it now. The buses that stand in for its trains leave that to the trains' own row.
    var trouble: Notice? { line.replaces ? nil : notices.first(where: \.trouble) }
}

private extension Way {
    /// One that the rider may be waiting for and that won't come, from now until soon after the best one.
    func gone(_ now: Int, _ best: Due?) -> Due? { next.first { $0.gone != .no && $0.at >= now && (best == nil || $0.at < best!.at + 600) } }
}

private extension Gone {
    var word: String { self == .cancelled ? "cancelled" : self == .ends ? "ends here" : "won’t stop" }
}
