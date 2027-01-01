import SwiftUI
import WidgetKit

/// The whole app.
struct RootView: View {
    let parts: Parts
    @State private var screens = Screens()
    @State private var now: Int
    @State private var tries = 0
    @State private var invitation: Invitation?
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
            case .ready(let planner, let opened): Rooms(parts: parts, planner: planner, opened: opened, screens: screens, invitation: $invitation, now: now, clock: clock)
            case let state:
                TimetableScreen(state: state) { parts.timetables.allowed = $0 } onRetry: { tries += 1 }
                    .onAppear {
                        // What the screens hold belongs to the planner that stopped.
                        screens = Screens()
                        parts.follower.stop()
                    }
                    // The server may have the timetable that this phone is missing.
                    .sheet(item: $invitation) { JoinSheet(server: parts.server, invitation: $0) { tries += 1 } }
            }
        }
        .task(id: Attempt(number: tries, isShown: phase != .background, connection: parts.internet.changes, allowed: parts.timetables.allowed)) {
            // A trip that can still be brought back needs the timetable it came from.
            if phase != .background { await parts.timetables.refresh(parts.internet, isBusy: parts.follower.current != nil || screens.ended != nil || !screens.path.isEmpty) }
        }
        .onChange(of: phase) {
            parts.whereabouts.isSeen = phase != .background
            // They take what the first screen has just heard, and the rider may have moved house.
            if phase == .background { WidgetCenter.shared.reloadAllTimelines() }
        }
        .task(id: phase == .background) {
            while phase != .background, !Task.isCancelled {
                now = parts.now()
                try? await Task.sleep(for: .seconds(5))
            }
        }
        .task(id: parts.push.reason) { await parts.push.tell() }
        // The page behind a server's invitation opens the app with one, an alert in ntfy with another, and a widget with the third.
        .onOpenURL { link in
            if let found = Invitation(link.absoluteString) { invitation = found }
            if let line = parts.follows.lines.first(where: { link.absoluteString == "ptv://line?id=\($0.line.id)" }) { parts.watcher.tapped = .followed(line, nil) }
            switch WidgetLink(link) {
            case .line(let line, let direction)?:
                screens.directions[line.line.id] = direction
                parts.watcher.tapped = .followed(line, nil)
            case .trips(let to, let fromOther, let name)?:
                guard let place = parts.saved.place(to) else { return parts.watcher.tapped = .search(.save(to)) }
                screens.journey = Journey(from: fromOther ? parts.saved.place(to.other) : nil, to: place, shown: name)
                parts.watcher.tapped = .trips
            case nil: break
            }
        }
        .font(.plex(.body))
    }
}

/// What a try at getting the timetable goes by. Whenever that changes, it stops and another starts.
private struct Attempt: Hashable {
    let number: Int
    let isShown: Bool
    let connection: Int
    let allowed: Loaded?
}

/// The map, and the sheet that everything else is on. In a wide window the sheet is beside the map, as in Apple's own Maps.
private struct Rooms: View {
    let parts: Parts
    let planner: Planner
    let opened: Opened
    @Bindable var screens: Screens
    @Binding var invitation: Invitation?
    let now: Int
    let clock: Clock
    @Environment(\.isLarge) private var isLarge
    @Environment(\.scenePhase) private var phase
    @State private var window: Window?
    @State private var sights: Sights?
    @State private var aims = 0
    @State private var showsSettings = false
    @ScaledMetric(relativeTo: .body) private var field = 46

    private struct Window: Equatable {
        let size: CGSize
        let sides: EdgeInsets

        /// With what's behind the clock and the home bar.
        var whole: CGSize { CGSize(width: size.width + sides.leading + sides.trailing, height: size.height + sides.top + sides.bottom) }
    }

    private var following: Following? { parts.follower.current }
    private var isWide: Bool { window?.size.width ?? 0 >= 600 }
    /// How wide the sheet is beside the map. Large text needs more.
    private var pane: CGFloat { isLarge ? min(560, (window?.size.width ?? 0) * 0.6) : 375 }

