import Foundation

/// What the app shares with its extensions.
let group = "group.com.sammykins.ptv"

extension UserDefaults {
    static var shared: UserDefaults { UserDefaults(suiteName: group)! }

    var stepFreeTrips: Bool {
        get { bool(forKey: "stepFreeTrips") }
        set { set(newValue, forKey: "stepFreeTrips") }
    }
}

extension URL {
    static var shared: URL { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)! }
}
