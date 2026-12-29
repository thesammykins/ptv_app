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

    let due: Due
    let now: Int
    let clock: Clock
    var fonts = Fonts()

    var body: some View {
        let left = minutes(to: due.at, from: now), counts = due.counts(now)
        HStack(alignment: .firstTextBaseline, spacing: 3) {
            Text(!counts ? clock.time(due.at) : left == 0 ? "Now" : "\(left)")
                .font(counts ? fonts.minutes : fonts.time)
                .strikethrough(due.gone != .no)
                .contentTransition(.numericText(countsDown: true))
            if counts, left > 0 { Text("min").font(fonts.unit) }
        }
        .lineLimit(1).fixedSize()
        .animation(.move, value: counts ? left : due.at)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(due.says(now, clock))
    }
}

extension Due {
    /// Whether to count down to it. Only live times are sure enough, and past an hour a clock is easier.
    func counts(_ now: Int) -> Bool { gone == .no && late != nil && at - now < 3_600 }

    /// Such as `5 min` or `5:45`.
    func says(_ now: Int, _ clock: Clock) -> String {
        let left = minutes(to: at, from: now)
        return !counts(now) ? clock.time(at) : left == 0 ? "Now" : "\(left) min"
    }
}
