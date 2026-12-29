/// The buses that trips between home and work use through the week. A widget hasn't the memory to open every bus in Victoria, so it
/// opens those near either end and these.
struct Commute: Codable {
    let home: Place
    let work: Place
    /// When the timetable that they're from was made.
    let builtAt: Int
    let buses: [String]

    private static let file = Kept<Commute>(name: "commute.json")

    /// What the app found out about these places, or nil until it has looked.
    static func between(_ home: Place?, _ work: Place?) -> Commute? { file.read().flatMap { $0.home.isSame(home) && $0.work.isSame(work) ? $0 : nil } }

    func keep() { Self.file.write(self) }
}
