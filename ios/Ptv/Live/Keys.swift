import Foundation
import Observation
import Security
import Synchronization

/// The rider's own ID and key for PTV's Timetable API, which has the notices about buses and V/Line.
struct TimetableKey: Codable, Equatable, Sendable {
    let id: String
    let secret: String
}

/// The rider's own keys, in the phone's keychain.
@Observable final class Keys: Sendable {
    @ObservationIgnored private let kept: Mutex<(live: String?, timetable: TimetableKey?)>

    init() { kept = Mutex((Keychain.read(.live).map { String(decoding: $0, as: UTF8.self) }, Keychain.read(.timetable).flatMap { try? JSONDecoder().decode(TimetableKey.self, from: $0) })) }

    /// For Transport Victoria's live feeds.
    var live: String? {
        get {
            access(keyPath: \.live)
            return kept.withLock { $0.live }
        }
        set {
            withMutation(keyPath: \.live) { kept.withLock { $0.live = newValue } }
            Keychain.write(.live, newValue.map { Data($0.utf8) })
        }
    }

    var timetable: TimetableKey? {
        get {
            access(keyPath: \.timetable)
            return kept.withLock { $0.timetable }
        }
        set {
            withMutation(keyPath: \.timetable) { kept.withLock { $0.timetable = newValue } }
            Keychain.write(.timetable, newValue.flatMap { try? JSONEncoder().encode($0) })
        }
    }
}

/// What only this phone may know. None of it goes into a backup.
enum Keychain {
    enum Name: String { case live, timetable, server }

    private static func query(_ name: Name) -> [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: "com.sammykins.ptv", kSecAttrAccount: name.rawValue, kSecUseDataProtectionKeychain: true]
    }

    static func read(_ name: Name) -> Data? {
        var found: CFTypeRef?
        SecItemCopyMatching(query(name).merging([kSecReturnData: true]) { $1 } as CFDictionary, &found)
        return found as? Data
    }

    static func write(_ name: Name, _ data: Data?) {
        SecItemDelete(query(name) as CFDictionary)
        guard let data else { return }
        SecItemAdd(query(name).merging([kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]) { $1 } as CFDictionary, nil)
    }
}
