import MapKit
import SwiftUI

/// A vehicle on the map.
final class Car: NSObject, MKAnnotation {
    @objc dynamic var coordinate: CLLocationCoordinate2D
    var spotted: Spotted

    init(_ spotted: Spotted) {
        self.spotted = spotted
        coordinate = spotted.at.spot
    }
}

/// How a vehicle looks at this size of map.
struct CarLook: Equatable {
    /// From the middle to the edge of its circle, in points.
    var radius: CGFloat
    /// Whether there's only room for a dot.
    var isDot = false
    var isOld = false
    /// Whether its line's number is below it.
    var hasName = false
    var alpha: CGFloat = 1
    /// Which way it goes on the screen, in degrees clockwise from the top.
    var turn: CGFloat?
}

/// A circle with the kind of vehicle in it, in PTV's colour, and a point on the side that it goes to. Hundreds of these can
/// be on the screen, so each is a few layers with pictures that are drawn once.
final class CarView: MKAnnotationView {
    private let beam = Beam(), body = CALayer(), point = CALayer(), disc = CALayer(), name = CALayer()
    private var look: CarLook?
    private var line: Line?
    private var isDark = false

    override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
        super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
        frame.size = CGSize(width: 60, height: 60)
        // The map finds what a finger means, because there can be several under one.
        (isUserInteractionEnabled, isEnabled, displayPriority, collisionMode) = (false, false, .required, .none)
        for part in [beam, body, name] { layer.addSublayer(part) }
        for part in [point, disc] { body.addSublayer(part) }
        beam.position = CGPoint(x: 30, y: 30)
        (body.position, disc.bounds.size, point.bounds.size) = (CGPoint(x: 30, y: 30), CGSize(width: Art.side, height: Art.side), CGSize(width: Art.side * 1.5, height: Art.side * 1.5))
    }

    @available(*, unavailable) required init?(coder: NSCoder) { nil }

    func show(_ line: Line, _ look: CarLook, isMoving: Bool) {
        let isDark = traitCollection.userInterfaceStyle == .dark, isNew = line != self.line || isDark != self.isDark
        if !isNew, look == self.look { return }
        let was = self.look
        (self.line, self.look, self.isDark) = (line, look, isDark)
        CATransaction.begin()
        CATransaction.setDisableActions(!isMoving)
        CATransaction.setAnimationDuration(0.3)
        alpha = look.alpha
        if isNew || was?.isDot != look.isDot || was?.isOld != look.isOld {
            disc.contents = Art.disc(line, isDot: look.isDot, isOld: look.isOld, traitCollection)
            point.contents = Art.point(line, isOld: look.isOld, traitCollection)
        }
        let scale = look.radius / Art.radius
        body.transform = CATransform3DMakeScale(scale, scale, 1)
        point.isHidden = look.isDot || look.turn == nil
        if let turn = look.turn, !point.isHidden { point.transform = CATransform3DMakeRotation(turn * .pi / 180, 0, 0, 1) }
        name.isHidden = !look.hasName
        if look.hasName {
            let picture = Art.name(line, traitCollection)
            (name.contents, name.bounds.size, name.position) = (picture.cgImage, picture.size, CGPoint(x: 30, y: 30 + look.radius + 10))
        }
        CATransaction.commit()
    }

    func shine(_ way: Double?) { beam.show(way) }

    /// How much room the name of a line takes.
    static func room(for line: Line, _ traits: UITraitCollection) -> CGSize { Art.name(line, traits).size }
}

/// The way that the rider faces, as light that gets weaker further out.
final class Beam: CALayer {
    private static let far: CGFloat = 58
    /// How wide it is, in degrees.
    private static let wide = 57.0

    private static let picture = UIGraphicsImageRenderer(size: CGSize(width: 2 * far, height: 2 * far)).image { drawing in
        let middle = CGPoint(x: far, y: far), half = wide / 2 * .pi / 180, colour = UIColor.systemBlue
        let light = CGGradient(colorsSpace: nil, colors: [colour.withAlphaComponent(0.62).cgColor, colour.withAlphaComponent(0).cgColor] as CFArray, locations: [0.1, 1])!
        drawing.cgContext.move(to: middle)
        drawing.cgContext.addArc(center: middle, radius: far, startAngle: -.pi / 2 - half, endAngle: -.pi / 2 + half, clockwise: false)
        drawing.cgContext.clip()
        drawing.cgContext.drawRadialGradient(light, startCenter: middle, startRadius: 0, endCenter: middle, endRadius: far, options: [])
    }

