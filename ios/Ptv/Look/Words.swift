import Foundation

/// Melbourne's own days and hours, wherever the phone is.
let melbourne = {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "Australia/Melbourne")!
    return calendar
}()

private func at(_ time: Int) -> Date { Date(timeIntervalSince1970: TimeInterval(time)) }

func hour(_ time: Int) -> Int { melbourne.component(.hour, from: at(time)) }

func isSameDay(_ a: Int, _ b: Int) -> Bool { melbourne.isDate(at(a), inSameDayAs: at(b)) }

/// Counted from 1 January 1970, as the planner counts them.
func day(of time: Int) -> Int {
    let parts = melbourne.dateComponents([.year, .month, .day], from: at(time))
    var utc = Calendar(identifier: .gregorian)
    utc.timeZone = .gmt
    return Int(utc.date(from: parts)!.timeIntervalSince1970) / 86_400
}

/// Such as `28 March`, for a day counted from 1 January 1970.
func dayAndMonth(_ day: Int) -> String {
    Date(timeIntervalSince1970: TimeInterval(day * 86_400)).formatted(Date.FormatStyle(timeZone: .gmt).day().month(.wide))
}

/// Such as `today`, `tomorrow`, `Friday` or `Friday 8 January`.
func dayName(_ day: Int, today: Int) -> String {
    if day - today < 2 { return day == today ? "today" : "tomorrow" }
    let style = Date.FormatStyle(timeZone: .gmt).weekday(.wide)
    return Date(timeIntervalSince1970: TimeInterval(day * 86_400)).formatted(day - today < 7 ? style : style.day().month(.wide))
}

/// Such as `1 h 5 min`.
func length(_ from: Int, _ to: Int) -> String {
    let all = (to - from + 30) / 60
    return [all >= 60 ? "\(all / 60) h" : nil, all % 60 > 0 || all == 0 ? "\(all % 60) min" : nil].compactMap(\.self).joined(separator: " ")
}

/// Writes times the way the phone is set to.
struct Clock: Equatable {
    var hours24 = !(DateFormatter.dateFormat(fromTemplate: "j", options: 0, locale: .current)?.contains("a") ?? true)

    /// Such as `5:45`, where the rider can tell which half of the day it is.
    func time(_ time: Int) -> String {
        let parts = melbourne.dateComponents([.hour, .minute], from: at(time))
        let hour = hours24 ? parts.hour! : (parts.hour! + 11) % 12 + 1
        return "\(hour):" + (parts.minute! < 10 ? "0" : "") + "\(parts.minute!)"
    }

    /// Such as `5:45 pm`.
    func full(_ at: Int) -> String { hours24 ? time(at) : "\(time(at)) \(hour(at) < 12 ? "am" : "pm")" }

    /// Such as `5:45`, or `5:45 am` when that isn't today.
    func on(_ at: Int, now: Int) -> String { isSameDay(at, now) ? time(at) : full(at) }
}

/// The day of a service that leaves then, as riders think of it.
func tonight(_ at: Int) -> String { (4...16).contains(hour(at)) ? "today" : "tonight" }

/// Such as `Reservoir, Epping and Mernda`.
func list(_ items: [String], and: String = "and") -> String {
    items.count < 2 ? items.joined() : items.dropLast().joined(separator: ", ") + " \(and) " + items.last!
}

func some(_ n: Int, _ what: String) -> String { n == 1 ? "1 \(what)" : "\(n) \(what)s" }

/// Whole minutes to walk somewhere, and never none.
func walkMinutes(_ seconds: Int) -> Int { max(1, (seconds + 30) / 60) }

func minutes(to at: Int, from now: Int) -> Int { max(0, (at - now) / 60) }

func late(_ seconds: Int?) -> String? { seconds.flatMap { $0 >= 60 ? "\($0 / 60) min late" : nil } }

extension Kind {
    var word: String { rawValue }
    var words: String { word + (self == .bus || self == .coach ? "es" : "s") }
}

extension Line {
    /// Such as `Mernda bus` for the one that stands in for its trains, where nothing else says that it's a bus.
    var label: String { replaces ? "\(name) bus" : name }

    /// The bus that suddenly stands in for this line's trains.
    var asBus: Line { Line(id: id, name: name, kind: .bus, replaces: true, trains: trains, live: live, colour: colour) }
}

extension Notice {
    /// What it says after its title.
    var rest: String {
        let more = text.hasPrefix(title) ? String(text.dropFirst(title.count)) : text
        return String(more.drop { $0 == "." || $0 == " " }).upperFirst
    }

    /// Such as `Allow up to 30 min extra`.
    var allow: String? { extra.map { "Allow up to \($0) min extra" } }

    /// What it asks riders on their way to do.
    var advice: String? { text.components(separatedBy: ". ").first { $0.hasPrefix("Check ") }.map { $0.hasSuffix(".") ? String($0.dropLast()) : $0 } }
}

extension String {
    var upperFirst: String { prefix(1).uppercased() + dropFirst() }

    fileprivate func without(suffix: String) -> String { hasSuffix(suffix) ? String(dropLast(suffix.count)) : self }
}

/// PTV writes a tram stop's number as `138-Luna Park` or `Spencer St #122`.
func stopNumber(_ name: String) -> String? {
    if let found = name.firstMatch(of: /^(\d+\w?)-/) { return String(found.1) }
    return name.firstMatch(of: /\ #(\w+)$/).map { String($0.1) }
}

/// A stop without its number, such as `Luna Park` or `Clifton Hill Station`.
func stopName(_ name: String) -> String {
    name.replacing(/^\d+\w?-/, with: "").replacing(/\ #\w+$/, with: "").replacing(" Railway Station", with: " Station")
}

/// Such as `Clifton Hill`, where it can only be a station.
func shortName(_ name: String) -> String { stopName(name).without(suffix: " Station") }

/// The last street of a corner, which is the one across the line.
func street(_ name: String) -> String { shortName(name).components(separatedBy: "/").last! }

/// What the front of the vehicle says. Trams that stop short add a stop number.
func sign(_ toward: String) -> String { toward.replacing(/\ - Stop \w+$/, with: "").without(suffix: " Station") }
