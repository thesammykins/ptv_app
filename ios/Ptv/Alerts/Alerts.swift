/// What a server needs to alert this phone. It goes to the app, sealed, or to a topic that the rider reads in ntfy.
struct Alerts: Codable, Hashable {
    /// As Web Push has it.
    struct Address: Codable, Hashable {
        let endpoint: String
        let p256dh: String
        let auth: String
    }

    /// The rider's travel times, in minutes after midnight.
    struct When: Codable, Hashable {
        let days: [Int]
        let times: [Span]
    }

    var to: Address?
    var ntfy: String?
    let lines: [String]
    let when: When
}