    override init() {
        super.init()
        (bounds.size, contents, opacity) = (Self.picture.size, Self.picture.cgImage, 0)
    }

    /// Core Animation makes its own copies while one moves.
    override init(layer: Any) { super.init(layer: layer) }

    @available(*, unavailable) required init?(coder: NSCoder) { nil }

    /// In degrees clockwise from the top of the screen. It fades out where it was once nobody's sure.
    func show(_ way: Double?) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        if let way { transform = CATransform3DMakeRotation(way * .pi / 180, 0, 0, 1) }
        CATransaction.commit()
        if (way != nil) != (opacity == 1) { opacity = way == nil ? 0 : 1 }
    }
}

/// The pictures that vehicles are made of.
@MainActor private enum Art {
    /// What a circle's radius is in the pictures, which are drawn for the largest.
    static let radius: CGFloat = 18
    static let side: CGFloat = 44

    private struct Kind: Hashable {
        let what: String
        let line: String
        let isDark: Bool
    }

    private static var drawn: [Kind: UIImage] = [:]

    static func disc(_ line: Line, isDot: Bool, isOld: Bool, _ traits: UITraitCollection) -> CGImage? {
        once("\(isDot ? "dot" : "disc")\(isOld)", "\(line.kind) \(line.live)", traits, CGSize(width: side, height: side)) { room in
            let middle = CGPoint(x: side / 2, y: side / 2), circle = { (r: CGFloat, colour: UIColor) in
                colour.setFill()
                UIBezierPath(arcCenter: middle, radius: r, startAngle: 0, endAngle: 2 * .pi, clockwise: true).fill()
            }
            // The gap around a dot has to show at a fifth of the size.
            circle(isDot ? 22 : 21, UIColor(Color.item))
            circle(isDot ? 15 : radius, isOld ? .systemGray4 : UIColor(line.coat))
            if isDot { return }
            let wide = radius * 1.3
            UIImage(resource: line.picture).withTintColor(isOld ? .systemGray : UIColor(line.coatInk)).draw(in: CGRect(x: middle.x - wide / 2, y: middle.y - wide / 2, width: wide, height: wide))
        }.cgImage
    }

    /// Points up, from under the circle.
    static func point(_ line: Line, isOld: Bool, _ traits: UITraitCollection) -> CGImage? {
        once("point\(isOld)", "\(line.kind) \(line.live)", traits, CGSize(width: side * 1.5, height: side * 1.5)) { _ in
            let middle = side * 0.75, path = UIBezierPath()
            path.move(to: CGPoint(x: middle, y: middle - radius - 8.5))
            path.addLine(to: CGPoint(x: middle - radius * 0.52, y: middle - radius + 2))
            path.addLine(to: CGPoint(x: middle + radius * 0.52, y: middle - radius + 2))
            path.close()
            path.lineJoinStyle = .round
            path.lineWidth = 6
            UIColor(Color.item).setStroke()
            path.stroke()
            (isOld ? UIColor.systemGray : UIColor(line.coat)).set()
            path.lineWidth = 1.5
            path.fill()
            path.stroke()
        }.cgImage
    }

    /// The line's own sign, small.
    static func name(_ line: Line, _ traits: UITraitCollection) -> UIImage {
        let words = NSAttributedString(string: line.name, attributes: [.font: UIFont.plex(11, 700), .foregroundColor: UIColor(line.ink)]), size = words.size()
        return once("name", "\(line.kind) \(line.name) \(line.colour ?? 0)", traits, CGSize(width: ceil(size.width) + 13, height: 18)) { room in
            let sign = CGRect(origin: .zero, size: room)
            UIColor(Color.item).setFill()
            UIBezierPath(roundedRect: sign, cornerRadius: 6).fill()
            UIColor(line.fill).setFill()
            UIBezierPath(roundedRect: sign.insetBy(dx: 1.5, dy: 1.5), cornerRadius: 4.5).fill()
            words.draw(at: CGPoint(x: (room.width - size.width) / 2, y: (room.height - size.height) / 2))
        }
    }

