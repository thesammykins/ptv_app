import SwiftUI

/// The app's own spring, for what the system doesn't move.
extension Animation {
    static let move = snappy(duration: 0.4)
}

/// How long until something leaves, or when it does. It's struck out when it won't.
struct Countdown: View {
    /// What it says the minutes in, or the time when nothing counts down.
    struct Fonts {
        var minutes = Font.plex(.largeTitle, .bold)
        var time = Font.plex(.title2, .semibold)
        var unit = Font.plex(.footnote, .medium)
    }

    private let at: Int
    private let counts: Bool
    private let isOff: Bool
    private let now: Int
    private let clock: Clock
    private let fonts: Fonts

    init(due: Due, now: Int, clock: Clock, fonts: Fonts = Fonts()) { (at, counts, isOff, self.now, self.clock, self.fonts) = (due.at, due.counts(now), due.gone != .no, now, clock, fonts) }

    /// Until the rider has to set out, which has a live time behind it.
    init(until at: Int, now: Int, clock: Clock, fonts: Fonts) { (self.at, counts, isOff, self.now, self.clock, self.fonts) = (at, true, false, now, clock, fonts) }

    var body: some View {
        let left = minutes(to: at, from: now), text = !counts ? clock.time(at) : left == 0 ? "Now" : "\(left)", hasUnit = counts && left > 0
        HStack(alignment: .firstTextBaseline, spacing: 3) {
            Text(text)
                .font(counts ? fonts.minutes : fonts.time)
                .strikethrough(isOff)
                .contentTransition(.numericText(countsDown: true))
            if hasUnit { Text("min").font(fonts.unit) }
        }
        .lineLimit(1).fixedSize()
        .animation(.move, value: counts ? left : at)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(hasUnit ? "\(text) min" : text)
    }
}

extension Due {
    /// Whether to count down to it. Only live times are sure enough, and past an hour a clock is easier.
    func counts(_ now: Int) -> Bool { gone == .no && late != nil && at - now < 3_600 }
}
