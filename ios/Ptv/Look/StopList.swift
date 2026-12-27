import SwiftUI

/// Where a service stops, down its line. The part between `from` and `to` is the rider's, counted in stops.
struct StopList<Mark: View>: View {
    let calls: [Call]
    let colour: Color
    let from: Double
    let to: Double
    /// Where the rider gets off.
    var off: Int?
    /// How far a vehicle has gone. What's behind it is over.
    var passed: Double?
    let clock: Clock
    var stays: [String] = []
    var onPick: ((Int) -> Void)?
    @ViewBuilder let mark: Mark
    @ScaledMetric(relativeTo: .subheadline) private var row = 44
    @ScaledMetric(relativeTo: .footnote) private var time = 40

    @Environment(\.isLarge) private var isLarge
    @Environment(\.isHuge) private var isHuge

    /// Large names need a second line, and huge ones a third.
    private var tall: CGFloat { isHuge ? row * 1.45 : isLarge ? row * 1.3 : row }

    /// How far across the middle of the line is.
    private var middle: CGFloat { 16 + time + 10 + 10 }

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
                    Text("Doesn’t stop at \(list(calls[i].misses.map(shortName), and: "or"))").font(.footnote).foregroundStyle(.quiet).lineLimit(2)
                        .frame(maxWidth: .infinity, minHeight: tall, maxHeight: tall, alignment: .leading).padding(.leading, middle + 20).padding(.trailing, 16)
                }
            }
        }
        .background(alignment: .topLeading) {
            if calls.count > 1 {
                ZStack(alignment: .topLeading) {
                    rail(y(0), y(Double(calls.count - 1))).opacity(0.28)
                    rail(y(from), y(to))
                }
            }
        }
        .overlay(alignment: .topLeading) { if let passed { mark.frame(width: 32, height: 32).offset(x: middle - 16, y: y(passed) - 16) } }
        .padding(.vertical, 6)
        .background(Color.item, in: .rect(cornerRadius: corner))
    }

    private func rail(_ from: CGFloat, _ to: CGFloat) -> some View { Rectangle().fill(colour).frame(width: 6, height: max(0, to - from)).offset(x: middle - 3, y: from) }

    @ViewBuilder private func stop(_ i: Int) -> some View {
        let call = calls[i], ends = i == off, over = Double(i) <= (passed ?? -1) && !ends || i > off ?? .max || call.passes
        let row = HStack(spacing: 10) {
            Text(call.passes ? "" : clock.time(call.at)).font(.footnote).foregroundStyle(ends || i == 0 && !over ? .primary : .secondary).frame(width: time, alignment: .leading)
            dot(ends, over: over).frame(width: 20)
            Text(stopName(call.name)).font(.subheadline).strikethrough(call.passes).lineLimit(isLarge ? 3 : 1).minimumScaleFactor(isLarge ? 0.6 : 1).foregroundStyle(over ? .secondary : .primary)
            Spacer(minLength: 0)
            if call.passes { Text("Won’t stop").font(.footnote).foregroundStyle(.red) } else if stays.contains(call.name) { Text("Stay on").font(.footnote).foregroundStyle(.quiet) }
        }
        .fontWeight(ends ? .bold : .regular).monospacedDigit()
        .padding(.horizontal, 16).frame(height: tall).contentShape(.rect)
        if let onPick, i > 0, !call.passes {
            Button { onPick(i) } label: { row }.buttonStyle(.plain).accessibilityAddTraits(ends ? .isSelected : []).sensoryFeedback(.selection, trigger: ends)
        } else {
            row.accessibilityElement(children: .combine)
        }
    }

    @ViewBuilder private func dot(_ ends: Bool, over: Bool) -> some View {
        ZStack {
            Circle().fill(Color.item).stroke(colour.mix(with: .item, by: over ? 0.6 : 0), lineWidth: 3).frame(width: 9, height: 9)
            RoundedRectangle(cornerRadius: 6).fill(Color.primary).stroke(Color.item, lineWidth: 2.5).frame(width: 18, height: 18).scaleEffect(ends ? 1 : 0.01).opacity(ends ? 1 : 0)
        }
    }
}

/// A row of a list of stops, by the stop's place in it. The stations that a replacement bus leaves out come before the stop after them.
enum StopRow: Hashable { case stop(Int), missed(Int) }
