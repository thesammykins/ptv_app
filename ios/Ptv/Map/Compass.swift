import CoreLocation
import Observation
import SwiftUI

/// The part of a trip that the rider is on. The map does what they last chose for each.
enum Going: String { case onFoot, onBoard }

/// What's at the top of the map of a trip.
enum Up {
    case north, ahead, locked

    var label: String {
        switch self {
        case .north: "North up"
        case .ahead: "Turns with you"
        case .locked: "Locked"
        }
    }
}

/// Which way the phone faces, and what the rider has the map of their trip do about it.
@MainActor @Observable final class Compass: NSObject, CLLocationManagerDelegate {
    /// Whether the map stays as it was when they held the compass. That lasts for one trip.
    var isLocked = false
    /// Whether they have moved the map, so that it doesn't go along with them any more.
    var isMoved = false
    /// Which way is up on the map, in degrees clockwise from north. It can change with every frame.
    var heading = 0.0 { didSet { if isTurned != (abs(shorter(heading)) >= 1) { isTurned.toggle() } } }
    private(set) var isTurned = false
    /// Goes up when the map has to follow them again.
    private(set) var taps = 0
    /// Where the map turns with them.
    private var turning: Set<String> { didSet { kept.set(turning.sorted(), forKey: Self.key) } }

    /// In degrees clockwise from true north, or nil while the phone isn't sure.
    @ObservationIgnored private(set) var facing: Double?
    @ObservationIgnored var onFacing: () -> Void = {}
    /// Whether someone looks at a map that shows it.
    @ObservationIgnored var isWanted = false {
        didSet {
            if isWanted == oldValue { return }
            if isWanted { manager.startUpdatingHeading() } else {
                manager.stopUpdatingHeading()
                face(nil)
            }
        }
    }
    @ObservationIgnored private let manager = CLLocationManager()
    @ObservationIgnored private let kept: UserDefaults
    static let key = "compass"

    init(_ kept: UserDefaults) {
        self.kept = kept
        turning = Set(kept.stringArray(forKey: Self.key) ?? [Going.onFoot.rawValue])
        super.init()
        manager.delegate = self
        manager.headingFilter = 1
    }

    /// Whether this phone can tell which way it faces.
    private var works: Bool { CLLocationManager.headingAvailable() }

    func up(_ going: Going) -> Up { isLocked ? .locked : works && turning.contains(going.rawValue) ? .ahead : .north }

    /// What a tap puts up. North comes back first when it's the rider who has turned the map.
    func next(_ going: Going) -> Up { works && up(going) == .north && !(isMoved && isTurned) ? .ahead : .north }

    func tap(_ going: Going) {
        if isLocked { isLocked = false } else if works { if next(going) == .ahead { turning.insert(going.rawValue) } else { turning.remove(going.rawValue) } }
        taps += 1
    }

    func hold() {
        isLocked.toggle()
        if !isLocked { taps += 1 }
    }

    /// Goes by the top of the screen, whichever way up the phone is.
    func hold(_ way: UIInterfaceOrientation?) {
        // A screen on its left side is a phone on its right one.
        let now: CLDeviceOrientation = switch way {
        case .landscapeLeft: .landscapeRight
        case .landscapeRight: .landscapeLeft
        case .portraitUpsideDown: .portraitUpsideDown
        default: .portrait
        }
        if manager.headingOrientation != now { manager.headingOrientation = now }
    }

    private func face(_ way: Double?) {
        if way == facing { return }
        facing = way
        onFacing()
    }

    nonisolated func locationManager(_: CLLocationManager, didUpdateHeading new: CLHeading) {
        // Without leave to know where it is, a phone finds only magnetic north. In Victoria that's 8 to 13 degrees off.
        let way = new.trueHeading >= 0 ? new.trueHeading : new.magneticHeading + 11
        // An eighth of a turn is as good as another street.
        let isSure = (0...45).contains(new.headingAccuracy)
        MainActor.assumeIsolated { face(isSure ? way : nil) }
    }
}

/// The same angle, as the shorter way round from 0.
func shorter(_ degrees: Double) -> Double { degrees - 360 * (degrees / 360).rounded() }

/// Always points north. Its colours are fixed, because glass turns `.primary` and `.secondary` grey. A tap has the map turn with the rider or puts north up, and holding it keeps the map as it is.
struct CompassButton: View {
    let compass: Compass
    let going: Going
    @State private var isPressed = false
    @State private var ring = 0.0
    @Environment(\.accessibilityReduceMotion) private var isStill

