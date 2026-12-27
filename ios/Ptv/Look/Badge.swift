import SwiftUI

/// What there's most reason to look at on a trip.
enum Count: Hashable {
    /// Until something leaves, or until the rider is there on foot.
    case minutes(Int)
    case stops(Int)
    /// When it leaves, for one that only the timetable knows.
    case at(String)
    case done
}

/// A count in a shape with as many bumps, so that it gets simpler as the rider gets closer. At the last stop it bursts.
struct Badge: View {
    let count: Count
    let paper: Color
    let ink: Color
    let passage: Passage?
    /// How many times as big the count was on the last screen.
    let grown: CGFloat
    @ScaledMetric(relativeTo: .title) private var side = 96

    /// Everywhere else the count has its unit after it, and ends where that does.
    private let beside = UnitPoint(x: 2.6, y: 0.5)

    var body: some View {
        let burst = count == .done || count == .stops(1) || count == .stops(0)
        let shape = Bumps(count: burst ? 12 : Double(min(12, max(3, left))), deep: burst ? 0.16 : 0.075)
        ZStack {
            // The count comes from outside the shape, where only this one can be seen.
            if passage?.space != nil { number.foregroundStyle(paper).grows(from: grown, anchor: .center).travels("count", passage, anchor: beside, leads: false).accessibilityHidden(true) }
            ZStack {
                shape.fill(paper)
                VStack(spacing: 0) {
                    number.grows(from: grown, anchor: .center).travels("count", passage, anchor: beside)
                    if let unit { Text(unit).font(.caption.weight(.semibold)) }
                }
                .foregroundStyle(ink)
            }
            .mask(shape).animation(.move, value: count).arrives(from: 0, after: 0.12)
        }
        .frame(width: side, height: side)
        .accessibilityElement(children: .combine)
    }

    private var number: some View {
        Group {
            switch count {
            case .minutes(let left): Text(left == 0 ? "Now" : "\(left)").font(left == 0 ? .title2 : .title)
            case .stops(let left): Text("\(left)").font(.title)
            case .at(let time): Text(time).font(.title3)
            case .done: Image(systemName: "checkmark").font(.title)
            }
        }
        .fontWeight(.heavy).monospacedDigit().contentTransition(.numericText(countsDown: true))
    }

    private var left: Int { switch count { case .minutes(let left), .stops(let left): left; case .at: 9; case .done: 0 } }

    private var unit: String? { switch count { case .minutes(let left) where left > 0: "min"; case .stops(let left): left == 1 ? "stop" : "stops"; default: nil } }

    /// A circle with a wavy edge. Between two counts it's part of the way from one to the other.
    private struct Bumps: Shape {
        var count: Double
        var deep: Double

        var animatableData: AnimatablePair<Double, Double> {
            get { .init(count, deep) }
            set { (count, deep) = (newValue.first, newValue.second) }
        }

        func path(in rect: CGRect) -> Path {
            // A shape with half a bump would have a step in it, so it has some of each whole number instead.
            let low = count.rounded(.down), part = count - low, middle = rect.width / 2
            return Path { path in
                for i in 0..<120 {
                    let a = Double(i) * 2 * .pi / 120, wave = (1 - part) * cos(low * a) + part * cos((low + 1) * a), r = middle * 0.9 * (1 - deep) * (1 + deep * wave)
                    let point = CGPoint(x: middle + r * sin(a), y: middle - r * cos(a))
                    if i == 0 { path.move(to: point) } else { path.addLine(to: point) }
                }
                path.closeSubpath()
            }
        }
    }
}
