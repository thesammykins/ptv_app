import AppIntents
import SwiftUI
import WidgetKit

/// When to leave for home or for work, on the home screen.
struct TripWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "trip", provider: Provider(kept: { TripDesk.kept }, ask: TripDesk.ask)) { TripLook(moment: $0).containerBackground(Color.item, for: .widget) }
            .configurationDisplayName("Home, work").supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

private struct TripLook: View {
    let moment: Moment<TripNews, TripDesk.About>
    @Environment(\.widgetFamily) private var family
    private let clock = Clock()

    var body: some View {
        let about = moment.told.about, isCurrent = about.stepFree == UserDefaults.shared.stepFreeTrips, way = moment.news?.way(about.to), isSmall = family == .systemSmall
        let canShow = isCurrent && (!about.stepFree || way?.trips.unknown == "")
        let trips = canShow ? way?.ahead(moment.now, fresh: !moment.isOld) ?? [] : []
        let link = { (trip: Itinerary) in WidgetLink.trips(to: about.to, fromOther: way?.from != nil, name: trip.name).url }
        let review = isCurrent ? about.reviewFromOther.map { WidgetLink.trips(to: about.to, fromOther: $0, name: nil).url } : nil
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 2) {
                if isSmall { TagButton(tag: about.to, does: about.to.other) } else {
                    ForEach(Tag.allCases, id: \.self) { TagButton(tag: $0, does: $0, isOn: $0 == about.to) }.padding(.leading, -2)
                }
                Spacer(minLength: 4)
                UpdateButton(isDue: moment.isDue)
            }
            .frame(height: 24)
            if let review {
                if isSmall { Words("Step-free access unknown. Open Connie to check.").frame(maxHeight: .infinity, alignment: .bottomLeading) }
                else { Link(destination: review) { Words("Step-free access unknown. Open Connie to check.").frame(maxWidth: .infinity, maxHeight: .infinity) } }
            } else if trips.isEmpty {
                Words(isCurrent ? moment.words(clock) : "Updating trips").frame(maxWidth: .infinity, maxHeight: .infinity, alignment: isSmall ? .bottomLeading : .center)
            } else if isSmall {
                Spacer(minLength: 0)
                OneTrip(trip: trips[0], now: moment.now, clock: clock)
            } else {
                TripRows(trips: trips, link: link, now: moment.now, clock: clock, isTall: family == .systemLarge)
            }
        }
        .widgetURL(about.missing.map { WidgetLink.trips(to: $0, fromOther: false, name: nil).url } ?? (isSmall ? review ?? trips.first.map(link) : nil))
        .dynamicTypeSize(...(family == .systemMedium ? DynamicTypeSize.xxLarge : .xxxLarge))
    }
}

/// Says where the trips go, and changes that. `isOn` is nil for one on its own.
private struct TagButton: View {
    let tag: Tag
    let does: Tag
    var isOn: Bool?

    var body: some View {
        Tool(intent: Go(does)) {
            HStack(spacing: 5) {
                Image(tag.symbol).font(.system(size: 14, weight: .medium))
                Text(tag.name).font(.plex(.subheadline, .semibold)).lineLimit(1)
            }
            .foregroundStyle(isOn == false ? .secondary : .primary)
            .padding(.leading, isOn == nil ? 0 : 8).padding(.trailing, isOn == nil ? 0 : 11).frame(height: 24)
            .background(isOn == true ? AnyShapeStyle(.fill) : AnyShapeStyle(.clear), in: .capsule)
        }
        .accessibilityAddTraits(isOn == true ? .isSelected : [])
        .accessibilityLabel(isOn == nil ? "\(tag.name), change to \(does.name)" : tag.name)
    }
}

/// As many trips as there's room for, all along the same time.
private struct TripRows: View {
    let trips: [Itinerary]
    let link: (Itinerary) -> URL
    let now: Int
    let clock: Clock
    let isTall: Bool
    /// How large the rider has text, against 100 for most people. iOS rounds it to whole pixels, so 1 came out as 1.175 on an iPad.
    @ScaledMetric private var percent = 100.0

    var body: some View {
        GeometryReader { room in
            // The smallest phones and iPads only have room for two when each is a little thinner.
            let most = isTall ? 5 : 2, each = room.size.height / CGFloat(most), text = (isTall ? 26 : min(24, max(22, each - 18))) * percent / 100, high = min(RideBar.high, max(16, each - text - 1))
            let shown = Array(trips.prefix(max(1, min(most, Int((room.size.height + 0.5) / (text + high + 1)))))), scale = Scale(of: shown)
            VStack(spacing: 0) {
                ForEach(shown, id: \.self) { trip in
                    Spacer(minLength: 0)
                    Link(destination: link(trip)) {
                        VStack(alignment: .leading, spacing: 1) {
                            HStack(spacing: 7) {
                                When(trip: trip, clock: clock)
                                Spacer(minLength: 0)
                                if trip.counts(now) { Countdown(until: trip.depart, now: now, clock: clock, fonts: .row) }
                            }
                            .frame(height: text)
                            RideBar(trip: trip, scale: scale, high: high)
                        }
                        .foregroundStyle(.primary).contentShape(.rect)
                        .accessibilityElement(children: .ignore).accessibilityLabel(trip.says(now, clock))
                    }
                }
                if shown.count == 1 { Spacer(minLength: 0) }
            }
        }
        .invalidatableContent()
    }
}