    var body: some View {
        ZStack {
            Ground(sights: sights, city: parts.city, compass: parts.compass, up: sights?.going.map(parts.compass.up), near: lines, path: screens.path, covered: covered, size: window?.whole ?? .zero, aims: aims + parts.compass.taps, now: now, isSeen: phase != .background, onTouch: touch).ignoresSafeArea()
            Color.clear.onGeometryChange(for: Window.self) { Window(size: $0.size, sides: $0.safeAreaInsets) } action: { window = $0 }.ignoresSafeArea(.keyboard)
        }
        .background { looks }
        .overlay(alignment: .topTrailing) { tools }
        .overlay(alignment: .topLeading) {
            if isWide { stack.frame(width: pane).clipShape(.rect(cornerRadius: 34)).glassEffect(.regular, in: .rect(cornerRadius: 34)).padding(.leading, 10).padding(.vertical, 6) }
        }
        .sheet(isPresented: Binding { window != nil && !isWide } set: { _ in }) {
            stack.presentationDetents(Set(Height.allCases.map(detent)), selection: Binding { detent(screens.height) } set: { chosen in screens.height = Height.allCases.first { detent($0) == chosen } ?? .half })
                .presentationBackgroundInteraction(.enabled(upThrough: Self.half)).interactiveDismissDisabled()
        }
        .task(id: following == nil) { await parts.keeper.run() }
        // It goes on behind the other screens, because a line that's open gets its times from here too.
        .task(id: [parts.whereabouts.here.hashValue, parts.keys.live.hashValue, parts.hasLiveTimes.hashValue, ObjectIdentifier(planner).hashValue, (phase == .background).hashValue]) {
            while phase != .background, let here = parts.whereabouts.here, !Task.isCancelled {
                if let near = try? await parts.timetables.ask(planner, { try await $0.near(Near(lat: here.lat, lon: here.lon, now: parts.now())) }) {
                    withAnimation(.move) { screens.nearby = near.lines }
                    NearNews(at: parts.now(), here: here, near: near, live: near.lines.isEmpty || parts.feeds.isAnswering).keep()
                }
                try? await Task.sleep(for: .seconds(30))
            }
        }
        .task(id: Looked(area: parts.city.area, buses: buses, planner: ObjectIdentifier(planner), hasLiveTimes: parts.hasLiveTimes, key: parts.keys.live, isShown: phase != .background)) {
            if phase != .background { await parts.city.watch(parts, planner, always: buses) }
        }
        .task(id: screens.ended) {
            guard screens.ended != nil, (try? await Task.sleep(for: .seconds(8))) != nil else { return }
            withAnimation(.move) { screens.ended = nil }
        }
        .onChange(of: parts.stepFree) { screens.ended = nil }
        // Lines from the last timetable mean nothing to this one.
        .onChange(of: ObjectIdentifier(planner)) { screens.nearby = nil }
        .onChange(of: following == nil) {
            parts.compass.isLocked = false
            if following == nil, screens.top == .way { screens.path = [] }
        }
        // The widget needs to know. The rider's own questions come first.
        .task(id: [parts.saved.place(.home).hashValue, parts.saved.place(.work).hashValue, ObjectIdentifier(planner).hashValue]) { if (try? await Task.sleep(for: .seconds(5))) != nil { await parts.learn(planner, opened) } }
        // A newer timetable can have other works in it, and the rider may have changed what iOS allows.
        .task(id: Watched(lines: parts.follows.lines, travel: parts.follows.travel, planner: ObjectIdentifier(planner), isShown: phase != .background)) {
            await parts.watcher.check()
            await parts.watcher.plan()
        }
        .onChange(of: parts.watcher.tapped, initial: true) {
            guard let line = parts.watcher.tapped else { return }
            (parts.watcher.tapped, showsSettings) = (nil, false)
            screens.show(line)
        }
        // The card on the lock screen was tapped.
        .onOpenURL { link in
            guard link == WayCard.link, following != nil else { return }
            showsSettings = false
            screens.show(.way)
        }
        .sensoryFeedback(.success, trigger: following?.to.key) { $1 != nil }
    }

    /// What the alerts go by.
    private struct Watched: Hashable {
        let lines: [FollowedLine]
        let travel: Travel
        let planner: ObjectIdentifier
        let isShown: Bool
    }

    /// What the map's vehicles go by.
    private struct Looked: Hashable {
        let area: Area?
        let buses: [String]
        let planner: ObjectIdentifier
        let hasLiveTimes: Bool
        let key: String?
        let isShown: Bool
    }

    private var lines: [Line] { screens.nearby?.map(\.line) ?? [] }
    /// The bus lines whose vehicles matter wherever they are.
    private var buses: [String] {
        let open: [Line] = screens.path.compactMap { if case .service(let service) = $0 { service.line } else if case .running(let line) = $0 { line } else { nil } }
        return Set((lines + open).filter { $0.kind == .bus }.map(\.id)).sorted()
    }

    /// A tap on the map opens what's there. On a trip, the map is only about that.
    private func touch(_ what: Touched) {
        switch screens.top { case .way, .trips, .search: return; default: break }
        switch what {
        case .services(let all): screens.path.append(all.count == 1 ? .service(all[0]) : .services(all))
        case .line(let line): if screens.top != .running(line) { screens.path.append(.running(line)) }
        case .nothing: if !screens.path.isEmpty { screens.path.removeLast() }
        }
    }

