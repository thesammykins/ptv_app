import MapKit
import SwiftUI

/// What the rider touched on the map.
enum Touched {
    /// One vehicle, or several that a finger covers.
    case services([Service])
    case line(Line)
    case nothing
}

/// The map that everything else is on, with every line and what's running on them. It takes up the whole screen, and what
/// matters stays in the part that shows. SwiftUI's own map draws each vehicle as a view of its own, and can't say how far in it is.
struct Ground: UIViewRepresentable {
    let sights: Sights?
    let city: City
    let compass: Compass
    /// What's at the top of the map of a trip, which goes along with the rider. The others keep north there.
    let up: Up?
    /// The lines that stop near the rider. Their vehicles are on top, and their buses show from further out.
    let near: [Line]
    /// What's open in the sheet. On the way back, the map goes back to where it was too.
    let path: [Screen]
    /// The space that other things cover, and the size of the screen that it's part of.
    let covered: EdgeInsets
    let size: CGSize
    /// Goes up when the rider wants to see what it's about again.
    let aims: Int
    let now: Int
    let isSeen: Bool
    let onTouch: (Touched) -> Void

    func makeCoordinator() -> Cartographer { Cartographer(city, compass) }

    func makeUIView(context: Context) -> MKMapView { context.coordinator.map }

    func updateUIView(_ map: MKMapView, context: Context) {
        context.coordinator.onTouch = onTouch
        context.coordinator.show(self, isStill: context.environment.accessibilityReduceMotion)
    }
}

/// A map that says when it has another size, because what has to fit on it then goes somewhere else.
final class SizedMap: MKMapView {
    var onSize: () -> Void = {}
    private var last = CGSize.zero

    /// The sheet says all of this in words, and hundreds of vehicles and suburbs would come before it.
    override var accessibilityElements: [Any]? { get { [] } set {} }
    override var automationElements: [Any]? { get { [] } set {} }
    override func accessibilityElementCount() -> Int { 0 }

    override func layoutSubviews() {
        super.layoutSubviews()
        if bounds.size != last { (last, _) = (bounds.size, onSize()) }
    }
}

/// Draws the map, and finds what a finger on it means.
@MainActor final class Cartographer: NSObject, MKMapViewDelegate, UIGestureRecognizerDelegate {
    let map = SizedMap(frame: .zero)
    var onTouch: (Touched) -> Void = { _ in }
    private let city: City
    private let compass: Compass
    private lazy var helm = Helm(map)
    private var ground: Ground?
    private var isStill = false

    // What the map has now.
    private var lines: [Ribbon] = [], buses: [Ribbon] = [], near: [Line] = [], sights: Sights?
    /// Where each line goes at this size of map, for a finger to find.
    private var laid: [(line: Line, paths: [[MKMapPoint]])] = []
    private var network: [MKOverlay] = []
    private var strokes: [(Stroke, MKOverlay)] = []
    private var pens: [ObjectIdentifier: Stroke.Pen] = [:]
    private var pins: [Spot: Pin] = [:]
    private var cars: [Run: Car] = [:]

    // How far in it is.
    private var step = Int.min, radius: CGFloat = 0, heading = 0.0
    /// Whether the rider has moved the map since it last moved by itself.
    private var isMoved = false { didSet { if isMoved != oldValue { compass.isMoved = isMoved } } }
    /// Whether the rider's dot stays where it is on the screen while the map moves under it.
    private var isCarried = false { didSet { if oldValue, !isCarried, let rider = sights?.rider { pins[.rider]?.coordinate = rider.spot } } }
    /// What the light that shows where the rider faces comes from.
    private weak var lit: MKAnnotationView?
    private var parked = 0.0
    /// Where the map was on each screen that's below the open one, for those where it has to go back there.
    private var left: [Int: MKMapCamera] = [:]
    private var isBack = false
    /// Whether a screen has just opened and hasn't said yet what it's about.
    private var isWaiting = false

