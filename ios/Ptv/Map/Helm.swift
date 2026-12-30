import MapKit

/// Something that goes to 0 as fast as it can without going past it, from wherever it is and at the speed that it has.
private struct Spring {
    var value = 0.0
    private var speed = 0.0

    mutating func ease(_ time: Double, _ pace: Double) {
        let (x, push) = (value, speed + pace * value), left = exp(-pace * time)
        value = (x + push * time) * left
        speed = (speed - pace * push * time) * left
    }

    func isDone(_ close: Double) -> Bool { abs(value) < close && abs(speed) < close * 4 }
}

/// Moves the map of a trip. What it follows, how close it is and which way is up can all change while it's still on its way.
/// Apple's own `.followWithHeading` has the rider in the middle and only knows Apple's own dot.
@MainActor final class Helm: NSObject {
    struct Aim: Equatable {
        /// What it follows, and where on the screen that has to be.
        var at: MKMapPoint
        var on: CGPoint
        /// How many map points there are to each of the screen's.
        var scale: Double
        var heading: Double

        static func == (a: Aim, b: Aim) -> Bool { a.at.x == b.at.x && a.at.y == b.at.y && a.on == b.on && a.scale == b.scale && a.heading == b.heading }
    }

    private unowned let map: MKMapView
    /// Nil while it doesn't move the map.
    private(set) var aim: Aim?
    /// How far each part still has to go. What it follows moves by `x` and `y`, and `right` and `down` are how far that is from its place on the screen.
    private var x = Spring(), y = Spring(), right = Spring(), down = Spring(), zoom = Spring(), turn = Spring()
    private var link: CADisplayLink?
    private var last = 0.0
    /// MapKit takes in a new size or new margins a moment later, so until then it has to be told again.
    private var until = 0.0
    /// How far away the camera is for each metre that the map shows from top to bottom. A phone on its side has a lower map, so it comes closer.
    private var lens = 1.0
    /// Gets where what it follows is now, for each frame.
    var onMove: (MKMapPoint) -> Void = { _ in }
    var onRest: () -> Void = {}

    init(_ map: MKMapView) { self.map = map }

    var isMoving: Bool { link != nil }

    /// Where the map is now, going by what's in the middle of the part that shows.
    var now: Aim {
        let room = map.bounds.inset(by: map.layoutMargins), middle = CGPoint(x: room.midX, y: room.midY), point = { [map] (x: CGFloat) in MKMapPoint(map.convert(CGPoint(x: middle.x + x, y: middle.y), toCoordinateFrom: map)) }
        let (a, b) = (point(-50), point(50))
        return Aim(at: point(0), on: middle, scale: hypot(b.x - a.x, b.y - a.y) / 100, heading: map.camera.heading)
    }

    func go(to next: Aim, isStill: Bool) {
        if next == aim { return }
        if !isMoving {
            let now = now
            // Just after the map has had another size, the two don't belong together.
            if lens == 1 || CACurrentMediaTime() > until { lens = map.camera.centerCoordinateDistance * MKMapPointsPerMeterAtLatitude(now.at.coordinate.latitude) / now.scale / map.bounds.height }
            if aim == nil {
                (x, y, right, down, zoom, turn) = (Spring(), Spring(), Spring(), Spring(), Spring(), Spring())
                // Where what it follows is on the screen now.
                let way = CGPoint(x: (next.at.x - now.at.x) / now.scale, y: (next.at.y - now.at.y) / now.scale).turned(-now.heading)
                aim = Aim(at: next.at, on: CGPoint(x: now.on.x + way.x, y: now.on.y + way.y), scale: now.scale, heading: now.heading)
            }
        }
        let was = aim ?? next
        aim = next
        if isStill { (x, y, right, down, zoom, turn) = (Spring(), Spring(), Spring(), Spring(), Spring(), Spring()) } else {
            x.value += was.at.x - next.at.x
            y.value += was.at.y - next.at.y
            right.value += was.on.x - next.on.x
            down.value += was.on.y - next.on.y
            zoom.value += log(was.scale / next.scale)
            turn.value = shorter(turn.value + was.heading - next.heading)
        }
        start()
    }

    /// Leaves the map as it is.
    func stop() {
        aim = nil
        link?.invalidate()
        link = nil
    }

    /// Goes on for a moment, because the map has just had another size or other margins.
    func settle() {
        until = CACurrentMediaTime() + 0.5
        if aim != nil { start() }
    }

    private func start() {
        if link != nil { return }
        last = CACurrentMediaTime()
        link = CADisplayLink(target: self, selector: #selector(tick))
        link?.add(to: .main, forMode: .common)
    }

    @objc private func tick(_ link: CADisplayLink) {
        guard let aim else { return stop() }
        // One late frame shouldn't make it jump.
        let time = min(max(0, link.targetTimestamp - last), 0.05)
        last = link.targetTimestamp
        for part in [\Helm.x, \.y, \.right, \.down, \.zoom] { self[keyPath: part].ease(time, 10.5) }
        turn.ease(time, 13)
        let isDone = x.isDone(aim.scale / 5) && y.isDone(aim.scale / 5) && right.isDone(0.2) && down.isDone(0.2) && zoom.isDone(0.001) && turn.isDone(0.05)
        if isDone { (x, y, right, down, zoom, turn) = (Spring(), Spring(), Spring(), Spring(), Spring(), Spring()) }
        place(aim)
        let late = CACurrentMediaTime() - until
        if isDone, late > 0 && isThere(aim) || late > 3 {
            self.link?.invalidate()
            self.link = nil
            onRest()
        }
    }

    /// Whether the map shows what it was told to. After a turn of the screen an iPad needs longer than an iPhone for that.
    private func isThere(_ aim: Aim) -> Bool {
        let at = map.convert(aim.at.coordinate, toPointTo: map)
        return abs(now.scale / aim.scale - 1) < 0.02 && hypot(at.x - aim.on.x, at.y - aim.on.y) < 2
    }

    private func place(_ aim: Aim) {
        let at = MKMapPoint(x: aim.at.x + x.value, y: aim.at.y + y.value), scale = aim.scale * exp(zoom.value), heading = aim.heading + turn.value
        let room = map.bounds.inset(by: map.layoutMargins), way = CGPoint(x: room.midX - aim.on.x - right.value, y: room.midY - aim.on.y - down.value).turned(heading)
        let middle = MKMapPoint(x: at.x + way.x * scale, y: at.y + way.y * scale).coordinate
        onMove(at)
        map.camera = MKMapCamera(lookingAtCenter: middle, fromDistance: lens * map.bounds.height * scale / MKMapPointsPerMeterAtLatitude(middle.latitude), pitch: 0, heading: heading - 360 * floor(heading / 360))
    }
}

private extension CGPoint {
    /// The same step after a turn of this many degrees clockwise.
    func turned(_ degrees: Double) -> CGPoint {
        let (sin, cos) = (sin(degrees * .pi / 180), cos(degrees * .pi / 180))
        return CGPoint(x: x * cos - y * sin, y: x * sin + y * cos)
    }
}