    var body: some View {
        // A map that the rider has moved doesn't turn with them until they come back to it.
        let up = compass.up(going) == .ahead && compass.isMoved ? .north : compass.up(going), isLocked = up == .locked
        ZStack {
            Circle().fill(isLocked ? Color(.label) : up == .ahead ? Color.accentColor.opacity(0.22) : .clear).padding(5)
            Needle(compass: compass, isLocked: isLocked, isTinted: up == .ahead)
            Image(decorative: "locked").font(.system(size: 17, weight: .medium)).foregroundStyle(Color.item).opacity(isLocked ? 1 : 0).scaleEffect(isLocked ? 1 : 0.4)
            Circle().trim(from: 0, to: ring).stroke(Color.accentColor, style: StrokeStyle(lineWidth: 3, lineCap: .round)).rotationEffect(.degrees(-90)).padding(2.5).opacity(isPressed ? 1 : 0)
        }
        .animation(isStill ? nil : .snappy(duration: 0.3), value: up)
        .frame(width: 48, height: 48).contentShape(.rect)
        .scaleEffect(isPressed && !isStill ? 1.12 : 1).animation(.snappy(duration: 0.25), value: isPressed)
        .onTapGesture { compass.tap(going) }
        .onLongPressGesture(minimumDuration: Self.hold) { compass.hold() } onPressingChanged: { pressed in
            isPressed = pressed
            // It fills for as long as they have to hold it, and a tap is over before it starts.
            if pressed { withAnimation(.linear(duration: Self.hold - 0.08).delay(0.08)) { ring = 1 } } else { withTransaction(\.disablesAnimations, true) { ring = 0 } }
        }
        .sensoryFeedback(.selection, trigger: compass.taps)
        .sensoryFeedback(.impact(weight: .medium), trigger: compass.isLocked)
        .accessibilityElement().accessibilityAddTraits(.isButton).accessibilityLabel("Compass").accessibilityValue(up.label)
        .accessibilityHint(isLocked ? "Unlocks" : compass.next(going) == .ahead ? "Turns the map with you" : "Puts north up")
        .accessibilityAction { compass.tap(going) }
        .accessibilityAction(named: isLocked ? "Unlock" : "Lock") { compass.hold() }
    }

    private static let hold = 0.5
}

/// Turns with the map, so it's a view of its own.
private struct Needle: View {
    let compass: Compass
    let isLocked: Bool
    let isTinted: Bool

    var body: some View {
        ZStack {
            Group {
                Tip(tip: 9.5, base: 24, half: 6).fill(Self.red)
                Tip(tip: 9.5, base: 24, half: 6).fill(isTinted ? Self.south : Color(.secondaryLabel)).rotationEffect(.degrees(180))
            }
            .opacity(isLocked ? 0 : 1).scaleEffect(isLocked ? 0.3 : 1)
            // North is all that's left of it on a locked one.
            Tip(tip: 1, base: 7, half: 4.5).fill(Self.red).opacity(isLocked ? 1 : 0)
        }
        .rotationEffect(.degrees(-compass.heading))
    }

    /// People know a compass by its red end.
    private static let red = Color(red: 0.9, green: 0.22, blue: 0.17)
    /// Has to show on the tint.
    private static let south = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(red: 0.81, green: 0.89, blue: 1, alpha: 1) : UIColor(red: 0.04, green: 0.31, blue: 0.68, alpha: 1) })

    /// Points up from `base` to `tip`, which are points from the top.
    private struct Tip: Shape {
        let tip: CGFloat
        let base: CGFloat
        let half: CGFloat

        func path(in room: CGRect) -> Path {
            Path { path in
                path.addLines([CGPoint(x: room.midX, y: tip), CGPoint(x: room.midX + half, y: base), CGPoint(x: room.midX - half, y: base)])
                path.closeSubpath()
            }
        }
    }
}

/// Says what's up for a moment after that changes, or after another tap.
struct CompassWords: View {
    let up: Up
    let taps: Int
    @State private var shows = false
    @Environment(\.accessibilityReduceMotion) private var isStill

    var body: some View {
        Text(up.label).font(.plex(.subheadline, .semibold)).lineLimit(1).foregroundStyle(Color.item).padding(.horizontal, 14).frame(minHeight: 34).background(Color(.label), in: .capsule)
            .opacity(shows ? 1 : 0).offset(x: shows || isStill ? 0 : 14).allowsHitTesting(false).accessibilityHidden(true)
            .task(id: shows) { if shows, (try? await Task.sleep(for: .seconds(1.5))) != nil { withAnimation(.easeOut(duration: 0.2)) { shows = false } } }
            .onChange(of: [up.label, "\(taps)"]) {
                AccessibilityNotification.Announcement(up.label).post()
                withAnimation(.snappy(duration: 0.25)) { shows = true }
            }
    }
}