/// The next trip on its own.
private struct OneTrip: View {
    let trip: Itinerary
    let now: Int
    let clock: Clock

    var body: some View {
        VStack(alignment: .leading, spacing: 1) {
            if trip.counts(now) { Countdown(until: trip.depart, now: now, clock: clock, fonts: .large) }
            When(trip: trip, clock: clock, lines: 2)
            RideBar(trip: trip, scale: Scale(of: [trip])).padding(.top, 2)
        }
        .invalidatableContent().accessibilityElement(children: .ignore).accessibilityLabel(trip.says(now, clock))
    }
}

/// When to leave and when it gets there, or why nobody knows.
private struct When: View {
    let trip: Itinerary
    let clock: Clock
    /// How many there's room for.
    var lines = 1

    var body: some View {
        Group { if trip.bused == nil { Text("\(clock.time(trip.depart)) – \(clock.time(trip.arrive))") } else { Text(Bused.words).foregroundStyle(Color.warning) } }
            .font(.plex(.callout, .semibold)).lineLimit(lines).minimumScaleFactor(0.7)
    }
}

/// Each ride along the time that every row shares, with its line's name when that fits, and dots for the walks.
private struct RideBar: View {
    let trip: Itinerary
    /// Nil when nobody knows any times.
    let scale: Scale?
    var high = Self.high
    @Environment(\.widgetRenderingMode) private var mode

    static let high: CGFloat = 22

    var body: some View {
        // The words above say that it's a bus.
        if let bused = trip.bused { SignAndName(line: bused.line.asBus, name: shortName(bused.to)).frame(height: high) } else if let scale {
            GeometryReader { room in
                let x = { (at: Int) in scale.x(at, room.size.width) }, middle = high / 2
                ZStack(alignment: .leading) {
                    Path {
                        for case .walk(let from, let to, _, _) in trip.stages where x(to) - x(from) > 9 {
                            $0.move(to: .init(x: x(from) + 4.5, y: middle))
                            $0.addLine(to: .init(x: x(to) - 4.5, y: middle))
                        }
                    }
                    .stroke(.secondary, style: .init(lineWidth: 3, lineCap: .round, dash: [0, 6]))
                    ForEach(trip.rides.flatMap(\.parts), id: \.self) { part in bar(part, max(4, x(part.arrive) - x(part.depart) - 1)).offset(x: x(part.depart)) }
                }
                .compositingGroup(mode != .fullColor)
            }
            .frame(height: high)
        }
    }

    private func bar(_ part: Riding.Part, _ wide: CGFloat) -> some View {
        RoundedRectangle(cornerRadius: min(7, wide / 2)).fill(part.line.fill).frame(width: wide, height: high)
            .overlay {
                Group {
                    if width(of: part.line.label, 13, 700) + 6 <= wide { Text(part.line.label).font(.custom("IBM Plex Sans", fixedSize: 13).weight(.bold)).fixedSize() } else if wide >= 16 { part.line.glyph.resizable().scaledToFit().frame(width: 15, height: 15) }
                }
                .foregroundStyle(part.line.ink).blendMode(mode == .fullColor ? .normal : .destinationOut)
            }
    }
}

private extension Scale {
    init?(of trips: [Itinerary]) {
        let timed = trips.filter { $0.bused == nil }
        if timed.isEmpty { return nil }
        self.init(over: timed)
    }
}

private extension Itinerary {
    /// Only live times are sure enough to count down to.
    func counts(_ now: Int) -> Bool { bused == nil && rides.first?.late != nil && depart - now < 3_600 }

    /// For someone who can't see it.
    func says(_ now: Int, _ clock: Clock) -> String {
        if let bused { return "\(Bused.words) from \(shortName(bused.from)) to \(shortName(bused.to))" }
        let left = minutes(to: depart, from: now), leave = !counts(now) ? "Leave at \(clock.time(depart))" : left == 0 ? "Leave now" : "Leave in \(left) min"
        let by = rides.flatMap(\.parts).map { "\($0.line.name) \($0.line.kind.word)" }.joined(separator: ", then ")
        return "\(leave), there at \(clock.time(arrive)), \(by.isEmpty ? "on foot" : "by \(by)")"
    }
}