    private static func once(_ what: String, _ line: String, _ traits: UITraitCollection, _ size: CGSize, _ draw: (CGSize) -> Void) -> UIImage {
        let kind = Kind(what: what, line: line, isDark: traits.userInterfaceStyle == .dark)
        if let before = drawn[kind] { return before }
        let picture = UIGraphicsImageRenderer(size: size, format: UIGraphicsImageRendererFormat(for: traits)).image { _ in traits.performAsCurrent { draw(size) } }
        drawn[kind] = picture
        return picture
    }
}

/// Everything else that has a place: a stop, the rider, and where a trip starts and ends.
enum Spot: Hashable {
    case stop(Here, Line, Size)
    case start(Here)
    case goal(Here, String)
    case rider

    /// The stops where the rider gets on and off are larger.
    enum Size: Hashable { case small, on(String), off(String) }
}

final class Pin: NSObject, MKAnnotation {
    @objc dynamic var coordinate: CLLocationCoordinate2D
    let spot: Spot
    let title: String?

    init(_ spot: Spot, at place: Here) {
        self.spot = spot
        coordinate = place.spot
        title = if case .goal(_, let name) = spot { stopName(name) } else { nil }
    }
}

/// A circle, and what the stop is called when that matters.
final class PinView: MKAnnotationView {
    private let look: UITraitCollection
    private let beam = Beam()

    init(_ pin: Pin, _ look: UITraitCollection) {
        self.look = look
        super.init(annotation: pin, reuseIdentifier: nil)
        (isUserInteractionEnabled, isEnabled, displayPriority, collisionMode) = (false, false, .required, .none)
        var name = ""
        switch pin.spot {
        case .stop(_, let line, .small): circle(6, .item, line.stroke, 2)
        case .stop(_, let line, .on(let said)): (_, name) = (circle(11, .item, line.stroke, 2.5), said)
        case .stop(_, _, .off(let said)): (_, name) = (circle(13, .primary, .item, 2), said)
        case .start: circle(13, .item, .primary, 3)
        case .rider:
            let dot = circle(18, .blue, .white, 3)
            (dot.shadowOpacity, dot.shadowRadius, dot.shadowOffset) = (0.33, 2, .zero)
            beam.position = CGPoint(x: bounds.midX, y: bounds.midY)
            layer.insertSublayer(beam, at: 0)
        case .goal: break
        }
        if name.isEmpty { return }
        let label = Outlined()
        (label.text, label.font) = (name, UIFont.plex(12, 600))
        label.sizeToFit()
        label.center = CGPoint(x: bounds.midX, y: -label.bounds.height / 2 - 2)
        addSubview(label)
    }

    @available(*, unavailable) required init?(coder: NSCoder) { nil }

    func shine(_ way: Double?) { beam.show(way) }

    @discardableResult private func circle(_ wide: CGFloat, _ fill: Color, _ edge: Color, _ thick: CGFloat) -> CAShapeLayer {
        let shape = CAShapeLayer()
        frame.size = CGSize(width: wide, height: wide)
        shape.path = UIBezierPath(ovalIn: bounds).cgPath
        shape.lineWidth = thick
        look.performAsCurrent { (shape.fillColor, shape.strokeColor) = (UIColor(fill).cgColor, UIColor(edge).cgColor) }
        layer.addSublayer(shape)
        return shape
    }
}

/// Words with an edge around them, which show over streets and lines.
private final class Outlined: UILabel {
    override func drawText(in rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext() else { return }
        context.setLineWidth(3.5)
        context.setLineJoin(.round)
        context.setTextDrawingMode(.stroke)
        textColor = UIColor(Color.item)
        super.drawText(in: rect)
        context.setTextDrawingMode(.fill)
        textColor = .label
        super.drawText(in: rect)
    }

    override var intrinsicContentSize: CGSize { CGSize(width: super.intrinsicContentSize.width + 6, height: super.intrinsicContentSize.height + 4) }
    override func sizeThatFits(_ size: CGSize) -> CGSize { let own = super.sizeThatFits(size); return CGSize(width: own.width + 6, height: own.height + 4) }
}
