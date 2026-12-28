import UserNotifications

/// What an alert says.
struct Said: Codable, Hashable {
    let title: String
    let text: String
}

/// Something to tell the rider about `lines` that they follow.
struct LineNews {
    /// What they'll have heard about then.
    let ids: [String]
    let lines: [Line]
    let said: Said

    /// One fault can be a notice for each line that it's on.
    static func about(_ troubles: [Trouble], on lines: [Line]) -> [LineNews] {
        Dictionary(grouping: troubles) { Said(title: $0.notice.title, text: $0.notice.rest) }.map { said, same in
            let about = same.flatMap(\.lines)
            return LineNews(ids: same.map(\.notice.id), lines: lines.filter { about.contains($0.id) }, said: said)
        }
    }

    /// Work that PTV planned can wait until they look. They won't find it on the line's screen yet, so the alert takes its words there.
    func request(isPlanned: Bool = false, after: UNNotificationTrigger? = nil) -> UNNotificationRequest {
        let notice = UNMutableNotificationContent()
        write(on: notice)
        if isPlanned {
            notice.userInfo.merge(["title": said.title, "text": said.text]) { $1 }
            (notice.interruptionLevel, notice.sound) = (.passive, nil)
        }
        return UNNotificationRequest(identifier: ids[0], content: notice, trigger: after)
    }

    func write(on notice: UNMutableNotificationContent) {
        // iOS cuts a subtitle off after one line of about this many letters.
        let fits = said.title.count <= 36
        notice.title = list(lines.map(\.spoken))
        notice.subtitle = fits ? said.title : ""
        notice.body = fits ? said.text : [said.title, said.text].filter { !$0.isEmpty }.joined(separator: said.title.hasSuffix(".") ? " " : ". ")
        notice.userInfo = ["line": lines.first?.id ?? ""]
        notice.sound = .default
    }
}

extension UserDefaults {
    /// What the app and `Alert` both read.
    static var shared: UserDefaults { UserDefaults(suiteName: "group.com.sammykins.ptv")! }
}

/// The notices that the rider has heard about, by their IDs. The app and `Alert` both write this, so neither remembers it.
struct Heard {
    let kept: UserDefaults

    /// Whether anything has come from the server since the app last told it where to send alerts.
    var hasArrived: Bool {
        get { kept.bool(forKey: "arrived") }
        nonmutating set { kept.set(newValue, forKey: "arrived") }
    }

    private var ids: [String] { kept.stringArray(forKey: "heard") ?? [] }

    func isNew(_ id: String) -> Bool { !ids.contains(id) }

    /// The rider knows about these now.
    func add(_ new: [String]) {
        let before = ids
        if new.allSatisfy(before.contains) { return }
        // PTV has about 260 notices at once in all of Victoria.
        kept.set(Array((before.filter { !new.contains($0) } + new).suffix(300)), forKey: "heard")
    }
}

private extension Line {
    /// Such as `Belgrave`, or `Tram 86` where a number says too little by itself.
    var spoken: String { kind == .train || !(name.first?.isNumber ?? false) ? name : "\(kind.word.upperFirst) \(name)" }
}

/// Such as `Reservoir, Epping and Mernda`.
func list(_ items: [String], and: String = "and") -> String {
    items.count < 2 ? items.joined() : items.dropLast().joined(separator: ", ") + " \(and) " + items.last!
}
