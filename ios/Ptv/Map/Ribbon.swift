import MapKit

/// A line on a map of all of them. Lines that share a street go side by side there, so that every colour shows.
struct Ribbon: Equatable {
    struct Corner: Equatable {
        let x: Double
        let y: Double
        /// How far to the right it goes, in widths of a line.
        let lane: Double
    }

    let line: Line
    /// From corner to corner, in map points.
    let strokes: [[Corner]]

    init(_ drawn: Drawn) {
        line = drawn.line
        strokes = drawn.strokes.map { packed in
            var (lat, lon, lane) = (0, 0, 0)
            return stride(from: 0, to: packed.count, by: 3).map { i in
                (lat, lon, lane) = (lat + packed[i], lon + packed[i + 1], lane + packed[i + 2])
                let point = MKMapPoint(.init(latitude: Double(lat) / 100_000, longitude: Double(lon) / 100_000))
                return Corner(x: point.x, y: point.y, lane: Double(lane) / 10)
            }
        }
    }

    /// Where to draw it when lanes are `gap` map points apart. Corners closer than `fine` say nothing at that size, and
    /// would tie a line that's far to one side in knots.
    func paths(gap: Double, fine: Double) -> [[MKMapPoint]] {
        strokes.compactMap { all in
            guard let first = all.first, let last = all.last, all.count > 1 else { return nil }
            var stroke = [first]
            for corner in all.dropFirst().dropLast() where hypot(corner.x - stroke.last!.x, corner.y - stroke.last!.y) > fine { stroke.append(corner) }
            stroke.append(last)
            return stroke.indices.map { i in
                let at = stroke[i], before = i > 0 ? side(stroke[i - 1], at) : side(at, stroke[1]), after = i + 1 < stroke.count ? side(at, stroke[i + 1]) : before
                let (x, y) = (before.x + after.x, before.y + after.y), long = max(0.5, (x * x + y * y) / 2)
                return MKMapPoint(x: at.x + x / long * at.lane * gap, y: at.y + y / long * at.lane * gap)
            }
        }
    }

    /// Which way right is for someone who goes from `a` to `b`. South is down on the map, so that's a quarter turn.
    private func side(_ a: Corner, _ b: Corner) -> (x: Double, y: Double) {
        let (x, y) = (b.x - a.x, b.y - a.y), long = max(1e-9, hypot(x, y))
        return (-y / long, x / long)
    }
}

extension [MKMapPoint] {
    /// How far a place is from this path, in map points.
    func away(from at: MKMapPoint) -> Double {
        var least = Double.infinity
        for i in indices.dropFirst() {
            let (a, b) = (self[i - 1], self[i]), (x, y) = (b.x - a.x, b.y - a.y), long = x * x + y * y
            let part = long == 0 ? 0 : Swift.min(1, Swift.max(0, ((at.x - a.x) * x + (at.y - a.y) * y) / long))
            least = Swift.min(least, hypot(a.x + x * part - at.x, a.y + y * part - at.y))
        }
        return least
    }
}
