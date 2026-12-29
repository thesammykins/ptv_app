import SwiftUI

/// Where a service stops, down its line. The part between `from` and `to` is the rider's, counted in stops.
struct StopList<Mark: View>: View {
    let calls: [Call]
    let colour: Color
    let from: Double
    let to: Double
    /// Where the rider gets on, when they picked that too.
    var on: Int?
    /// Where they get off.
    var off: Int?
    /// How far a vehicle has gone. What's behind it is over.
    var passed: Double?
    let clock: Clock
    var stays: [String] = []
    var onPick: ((Int) -> Void)?
    /// The first stop that can be picked. By default someone gets on at the first in the list and can only pick a later one.
    var open = 1
    @ViewBuilder let mark: Mark
    @ScaledMetric(relativeTo: .body) private var row = 42
    @Environment(\.isLarge) private var isLarge
    @Environment(\.isHuge) private var isHuge

    /// Large names need a second line, and huge ones a third.
    private var tall: CGFloat { isHuge ? row * 1.45 : isLarge ? row * 1.3 : row }

    /// How wide the line's own column is.
    private let rail: CGFloat = 20

    var body: some View {
        // A replacement bus says which stations it leaves out, and that takes a row of its own.
        let rows = calls.indices.flatMap { calls[$0].misses.isEmpty ? [StopRow.stop($0)] : [.missed($0), .stop($0)] }
        let place = calls.indices.map { i in CGFloat(rows.firstIndex(of: .stop(i))!) + 0.5 }
        let y = { (at: Double) in let i = min(max(0, Int(at)), calls.count - 1), next = min(i + 1, calls.count - 1); return tall * (place[i] + (place[next] - place[i]) * CGFloat(at - Double(i))) }
        VStack(spacing: 0) {
            ForEach(rows, id: \.self) { row in
                switch row {
                case .stop(let i): stop(i)
                case .missed(let i):
                    Text("Doesn’t stop at \(list(calls[i].misses.map(shortName), and: "or"))").font(.plex(.footnote)).foregroundStyle(.secondary).lineLimit(2)
                        .frame(maxWidth: .infinity, minHeight: tall, maxHeight: tall, alignment: .leading).padding(.leading, rail + 12)
                }
            }
        }
        .background(alignment: .topLeading) {
            if calls.count > 1 {
                ZStack(alignment: .topLeading) {
                    line(y(0), y(Double(calls.count - 1))).opacity(0.28)
                    line(y(from), y(to))
                }
            }
        }
        .overlay(alignment: .topLeading) { if let passed { mark.frame(width: 32, height: 32).offset(x: rail / 2 - 16, y: y(passed) - 16) } }
        .padding(.horizontal, edge)
    }

    private func line(_ from: CGFloat, _ to: CGFloat) -> some View { Rectangle().fill(colour).frame(width: 5, height: max(0, to - from)).offset(x: rail / 2 - 2.5, y: from) }

    @ViewBuilder private func stop(_ i: Int) -> some View {
        let call = calls[i], ends = i == off || i == on, over = Double(i) <= (passed ?? -1) && !ends || i > off ?? .max || call.passes
        let row = HStack(spacing: 12) {
            dot(i == off, isOn: i == on, over: over).frame(width: rail)
            Name(text: stopName(call.name), weight: ends ? .semibold : .regular).strikethrough(call.passes).lineLimit(isLarge ? 3 : 1).minimumScaleFactor(isLarge ? 0.6 : 0.8).foregroundStyle(over ? .secondary : .primary)
            Spacer(minLength: 0)
            if call.passes { Text("Won’t stop").font(.plex(.footnote)).foregroundStyle(.red) } else {
                if stays.contains(call.name) { Text("Stay on").font(.plex(.footnote)).foregroundStyle(.secondary) }
                Text(clock.time(call.at)).font(.plex(isLarge ? .footnote : .body)).foregroundStyle(ends ? .primary : .secondary)
            }
        }
        .fontWeight(ends ? .semibold : .regular).frame(height: tall).contentShape(.rect)
        if let onPick, i >= open, !call.passes {
            Button { onPick(i) } label: { row }.buttonStyle(.plain).accessibilityAddTraits(ends ? .isSelected : []).sensoryFeedback(.selection, trigger: ends)
        } else {
            row.accessibilityElement(children: .combine)
        }
    }

    private func dot(_ ends: Bool, isOn: Bool, over: Bool) -> some View {
        ZStack {
            Circle().fill(Color.item).stroke(colour.mix(with: .item, by: over ? 0.6 : 0), lineWidth: 3).frame(width: isOn ? 14 : 9, height: isOn ? 14 : 9)
            Circle().fill(Color(.label)).stroke(Color.item, lineWidth: 2.5).frame(width: 18, height: 18).scaleEffect(ends ? 1 : 0.01).opacity(ends ? 1 : 0)
        }
    }
}

/// A row of a list of stops, by the stop's place in it. The stations that a replacement bus leaves out come before the stop after them.
enum StopRow: Hashable { case stop(Int), missed(Int) }
