import SwiftUI

/// The whole app.
struct RootView: View {
    let parts: Parts
    @State private var screens = Screens()
    @State private var now: Int
    @State private var tries = 0
    @Environment(\.scenePhase) private var phase
    private let clock = Clock()

    init(parts: Parts) {
        self.parts = parts
        _now = State(initialValue: parts.now())
    }

    var body: some View {
        ZStack {
            Color.ground.ignoresSafeArea()
            switch parts.timetables.state {
            case .ready(let planner, let opened): Rooms(parts: parts, planner: planner, opened: opened, screens: screens, now: now, clock: clock)
            case let state:
                TimetableScreen(state: state) { parts.timetables.allowed = $0 } onRetry: { tries += 1 }
                    .onAppear {
                        // What the screens hold belongs to the planner that stopped.
                        screens = Screens()
                        parts.follower.stop()
                    }
            }
        }
        .task(id: Attempt(number: tries, isShown: phase != .background, connection: parts.internet.changes, allowed: parts.timetables.allowed)) {
            // A trip that can still be brought back needs the timetable it came from.
            if phase != .background { await parts.timetables.refresh(parts.internet, isBusy: parts.follower.current != nil || screens.ended != nil || screens.top != .near) }
        }
        .task {
            while !Task.isCancelled {
                now = parts.now()
                try? await Task.sleep(for: .seconds(5))
            }
        }
    }
}

/// What a try at getting the timetable goes by. Whenever that changes, it stops and another starts.
private struct Attempt: Hashable {
    let number: Int
    let isShown: Bool
    let connection: Int
    let allowed: Loaded?
}

/// How wide the screens are when the map is beside them.
private let pane: CGFloat = 344

/// One map behind every screen, the sheet that the screens are on, and what floats over both.
private struct Rooms: View {
    let parts: Parts
    let planner: Planner
    let opened: Opened
    let screens: Screens
    let now: Int
    let clock: Clock
    @Namespace private var names
    @Environment(\.accessibilityReduceMotion) private var isStill
    @Environment(\.isLarge) private var isLarge
    @State private var window: Window?
    @State private var sights: Sights?
    /// How high the last map was, so that it doesn't jump while the sheet covers it.
    @State private var lastMap: CGFloat = 214
    @State private var floats: CGFloat = 0
    @State private var showsSettings = false
    @State private var showsOthers = false

    private struct Window: Equatable {
        let size: CGSize
        let sides: EdgeInsets
    }

    private var space: Namespace.ID? { isStill ? nil : names }
    private var following: Following? { parts.follower.current }
    /// Whether the map goes beside the screens. Large text needs all the room there is.
    private var isWide: Bool { !isLarge && window?.size.width ?? 0 >= 600 }

    var body: some View {
        // Everything is over a view of its own, because a screen that goes on behind the keyboard would push the others up.
        Color.clear.overlay(alignment: .topLeading) {
            if let window {
                let isTall = !isLarge && window.size.height >= 640, hasMap = isWide || isTall, stacks = isTall && !isWide, map = stacks ? screens.top.map : 0
                ZStack(alignment: .topLeading) {
                    if hasMap { Ground(sights: sights, covered: covered(window)).ignoresSafeArea() }
                    sheet(window, map)
                    pages { screen in screen.isSearch ? 10 : screen.isTrips ? 4 : stacks && screen.map > 0 ? screen.map + 10 : 68 }.frame(maxWidth: isWide ? pane : .infinity).environment(\.isTall, isTall).environment(\.isWide, isWide)
                }
            }
        }
        .background { Color.clear.onGeometryChange(for: Window.self) { Window(size: $0.size, sides: $0.safeAreaInsets) } action: { window = $0 }.ignoresSafeArea(.keyboard) }
        .overlay(alignment: .top) { tools }
        .overlay(alignment: .bottomLeading) { floating }
        .overlay(alignment: .leading) { if screens.top != .near { swipe } }
        .sheet(isPresented: $showsSettings) { SettingsSheet(parts: parts, opened: opened) { place in withAnimation(.move) { screens.open(.trips(Journey(to: place))) } } }
        .sheet(isPresented: $showsOthers) { if let following { OtherWays(following: following, now: now, clock: clock) { way in withAnimation(.move) { parts.follower.take(way) } } } }
        .task(id: following == nil) {
            while parts.follower.current != nil, !Task.isCancelled {
                await parts.follower.refresh()
                try? await Task.sleep(for: .seconds(30))
            }
        }
        .task(id: screens.ended) {
            guard screens.ended != nil, (try? await Task.sleep(for: .seconds(8))) != nil else { return }
            withAnimation(.move) { screens.ended = nil }
        }
        // Lines from the last timetable mean nothing to this one.
        .onChange(of: ObjectIdentifier(planner)) { screens.nearby = nil }
        .onChange(of: following == nil) { if following == nil, screens.top == .way { withAnimation(.move) { screens.back() } } }
        .task(id: screens.top.map) {
            if screens.top.map > 0 { return lastMap = screens.top.map }
            // The last line stays on the map until the sheet has covered it.
            if !isWide, (try? await Task.sleep(for: .seconds(0.7))) != nil { sights = nil }
        }
        .sensoryFeedback(.success, trigger: following?.to.key) { $1 != nil }
    }

