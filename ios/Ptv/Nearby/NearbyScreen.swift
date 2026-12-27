import SwiftUI

/// Where to go, and below that the trip under way and the lines that leave near the rider.
struct NearbyScreen: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    let now: Int
    let clock: Clock
    let onSettings: () -> Void
    @State private var typed = ""
    /// Whether the rider is looking for somewhere, even while the keyboard is away.
    @State private var isFinding = false
    @State private var isTyping = false

    var body: some View {
        // A group would give each of its two lists a bar of its own, and the keyboard would go with the first one.
        ZStack {
            if isFinding {
                PlaceList(parts: parts, planner: planner, search: .to, typed: typed) { place in if let place { screens.go(to: place) } }
            } else {
                List {
                    under
                    lines
                }
                .listStyle(.plain).listSectionSpacing(0).environment(\.defaultMinListRowHeight, 10).fadesWhenLow()
            }
        }
        .safeAreaBar(edge: .top) { bar }
        .toolbarVisibility(.hidden, for: .navigationBar)
        .onChange(of: isTyping) { if isTyping { (isFinding, screens.height) = (true, .full) } }
        // Pulling the sheet down is a way out too.
        .onChange(of: screens.height) { if screens.height != .full { (isFinding, isTyping, typed) = (false, false, "") } }
    }

    private var bar: some View {
        HStack(spacing: 10) {
            PlaceField(question: Search.to.question, typed: $typed, isTyping: $isTyping)
            if isFinding {
                Button("Close", systemImage: "xmark") { screens.height = .half }.labelStyle(.iconOnly).fontWeight(.semibold).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
            } else {
                Menu("Saved places", systemImage: "star") {
                    ForEach(Tag.allCases, id: \.self) { tag in
                        Button(tag.name, systemImage: tag.symbol) { if let place = parts.saved.places.first(where: { $0.tag == tag })?.place { screens.go(to: place) } else { screens.path = [.search(.save(tag))] } }
                    }
                    ForEach(parts.saved.places.filter { $0.tag == nil }, id: \.place.key) { saved in Button(saved.name, systemImage: "star") { screens.go(to: saved.place) } }
                }
                .labelStyle(.iconOnly).font(.title3).tint(.primary).frame(width: 46, height: 46).background(.fill.tertiary, in: .circle)
            }
        }
        .staysCompact().padding(.horizontal, 16).padding(.top, 18).padding(.bottom, 4)
    }

    /// The trip under way, or for a few seconds the one that the rider has just ended.
    @ViewBuilder private var under: some View {
        if let following = parts.follower.current {
            let step = following.step(at: now, clock: clock)
            Button { screens.path = [.way] } label: {
                HStack(spacing: 12) {
                    StepWords(step: step)
                    Spacer(minLength: 0)
                    if let line = step.line { VehicleMark(line: line).frame(width: 34, height: 34) }
                }
                .padding(.vertical, 4).contentShape(.rect)
            }
            .tint(.primary).plainRow().accessibilityHint("Goes back to your trip")
        } else if let ended = screens.ended {
            HStack {
                Text("Trip ended").font(.title3.bold())
                Spacer()
                Button("Undo") {
                    screens.ended = nil
                    parts.follower.start(ended)
                    screens.path = [.way]
                }
                .fontWeight(.medium).buttonStyle(.bordered).buttonBorderShape(.capsule)
            }
            .padding(.vertical, 4).plainRow()
        }
    }

    @ViewBuilder private var lines: some View {
        if parts.keys.live == nil { link("Add live times", onSettings) }
        switch parts.whereabouts.leave {
        case .unasked: link("Show lines near me") { parts.whereabouts.ask() }
        case .refused: link("Show lines near me") { UIApplication.shared.open(URL(string: UIApplication.openSettingsURLString)!) }
        case .given:
            if let lines = screens.nearby {
                if lines.isEmpty { Text("Nothing leaves near here in the next hour and a half").foregroundStyle(.secondary).padding(.vertical, 12).plainRow() } else {
                    Axis().staysCompact().plainRow()
                    ForEach(lines, id: \.line.id) { near in
                        if !near.ways.isEmpty { LineRow(near: near, at: min(screens.ways[near.line.id] ?? 0, near.ways.count - 1), screens: screens, now: now, clock: clock).plainRow() }
                    }
                }
            }
        }
    }

    private func link(_ text: String, _ act: @escaping () -> Void) -> some View { Button(text, action: act).fontWeight(.medium).foregroundStyle(.tint).frame(minHeight: 32).plainRow() }
}

/// A line and its next half hour. A swipe turns it around.
private struct LineRow: View {
    let near: NearbyLine
    let at: Int
    let screens: Screens
    let now: Int
    let clock: Clock

    var body: some View {
        let way = near.ways[at], line = way.bus.isEmpty ? near.line : near.line.asBus, best = way.best(now), due = best ?? way.next.first
        Button { screens.path = [.line(near)] } label: {
            VStack(alignment: .leading, spacing: 0) {
                WordsAndCount {
                    LineAnd(line: line) { Text(toward(way, due)).multilineTextAlignment(.leading) }
                } count: {
                    if let due { Countdown(due: due, now: now, clock: clock) } else { Text("No set times").font(.subheadline.weight(.medium)) }
                }
                .frame(minHeight: 40)
                Group {
                    if line.replaces { Text(way.street.isEmpty ? "Replacement bus" : "Replacement bus on \(way.street)").foregroundStyle(.secondary) }
                    if !way.next.isEmpty { Strip(line: line, way: way, now: now, clock: clock).padding(.top, 2) }
                    if let gone = way.gone(now, best) { Text("\(clock.time(gone.at)) \(gone.gone.word)").foregroundStyle(.red).padding(.top, 4) }
                    if let trouble = near.trouble { Text(trouble.title).foregroundStyle(Color.warning).padding(.top, 4) }
                }
                .font(.footnote)
            }
            .padding(.vertical, 4).contentShape(.rect)
        }
        .tint(.primary)
        .swipeActions(edge: .trailing) { if near.ways.count > 1 { Button("Turn around", systemImage: "arrow.left.arrow.right") { withAnimation(.move) { screens.turn(near) } }.tint(.blue) } }
    }

    private func toward(_ way: Way, _ due: Due?) -> String { way.bus.isEmpty ? near.line.replaces ? list(way.ends.map(sign)) : due.map { sign($0.toward) } ?? "" : shortName(way.bus) }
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