    private static let half = PresentationDetent.fraction(0.52)

    private func detent(_ height: Height) -> PresentationDetent {
        switch height {
        case .low: .height(low)
        case .half: Self.half
        case .full: .large
        }
    }

    /// Room for the field alone, or for the bar at the top of a screen and what matters most on it.
    private var low: CGFloat { min(field, 72) + 38 + (screens.top == nil ? 0 : max(0, screens.head - 14)) }

    /// What the sheet hides of the map. A full one hides it all, so the map stays as it was.
    private var covered: EdgeInsets {
        guard let window else { return EdgeInsets() }
        if isWide { return EdgeInsets(top: window.sides.top, leading: window.sides.leading + 10 + pane, bottom: window.sides.bottom, trailing: window.sides.trailing) }
        return EdgeInsets(top: window.sides.top, leading: 0, bottom: screens.height == .low ? low + 6 : (window.size.height + window.sides.bottom) * 0.52, trailing: 0)
    }

    /// A trip under way matters more than what else leaves near the rider. The other screens say for themselves what to show.
    @ViewBuilder private var looks: some View {
        if screens.top == nil || screens.top == .way {
            if let following { RideSights(parts: parts, following: following, now: now, sights: $sights) } else {
                Color.clear.onChange(of: parts.whereabouts.here, initial: true) { sights = parts.whereabouts.here.map { Sights(about: "near", rider: $0, look: [$0], least: 3_300) } }
            }
        }
    }

    private var stack: some View {
        NavigationStack(path: $screens.path) {
            NearbyScreen(parts: parts, planner: planner, screens: screens, now: now, clock: clock) { showsSettings = true }.onSheet()
                .navigationDestination(for: Screen.self) { screen in
                    Group {
                        switch screen {
                        case .line(let near): LineScreen(parts: parts, planner: planner, screens: screens, near: screens.latest(near), direction: screens.directions[near.line.id], now: now, clock: clock, sights: $sights) { showsSettings = true }
                        case .followed(let followed, let said): FollowedScreen(parts: parts, planner: planner, screens: screens, followed: followed, said: said, now: now, clock: clock, sights: $sights) { showsSettings = true }
                        case .service(let service): ServiceScreen(parts: parts, planner: planner, screens: screens, service: service, now: now, clock: clock, sights: $sights)
                        case .services(let all): ServiceList(parts: parts, planner: planner, screens: screens, services: all, now: now, clock: clock, sights: $sights) { showsSettings = true }
                        case .running(let line): ServiceList(parts: parts, planner: planner, screens: screens, line: line, services: parts.city.running(on: line), now: now, clock: clock, sights: $sights) { showsSettings = true }
                        case .way: if let following { WayScreen(parts: parts, following: following, screens: screens, now: now, clock: clock) }
                        case .search(let search): SearchScreen(parts: parts, planner: planner, screens: screens, search: search)
                        case .trips: if let journey = screens.journey { TripsScreen(parts: parts, planner: planner, opened: opened, screens: screens, journey: journey, now: now, clock: clock, sights: $sights) }
                        }
                    }
                    .onSheet()
                }
        }
        .sheet(isPresented: $showsSettings) { SettingsSheet(parts: parts, opened: opened, clock: clock, invitation: $invitation) { screens.go(to: $0) } onLine: { screens.show(.followed($0, nil)) } }
        .sheet(item: showsSettings ? .constant(nil) : $invitation) { JoinSheet(server: parts.server, invitation: $0) {} }
    }

    private var tools: some View {
        HStack(alignment: .bottom, spacing: 10) {
            if let going = sights?.going { CompassWords(up: parts.compass.up(going), taps: parts.compass.taps).frame(height: 48) }
            VStack(spacing: 0) {
                Button("Settings", image: .settings) { showsSettings = true }.frame(width: 48, height: 48).contentShape(.rect)
                Button("Back to where I am", image: .here) { if parts.whereabouts.leave == .unasked { parts.whereabouts.ask() } else { aims += 1 } }.frame(width: 48, height: 48).contentShape(.rect)
                if let going = sights?.going { CompassButton(compass: parts.compass, going: going).transition(.opacity) }
            }
            .labelStyle(.iconOnly).font(.title3).buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule)
        }
        .dynamicTypeSize(...DynamicTypeSize.xxxLarge).padding(.trailing, 14).padding(.top, 4).animation(.move, value: sights?.going == nil)
    }
}
