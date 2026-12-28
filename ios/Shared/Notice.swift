/// One of PTV's notices.
struct Notice: Codable, Hashable, Identifiable {
    /// Stays the same while PTV changes the rest.
    let id: String
    /// What is wrong, in a few words. `text` can start with the same ones.
    let title: String
    let text: String
    /// Whether it could spoil a trip now, and isn't work that PTV planned.
    let trouble: Bool
    /// Minutes that it says a trip could take on top.
    let extra: Int?
}

extension Notice {
    /// What it says after its title.
    var rest: String {
        let more = text.hasPrefix(title) ? String(text.dropFirst(title.count)) : text
        return String(more.drop { $0 == "." || $0 == " " }).upperFirst
    }
}

/// What the planner finds, and what a server's alert holds.
struct Troubles: Decodable {
    let troubles: [Trouble]
}

/// A notice about trouble now, and which of the lines it's about.
struct Trouble: Decodable, Hashable {
    let notice: Notice
    let lines: [String]
}

extension String {
    var upperFirst: String { prefix(1).uppercased() + dropFirst() }
}