    init(_ city: City, _ compass: Compass) {
        (self.city, self.compass) = (city, compass)
        super.init()
        helm.onMove = { [weak self] at in if let self, isCarried { pins[.rider]?.coordinate = at.coordinate } }
        helm.onRest = { [weak self] in self?.rest() }
        compass.onFacing = { [weak self] in self?.face() }
        map.delegate = self
        map.preferredConfiguration = {
            let look = MKStandardMapConfiguration(elevationStyle: .flat, emphasisStyle: .muted)
            look.pointOfInterestFilter = .excludingAll
            return look
        }()
        (map.showsCompass, map.isPitchEnabled, map.insetsLayoutMarginsFromSafeArea) = (false, false, false)
        map.region = MKCoordinateRegion(center: .init(latitude: -37.8183, longitude: 144.9671), latitudinalMeters: 6_000, longitudinalMeters: 6_000)
        map.onSize = { [weak self] in self?.fit() }
        map.registerForTraitChanges([UITraitUserInterfaceStyle.self]) { [weak self] (_: MKMapView, _) in self?.repaint() }
        let car = UITapGestureRecognizer(target: self, action: #selector(touch)), rest = UITapGestureRecognizer(target: self, action: #selector(touch))
        (car.name, rest.name) = ("car", "rest")
        // A second tap zooms in, so a tap on anything but a vehicle waits for that.
        let second = UITapGestureRecognizer(target: self, action: #selector(move))
        second.numberOfTapsRequired = 2
        rest.require(toFail: second)
        for finger in [car, rest, second, UIPanGestureRecognizer(target: self, action: #selector(move)), UIPinchGestureRecognizer(target: self, action: #selector(move)), UIRotationGestureRecognizer(target: self, action: #selector(move))] {
            (finger.delegate, finger.cancelsTouchesInView) = (self, false)
            map.addGestureRecognizer(finger)
        }
    }

    func show(_ ground: Ground, isStill: Bool) {
        let was = self.ground, before = sights
        (self.ground, self.isStill, sights) = (ground, isStill, ground.sights)
        if was?.path != ground.path { turn(from: was?.path ?? [], to: ground.path) }
        if was?.covered != ground.covered {
            map.layoutMargins = UIEdgeInsets(ground.covered)
            helm.settle()
        }
        let hasLines = city.lines != lines || city.buses != buses || ground.near != near
        if hasLines { (lines, buses, near) = (city.lines, city.buses, ground.near) }
        if hasLines || before?.only != sights?.only { lay() }
        if before?.isPicky != sights?.isPicky { fade() }
        if before != sights || was == nil { draw() }
        park()
        compass.isWanted = sights?.going != nil && ground.isSeen
        if let going = sights?.going { return steer(going, before, was) }
        if before?.going != nil {
            letGo()
            (lit, map.isRotateEnabled) = (nil, true)
            if map.camera.heading != 0, let camera = map.camera.copy() as? MKMapCamera {
                camera.heading = 0
                fly { self.map.camera = camera }
            }
        }
        if was?.aims != ground.aims, was != nil { return aim() }
        if before?.about != sights?.about {
            // The rider comes back to the map as they left it.
            if isBack { isBack = false } else { aim(isFirst: before == nil) }
        } else if (before?.look != sights?.look || was?.covered != ground.covered) && !isMoved && !isWaiting {
            // As a phone turns, this comes before the map's new size. What moves now would still be moving when `onSize` puts it right.
            if abs(map.bounds.width - ground.size.width) < 1, abs(map.bounds.height - ground.size.height) < 1 { aim() }
        }
    }

    // MARK: A trip

    /// Has the map do what the rider wants of it on this part of their trip.
    private func steer(_ going: Going, _ before: Sights?, _ was: Ground?) {
        let isNew = before?.about != sights?.about, isLocked = ground?.up == .locked
        isWaiting = false
        map.isRotateEnabled = !isLocked
        // The rider comes back to the map as they left it.
        if isNew, isBack { isBack = false } else if isNew || was != nil && was?.aims != ground?.aims {
            isMoved = false
            if isLocked, !isNew, let at = led ?? sights?.rider { return keep(at) }
        }
        if isLocked, was?.up != .locked || isMoved { letGo() }
        shine()
        if isMoved || map.bounds.width == 0 { return }
        if !isLocked { return follow(going, isFirst: before == nil) }
        guard let sights, let at = led ?? sights.rider, !helm.isMoving else { return }
        if let before, before.going != going { return keep(at, scale: sights.lead?.scale) }
        let room = map.bounds.inset(by: map.layoutMargins).insetBy(dx: 30, dy: 30)
        if !room.contains(map.convert(at.spot, toPointTo: map)) { keep(at) }
    }

    /// Puts what the map is about where it belongs, with the way up that the rider wants.
    private func follow(_ going: Going, isFirst: Bool = false) {
        guard let sights, map.bounds.width > 0 else { return }
        let room = map.bounds.inset(by: map.layoutMargins), turns = ground?.up == .ahead
        // A phone that isn't sure leaves the map as it is.
        let heading = turns ? compass.facing ?? helm.aim?.heading ?? map.camera.heading : 0
        var on = CGPoint(x: room.midX, y: room.midY)
        guard let lead = sights.lead, let at = led, turns || going == .onFoot else {
            isCarried = false
            if sights.look.isEmpty { return }
            let all = around(sights.look, least: sights.least ?? 0)
            // It has to fit whichever way it's turned.
            let scale = turns ? max(all.width, all.height) / min(room.width, room.height) : max(all.width / room.width, all.height / room.height)
            return helm.go(to: .init(at: MKMapPoint(x: all.midX, y: all.midY), on: on, scale: scale, heading: heading), isStill: isStill || isFirst)
        }
        // More of what's ahead of the rider than behind them.
        if turns { on.y += room.height * 0.2 }
        isCarried = lead.at == sights.rider
        helm.go(to: .init(at: MKMapPoint(at.spot), on: on, scale: lead.scale * MKMapPointsPerMeterAtLatitude(at.lat), heading: heading), isStill: isStill || isFirst)
    }

    /// Where what the map goes along with is now. The map's own vehicles can have been seen later than the trip knows.
    private var led: Here? {
        guard let sights, let lead = sights.lead else { return nil }
        return lead.at == sights.seen?.spot ? sights.rides.first.flatMap { cars[$0.run]?.spotted.at } ?? lead.at : lead.at
    }

    /// Goes along on a locked map, as it was turned.
    private func keep(_ at: Here, scale: Double? = nil) {
        isCarried = false
        let room = map.bounds.inset(by: map.layoutMargins), now = helm.aim ?? helm.now
        helm.go(to: .init(at: MKMapPoint(at.spot), on: CGPoint(x: room.midX, y: room.midY), scale: scale.map { $0 * MKMapPointsPerMeterAtLatitude(at.lat) } ?? now.scale, heading: now.heading), isStill: isStill)
    }

    /// Leaves the map to the rider.
    private func letGo() {
        helm.stop()
        isCarried = false
    }

    /// The phone has turned.
    private func face() {
        compass.hold(map.window?.windowScene?.effectiveGeometry.interfaceOrientation)
        shine()
        if let going = sights?.going, ground?.up == .ahead, !isMoved, compass.facing != nil { follow(going) }
    }

    /// Shows which way the rider faces, from under them or what they're on.
    private func shine() {
        guard let sights, sights.going != nil else { return }
        let source: (any MKAnnotation)? = sights.rider != nil ? pins[.rider] : sights.rides.first.flatMap { cars[$0.run] }
        let view = source.flatMap(map.view(for:)), way = compass.facing.map { $0 - map.camera.heading }
        if lit !== view { light(lit, nil) }
        lit = view
        light(view, way)
    }

    private func light(_ view: MKAnnotationView?, _ way: Double?) {
        (view as? PinView)?.shine(way)
        (view as? CarView)?.shine(way)
    }

    /// What the map does once it's still, which would take too long for every frame.
    private func rest() {
        parked = CACurrentMediaTime()
        city.look(at: map.visibleMapRect, isClose: closeness > 0.45)
        park()
    }

    // MARK: Where it looks

    /// Keeps where the rider had the map as a screen opens on top, and goes back there with them.
    private func turn(from old: [Screen], to new: [Screen]) {
        if new.contains(.way) || old.contains(.way) { (left, isMoved, isBack, isWaiting) = ([:], false, false, false) } else if new.count > old.count {
            // Nothing else says how far in a screen was that leaves the map as it is.
            if isMoved || sights?.least == nil && !old.isEmpty { left[old.count] = map.camera.copy() as? MKMapCamera }
            (isBack, isWaiting) = (false, true)
        } else if new == Array(old.prefix(new.count)) {
            let camera = left[new.count]
            left = left.filter { $0.key < new.count }
            (isMoved, isBack, isWaiting) = (camera != nil, camera != nil, false)
            if let camera { fly { self.map.camera = camera } }
        }
    }

    private func aim(isFirst: Bool = false) {
        isWaiting = false
        guard let sights, !sights.look.isEmpty, map.bounds.width > 0 else { return }
        isMoved = false
        guard let least = sights.least else {
            let room = map.bounds.inset(by: map.layoutMargins).insetBy(dx: 30, dy: 30), spots = sights.look.map { map.convert($0.spot, toPointTo: map) }
            if spots.allSatisfy(room.contains) { return }
            let (x, y) = (spots.map(\.x).reduce(0, +) / CGFloat(spots.count) - room.midX, spots.map(\.y).reduce(0, +) / CGFloat(spots.count) - room.midY)
            let middle = map.convert(CGPoint(x: map.bounds.inset(by: map.layoutMargins).midX + x, y: map.bounds.inset(by: map.layoutMargins).midY + y), toCoordinateFrom: map)
            return fly { self.map.setCenter(middle, animated: false) }
        }
        let rect = around(sights.look, least: least)
        if isFirst { map.setVisibleMapRect(rect, animated: false) } else { fly { self.map.setVisibleMapRect(rect, animated: false) } }
    }

    /// Aims again for the map's new size. As a phone turns, MapKit takes in new margins a moment later, and goes by the old ones until then.
    private func fit() {
        helm.settle()
        if isMoved { return }
        if let going = sights?.going {
            if ground?.up != .locked { return follow(going, isFirst: true) }
            if let at = led ?? sights?.rider { keep(at) }
            return
        }
        aim(isFirst: true)
        let hasMargins = { [map] in
            let room = map.bounds.inset(by: map.layoutMargins), middle = map.convert(map.centerCoordinate, toPointTo: map)
            return hypot(middle.x - room.midX, middle.y - room.midY) < 2
        }
        if hasMargins() { return }
        Task {
            for _ in 0..<30 where !hasMargins() { try? await Task.sleep(for: .milliseconds(16)) }
            if !isMoved, !isWaiting { aim() }
        }
    }

    private func fly(_ move: @escaping () -> Void) {
        if isStill { move() } else { UIView.animate(springDuration: 0.6, bounce: 0, options: .allowUserInteraction, animations: move) }
    }

    private func around(_ spots: [Here], least metres: Double) -> MKMapRect {
        let points = spots.map { MKMapPoint($0.spot) }, least = metres * MKMapPointsPerMeterAtLatitude(spots[0].lat)
        let (left, right) = (points.map(\.x).min()!, points.map(\.x).max()!), (top, bottom) = (points.map(\.y).min()!, points.map(\.y).max()!)
        let wide = max(least, (right - left) * 1.6), tall = max(least / 2, (bottom - top) * 1.6)
        return MKMapRect(x: (left + right - wide) / 2, y: (top + bottom - tall) / 2, width: wide, height: tall)
    }

    /// How far in the map is. It's 1 at zoom 14, where a phone shows about 3 km across, and doubles with each zoom.
    private var closeness: Double {
        let middle = CGPoint(x: map.bounds.midX, y: map.bounds.midY)
        let (a, b) = (MKMapPoint(map.convert(CGPoint(x: middle.x - 50, y: middle.y), toCoordinateFrom: map)), MKMapPoint(map.convert(CGPoint(x: middle.x + 50, y: middle.y), toCoordinateFrom: map)))
        return 6_400 / max(1, hypot(b.x - a.x, b.y - a.y))
    }

    func mapViewDidChangeVisibleRegion(_: MKMapView) {
        let close = closeness, step = Int((log2(close) * 4).rounded()), radius = Self.radius(close)
        if step != self.step {
            self.step = step
            lay()
        }
        if radius != self.radius || map.camera.heading != heading {
            (self.radius, heading) = (radius, map.camera.heading)
            compass.heading = heading
            dress(isMoving: false)
            shine()
        }
    }

    func mapView(_: MKMapView, regionDidChangeAnimated _: Bool) { if !helm.isMoving || CACurrentMediaTime() - parked > 2 { rest() } }

    // MARK: Lines

    /// Something drawn along a path.
    private struct Stroke: Hashable {
        struct Pen: Hashable {
            let line: Line?
            let wide: CGFloat
            var alpha: CGFloat = 1
            var dash: [Double] = []
            /// Whether it steps back when a screen is about something else.
            var steps = false
        }

        let path: [Here]
        let pen: Pen
    }

    /// Puts every line on the map for how far in it is now.
    private func lay() {
        guard step != .min else { return }
        let close = exp2(Double(step) / 4), point = 64 / close, wide = min(4, max(1.5, 1.2 + 2.2 * close))
        // Further out than the whole city, what's beside each other would be a street or two away.
        let gap = (wide + 0.5) * point * min(1, close / 0.2), fine = 1.5 * point
        let laid = lines.sorted { $0.line.kind == .tram && $1.line.kind != .tram }.map { (line: $0.line, paths: $0.paths(gap: gap, fine: fine)) }
        let hasAll = close > 0.5, streets = close > 0.45 ? buses.filter { hasAll || isNear($0.line) }.map { (line: $0.line, paths: $0.paths(gap: gap, fine: fine)) } : []
        let old = network
        network = []
        let put = { (paths: [[MKMapPoint]], pen: Stroke.Pen) in
            if paths.isEmpty { return }
            let shape = MKMultiPolyline(paths.map { MKPolyline(points: $0, count: $0.count) })
            self.pens[ObjectIdentifier(shape)] = pen
            self.network.append(shape)
        }
        put(streets.filter { !isNear($0.line) }.flatMap(\.paths), .init(line: streets.first?.line, wide: min(2.6, max(1.6, 0.8 + 1.5 * close)), alpha: 0.55, steps: true))
        put(streets.filter { isNear($0.line) }.flatMap(\.paths), .init(line: streets.first?.line, wide: wide * 0.75, alpha: 0.9, steps: true))
        // An edge in the colour of the land keeps lines apart from the streets, and from each other.
        let isLight = map.traitCollection.userInterfaceStyle != .dark
        if isLight { put(laid.flatMap(\.paths), .init(line: nil, wide: wide + 2.4, alpha: 0.9, steps: true)) }
        var colours: [(line: Line, paths: [[MKMapPoint]])] = []
        for (line, paths) in laid {
            if let i = colours.firstIndex(where: { $0.line.colour == line.colour && ($0.line.kind == .tram) == (line.kind == .tram) }) { colours[i].paths += paths } else { colours.append((line, paths)) }
        }
        for (line, paths) in colours { put(paths, .init(line: line, wide: wide, steps: true)) }
        self.laid = streets + laid
        if let only = sights?.only {
            let paths = self.laid.filter { $0.line.isSame(only) }.flatMap(\.paths)
            if isLight { put(paths, .init(line: nil, wide: 8.5, alpha: 0.9)) }
            put(paths, .init(line: only, wide: 6))
        }
        for (i, shape) in network.enumerated() { map.insertOverlay(shape, at: i, level: .aboveRoads) }
        // The new ones take a moment to show.
        Task {
            try? await Task.sleep(for: .milliseconds(120))
            forget(old)
        }
    }

    private func forget(_ old: [MKOverlay]) {
        map.removeOverlays(old)
        old.forEach { pens[ObjectIdentifier($0)] = nil }
    }

    private func fade() { network.forEach { shape in if let pen = pens[ObjectIdentifier(shape)] { map.renderer(for: shape)?.alpha = alpha(pen) } } }

    private func alpha(_ pen: Stroke.Pen) -> CGFloat { pen.steps && sights?.isPicky ?? false ? pen.alpha * 0.2 : pen.alpha }

    func mapView(_: MKMapView, rendererFor shape: any MKOverlay) -> MKOverlayRenderer {
        guard let pen = pens[ObjectIdentifier(shape)] else { return MKOverlayRenderer(overlay: shape) }
        let drawn = (shape as? MKMultiPolyline).map { MKMultiPolylineRenderer(multiPolyline: $0) } ?? MKPolylineRenderer(polyline: shape as! MKPolyline)
        let colour = pen.line.map { UIColor($0.stroke) } ?? (pen.dash.isEmpty ? .white : .systemBlue)
        (drawn.strokeColor, drawn.lineWidth, drawn.lineCap, drawn.lineJoin, drawn.alpha) = (colour.resolvedColor(with: map.traitCollection), pen.wide, .round, .round, alpha(pen))
        if !pen.dash.isEmpty { drawn.lineDashPattern = pen.dash.map { $0 as NSNumber } }
        return drawn
    }

    /// Puts what the open screen is about on the map, over every line.
    private func draw() {
        guard let sights else { return }
        var wanted = sights.routes.reversed().map { Stroke(path: $0.path, pen: .init(line: $0.line, wide: 4, alpha: 0.8)) }
        if let line = sights.line, let track = sights.track { wanted += [Stroke(path: track.whole, pen: .init(line: line, wide: 5, alpha: 0.35)), Stroke(path: track.ride, pen: .init(line: line, wide: 7))] }
        wanted += sights.walks.map { Stroke(path: $0, pen: .init(line: nil, wide: 3.5, dash: [0.1, 7])) }
        let gone = strokes.filter { !wanted.contains($0.0) }
        strokes = wanted.map { stroke in
            if let before = strokes.first(where: { $0.0 == stroke }) { return before }
            let shape = MKPolyline(coordinates: stroke.path.map(\.spot), count: stroke.path.count)
            pens[ObjectIdentifier(shape)] = stroke.pen
            map.addOverlay(shape, level: .aboveRoads)
            return (stroke, shape)
        }
        forget(gone.map(\.1))
        pin(sights)
    }

    // MARK: Places

    private func pin(_ sights: Sights) {
        var wanted: [Spot: Here] = [:]
        if let line = sights.line, let stops = sights.track?.stops, let last = stops.indices.last {
            for (i, at) in stops.enumerated() { wanted[.stop(at, line, i == last && sights.ends ? .off(sights.names.last ?? "") : i == 0 ? .on(sights.names.first ?? "") : .small)] = at }
        }
        if let start = sights.start { wanted[.start(start.at)] = start.at }
        if let goal = sights.goal { wanted[.goal(goal.at, goal.name)] = goal.at }
        if let rider = sights.rider { wanted[.rider] = rider }
        map.removeAnnotations(pins.filter { wanted[$0.key] == nil }.map(\.value))
        pins = pins.filter { wanted[$0.key] != nil }
        for (spot, at) in wanted {
            if let pin = pins[spot] { if spot == .rider, !isCarried { UIView.animate(withDuration: 0.5) { pin.coordinate = at.spot } } } else {
                let pin = Pin(spot, at: at)
                pins[spot] = pin
                map.addAnnotation(pin)
            }
        }
    }

    /// Puts each vehicle where it was last seen.
    private func park() {
        var wanted = city.spotted
        // Buses would bury the rest while the map is far out, except those that the rider could catch.
        if closeness < 0.55 { wanted = wanted.filter { $1.service.line.kind != .bus || isNear($1.service.line) || chosen.contains($0) || isOnly($1.service.line) } }
        if let line = sights?.line, let seen = sights?.seen, let ride = sights?.rides.first {
            let known = sights!.rides.compactMap { wanted.removeValue(forKey: $0.run) }.max { $0.seen < $1.seen }
            wanted[ride.run] = known.flatMap { $0.seen >= seen.at ? $0 : nil } ?? Spotted(service: known?.service ?? Service(line: line, toward: "", ride: ride), at: seen.spot, seen: seen.at, bearing: known?.bearing)
        }
        map.removeAnnotations(cars.filter { wanted[$0.key] == nil }.map(\.value))
        cars = cars.filter { wanted[$0.key] != nil }
        var new: [Car] = []
        let shown = map.visibleMapRect
        for (run, spotted) in wanted {
            guard let car = cars[run] else {
                let car = Car(spotted)
                cars[run] = car
                new.append(car)
                continue
            }
            let hasMoved = car.spotted.at != spotted.at
            car.spotted = spotted
            if !hasMoved { continue }
            if !isStill, shown.contains(MKMapPoint(car.coordinate)) || shown.contains(MKMapPoint(spotted.at.spot)) { UIView.animate(withDuration: 1.5, delay: 0, options: [.curveEaseInOut, .allowUserInteraction]) { car.coordinate = spotted.at.spot } } else { car.coordinate = spotted.at.spot }
        }
        map.addAnnotations(new)
        dress(isMoving: true)
    }

    private var chosen: Set<Run> { Set(sights?.rides.map(\.run) ?? []) }

    private func isOnly(_ line: Line) -> Bool { sights?.only.map(line.isSame) ?? false }

    private func isNear(_ line: Line) -> Bool { near.contains(where: line.isSame) }

    private static func radius(_ close: Double) -> CGFloat { close < 0.4 ? 0 : (min(14, max(9.5, 7 + 6 * close)) * 2).rounded() / 2 }

    /// Gives every vehicle its size, and a name to those with room for one.
    private func dress(isMoving: Bool) {
        let close = closeness, chosen = chosen, isPicky = sights?.isPicky ?? false, traits = map.traitCollection
        let shown = cars.compactMap { run, car -> (car: Car, view: CarView, rank: Int, at: CGPoint)? in
            guard let view = map.view(for: car) as? CarView else { return nil }
            return (car, view, rank(run, car.spotted.service.line, chosen), map.convert(car.coordinate, toPointTo: map))
        }.sorted { ($0.rank, $0.at.y) > ($1.rank, $1.at.y) }
        let discs = close < 0.4 ? [] : shown.map { CGRect(x: $0.at.x - radius, y: $0.at.y - radius, width: 2 * radius, height: 2 * radius) }
        var names: [CGRect] = []
        for (car, view, rank, at) in shown {
            let line = car.spotted.service.line
            var look = look(car.spotted, close, isChosen: rank == 3, isPicky: isPicky)
            if look.hasName, rank < 3 {
                let room = CarView.room(for: line, traits), sign = CGRect(x: at.x - room.width / 2, y: at.y + look.radius + 10 - room.height / 2, width: room.width, height: room.height)
                look.hasName = !names.contains { $0.intersects(sign) } && !discs.contains { $0.intersects(sign) && abs($0.midX - at.x) + abs($0.midY - at.y) > 1 }
                if look.hasName { names.append(sign) }
            }
            view.zPriority = MKAnnotationViewZPriority(rawValue: Float(400 + rank * 50))
            view.show(line, look, isMoving: isMoving && !isStill)
        }
    }

    private func rank(_ run: Run, _ line: Line, _ chosen: Set<Run>) -> Int { chosen.contains(run) ? 3 : isOnly(line) ? 2 : isNear(line) ? 1 : 0 }

    private func look(_ car: Spotted, _ close: Double, isChosen: Bool, isPicky: Bool) -> CarLook {
        let matters = isChosen || isOnly(car.service.line), isOld = car.isOld(ground?.now ?? 0)
        var look = CarLook(radius: radius, isOld: isOld, alpha: !isPicky || matters ? 1 : 0.38, turn: car.bearing.map { CGFloat($0) - CGFloat(map.camera.heading) })
        if close < 0.4 {
            // Dots shrink too once the whole city is only part of the map.
            if matters { look.radius = isChosen ? 12 : 9.5 } else { (look.radius, look.isDot) = (4.2 * min(1, max(0.5, close / 0.2)), true) }
        }
        if isChosen { look.radius *= 1.25 }
        look.hasName = isChosen || close > 0.85 && car.service.line.kind != .train && look.alpha == 1
        return look
    }

    func mapView(_ map: MKMapView, viewFor annotation: any MKAnnotation) -> MKAnnotationView? {
        if let car = annotation as? Car {
            let view = map.dequeueReusableAnnotationView(withIdentifier: "car") as? CarView ?? CarView(annotation: car, reuseIdentifier: "car")
            view.annotation = car
            var look = look(car.spotted, closeness, isChosen: chosen.contains(car.spotted.service.ride.run), isPicky: sights?.isPicky ?? false)
            // Whether there's room for its name shows once it's there.
            if look.hasName, !chosen.contains(car.spotted.service.ride.run) { look.hasName = false }
            view.show(car.spotted.service.line, look, isMoving: false)
            return view
        }
        guard let pin = annotation as? Pin else { return nil }
        if case .goal = pin.spot {
            let view = MKMarkerAnnotationView(annotation: pin, reuseIdentifier: nil)
            (view.isEnabled, view.isUserInteractionEnabled, view.displayPriority, view.zPriority) = (false, false, .required, .init(rawValue: 700))
            return view
        }
        let view = PinView(pin, map.traitCollection)
        // A ride's own stops are over the vehicles that step back for it, and under its own.
        view.zPriority = .init(rawValue: pin.spot == .rider ? 530 : 520)
        return view
    }

    /// Draws everything again in the colours for light or dark.
    private func repaint() {
        lay()
        let old = strokes.map(\.1)
        strokes = []
        map.removeAnnotations(Array(pins.values))
        pins = [:]
        draw()
        forget(old)
        dress(isMoving: false)
    }

    // MARK: Fingers

    private struct Hit {
        let car: Car
        let away: CGFloat
    }

    /// The vehicles that a finger here covers, the closest first.
    private func hits(_ at: CGPoint) -> [Hit] {
        cars.values.compactMap { car in
            guard let view = map.view(for: car), !view.isHidden else { return nil }
            let spot = map.convert(car.coordinate, toPointTo: map)
            return Hit(car: car, away: hypot(spot.x - at.x, spot.y - at.y))
        }.filter { $0.away < max(24, radius + 10) }.sorted { $0.away < $1.away }
    }

    @objc private func move(_ finger: UIGestureRecognizer) {
        guard finger.state == .began || finger is UITapGestureRecognizer else { return }
        isMoved = true
        letGo()
    }

    @objc private func touch(_ finger: UITapGestureRecognizer) {
        let at = finger.location(in: map), hits = hits(at)
        if let first = hits.first {
            let close = hits.filter { $0.away < first.away + 13 }
            // From far out one finger covers half the city, so it looks closer first.
            if close.count > 1, closeness < 0.8 {
                isMoved = true
                let shown = map.visibleMapRect, middle = MKMapPoint(map.convert(at, toCoordinateFrom: map)), (wide, tall) = (shown.width / 2.2, shown.height / 2.2)
                return fly { self.map.setVisibleMapRect(MKMapRect(x: middle.x - wide / 2, y: middle.y - tall / 2, width: wide, height: tall), edgePadding: .zero, animated: false) }
            }
            return onTouch(.services(close.map(\.car.spotted.service)))
        }
        let spot = MKMapPoint(map.convert(at, toCoordinateFrom: map)), reach = 11 * 64 / closeness
        // Trains and trams are drawn over buses, so where they cross it's more likely one of those.
        let line = laid.map { (line: $0.line, away: ($0.paths.map { $0.away(from: spot) }.min() ?? .infinity) + ($0.line.kind == .bus ? reach / 2 : 0)) }.min { $0.away < $1.away }
        onTouch(line.flatMap { $0.away < reach ? .line($0.line) : nil } ?? .nothing)
    }

    func gestureRecognizer(_ finger: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        guard finger.name == "car" || finger.name == "rest" else { return true }
        return hits(touch.location(in: map)).isEmpty == (finger.name == "rest")
    }

    func gestureRecognizer(_: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith _: UIGestureRecognizer) -> Bool { true }
}

private extension UIEdgeInsets {
    init(_ all: EdgeInsets) { self.init(top: all.top, left: all.leading, bottom: all.bottom, right: all.trailing) }
}