    private func covered(_ window: Window) -> EdgeInsets {
        if isWide { return EdgeInsets(top: window.sides.top, leading: window.sides.leading + pane, bottom: window.sides.bottom, trailing: window.sides.trailing) }
        return EdgeInsets(top: window.sides.top + 44, leading: 0, bottom: window.size.height + window.sides.bottom - lastMap, trailing: 0)
    }

    private func sheet(_ window: Window, _ map: CGFloat) -> some View {
        HStack(spacing: 0) {
            UnevenRoundedRectangle(topLeadingRadius: map > 0 ? 30 : 0, bottomTrailingRadius: isWide ? 30 : 0, topTrailingRadius: map > 0 || isWide ? 30 : 0)
                .fill(Color.ground)
                .padding(.top, map > 0 ? window.sides.top + map : 0)
                .frame(maxWidth: isWide ? window.sides.leading + pane : .infinity)
            if isWide { Spacer(minLength: 0) }
        }
        .ignoresSafeArea().animation(isStill ? nil : .slow, value: map)
    }

    /// A screen keeps its own place while it goes, so that what it shares with the next one has somewhere to come from.
    private func pages(above: @escaping (Screen) -> CGFloat) -> some View {
        ZStack(alignment: .top) {
            NearbyScreen(parts: parts, planner: planner, screens: screens, space: space, now: now, clock: clock, sights: $sights) { showsSettings = true }
                .safeAreaPadding(.bottom, floats).padding(.top, 10).ignoresSafeArea(.keyboard)
                .allowsHitTesting(screens.top == .near).accessibilityHidden(screens.top != .near)
            Group {
                switch screens.top {
                case .near: EmptyView()
                case .line(let near, let way): LineScreen(parts: parts, planner: planner, screens: screens, near: screens.latest(near), at: way, space: space, now: now, clock: clock, sights: $sights).padding(.top, above(screens.top)).transition(.stays)
                case .way: if let following { WayScreen(parts: parts, following: following, space: space, lastCount: screens.lastCount, now: now, clock: clock, sights: $sights).padding(.top, above(.way)).transition(screens.lastCount == nil && !isStill ? .comes : .stays) }
                case .search(let search): SearchScreen(parts: parts, planner: planner, screens: screens, search: search).padding(.top, above(screens.top)).transition(.opacity)
                case .trips(let journey): TripsScreen(parts: parts, planner: planner, opened: opened, screens: screens, journey: journey, now: now, clock: clock).padding(.top, above(screens.top)).transition(isStill ? .opacity : .comes)
                }
            }
            .safeAreaPadding(.bottom, floats)
        }
    }

    /// The way back, and where the trip under way ends.
    private var tools: some View {
        HStack(spacing: 16) {
            if screens.top != .near, !screens.top.isSearch {
                Button("Back", systemImage: "chevron.left") { withAnimation(.move) { screens.back() } }
                    .labelStyle(.iconOnly).font(.title3.weight(.semibold)).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
                    .transition(.opacity)
            }
            Spacer(minLength: 0)
            if screens.top == .way, let following, isPartWay(following) { Goal(name: following.destination, at: following.itinerary.arrive, was: following.change?.was, now: now, clock: clock).transition(.opacity) }
        }
        .staysCompact().padding(.horizontal, edge).padding(.top, 4)
    }

