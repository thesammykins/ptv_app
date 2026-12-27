import SwiftUI

/// What to do at one place on a walk.
struct Turn: Hashable {
    /// Apple's own words, such as `Take a slight left turn onto Wellington St`.
    let said: String
    /// How far into the walk it is, in metres.
    let at: Double

    /// The same in fewer words, such as `Slight left on Wellington St`, with what it looks like.
    func words(to goal: String) -> (symbol: String, text: String) {
        let text = said.replacing("the sidewalk", with: "the footpath").replacing(/\b[Bb]ear (left|right)/) { "take a slight \($0.1)" }
        if let start = text.firstMatch(of: /^Start on (.+)/) { return ("arrow.up", "Along \(start.1)") }
        if text.hasPrefix("Arrive") { return ("flag", goal) }
        if text.hasPrefix("The destination") { return ("flag", text.replacing("The destination", with: goal)) }
        if let turn = text.firstMatch(of: /^(.*?)[TtMm]ake a (slight |sharp )?(left|right)(?: turn)?(?: onto (.+))?$/) {
            let way = "\(turn.2 ?? "")\(turn.3)" + (turn.4.map { " on \($0)" } ?? "")
            return ("arrow.turn.up.\(turn.3)", turn.1.isEmpty ? way.upperFirst : "\(turn.1)\(turn.1.hasSuffix("and ") ? "go " : "")\(way)")
        }
        return ("arrow.up", text.replacing("Continue onto", with: "Straight on to").replacing("Proceed to the route", with: "Walk to the street"))
    }
}

/// Every turn of a walk. The ones that the rider has passed are dim.
struct TurnList: View {
    let walk: Footpath
    /// Where it ends.
    let goal: String
    /// How far the rider has walked, in metres.
    let gone: Double
    @ScaledMetric(relativeTo: .body) private var symbol = 24

    var body: some View {
        VStack(spacing: 0) {
            ForEach(Array(walk.turns.enumerated()), id: \.offset) { i, turn in
                let words = turn.words(to: goal), next = i + 1 < walk.turns.count ? walk.turns[i + 1] : nil
                WordsAndCount {
                    HStack(spacing: 12) {
                        Image(systemName: words.symbol).frame(width: symbol).accessibilityHidden(true)
                        Text(words.text).multilineTextAlignment(.leading)
                    }
                } count: {
                    if let next { Text(length(next.at - turn.at)).font(.subheadline).foregroundStyle(.secondary).monospacedDigit() }
                }
                .foregroundStyle(next.map { $0.at < gone } ?? false ? .secondary : .primary)
                .padding(.vertical, 5).frame(minHeight: 44).accessibilityElement(children: .combine)
            }
        }
        .padding(.horizontal, edge).animation(.move, value: gone)
    }

    private func length(_ metres: Double) -> String { metres < 995 ? "\(max(10, Int((metres / 10).rounded()) * 10)) m" : "\((metres / 1_000).formatted(.number.precision(.fractionLength(1)))) km" }
}
