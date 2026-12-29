import Foundation

/// What the app shares with its extensions.
let group = "group.com.sammykins.ptv"

extension UserDefaults {
    static var shared: UserDefaults { UserDefaults(suiteName: group)! }
}

extension URL {
    static var shared: URL { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)! }
}