    /// Whether more comes after this ride. Until then the card says where the rider gets off, which is as good as there.
    private func isPartWay(_ following: Following) -> Bool {
        let trip = following.itinerary, ride = trip.rides.first { now < $0.arrive }
        return now < trip.arrive && trip.bused == nil && (ride == nil || trip.stages.last?.ride != ride || following.change != nil)
    }

    @ViewBuilder private var floating: some View {
        let isLow = (window?.sides.bottom ?? 0) > 0
        GlassEffectContainer(spacing: 8) {
            VStack(spacing: 8) {
                if let ended = screens.ended, !screens.isChoosing {
                    HStack {
                        Text("Trip ended").font(.body.weight(.medium))
                        Spacer()
                        Button("Undo") {
                            withAnimation(.move) {
                                screens.ended = nil
                                parts.follower.start(ended)
                                screens.openWay(on: ended.itinerary.rides.first { now < $0.arrive }?.line)
                            }
                        }
                        .fontWeight(.semibold)
                    }
                    .padding(.horizontal, 20).frame(minHeight: 56).glassEffect(.regular, in: .capsule).transition(.opacity)
                }
                if let following, !screens.isChoosing, screens.top != .way, !screens.top.isSearch {
                    WayBar(following: following, now: now, clock: clock) { line in withAnimation(.move) { screens.openWay(on: line) } }
                }
                switch screens.top {
                case .near: Dock(saved: parts.saved, screens: screens) { showsSettings = true }.glassEffectID("find", in: names)
                case .search(let search): SearchField(screens: screens, question: search.question).glassEffectID("find", in: names)
                case .way: if let following { ending(following) }
                default: EmptyView()
                }
            }
        }
        .padding(.horizontal, edge).padding(.bottom, isLow && !screens.top.isSearch ? -6 : 10)
        .staysCompact().frame(maxWidth: isWide ? pane : .infinity)
        .onGeometryChange(for: CGFloat.self, of: \.size.height) { floats = $0 }
    }

    private func ending(_ following: Following) -> some View {
        let isOver = now >= following.itinerary.arrive && following.itinerary.bused == nil
        return HStack(spacing: 8) {
            Spacer()
            if !isOver, following.ways(now).count > 1 { Button("Other ways") { showsOthers = true } }
            Button(isOver ? "Done" : "End trip") {
                withAnimation(.move) {
                    if !isOver { screens.ended = following }
                    parts.follower.stop()
                }
            }
        }
        .fontWeight(.semibold).buttonStyle(.glass).controlSize(.large)
    }

    /// A swipe from the edge goes back, as it does everywhere else on an iPhone.
    private var swipe: some View {
        Color.clear.frame(width: 18).contentShape(.rect).ignoresSafeArea()
            .gesture(DragGesture(minimumDistance: 12).onEnded { if $0.predictedEndTranslation.width > 100 { withAnimation(.move) { screens.back() } } })
            .accessibilityHidden(true)
    }
}

private extension Screen {
    var isSearch: Bool { if case .search = self { true } else { false } }
    var isTrips: Bool { if case .trips = self { true } else { false } }
}

private extension AnyTransition {
    /// For a screen whose parts come from the last one, or in around them.
    static var stays: AnyTransition { .asymmetric(insertion: .identity, removal: .goes) }
    static var comes: AnyTransition { .asymmetric(insertion: .opacity.combined(with: .offset(x: 32)), removal: .goes) }
}

/// Where the trip ends and when, after when it would have before the trip changed.
private struct Goal: View {
    let name: String
    let at: Int
    let was: Int?
    let now: Int
    let clock: Clock

    var body: some View {
        HStack(spacing: 10) {
            Text(name).lineLimit(1)
            if let was, clock.time(was) != clock.time(at) { Text(clock.time(was)).strikethrough().foregroundStyle(.secondary).accessibilityLabel("was \(clock.time(was))") }
            Text(clock.on(at, now: now)).fontWeight(.semibold)
        }
        .font(.subheadline).monospacedDigit().padding(.horizontal, 18).frame(minHeight: 48).glassEffect(.regular, in: .capsule).accessibilityElement(children: .combine)
    }
}
