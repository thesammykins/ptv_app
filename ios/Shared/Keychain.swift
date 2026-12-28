import Foundation
import Security

/// What only this phone may know. None of it goes into a backup.
enum Keychain {
    enum Name: String { case live, timetable, server, letterbox }

    private static func query(_ name: Name) -> [CFString: Any] {
        var query: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: "com.sammykins.ptv", kSecAttrAccount: name.rawValue, kSecUseDataProtectionKeychain: true]
        // `Alert` opens letters too.
        if name == .letterbox { query[kSecAttrAccessGroup] = "group.com.sammykins.ptv" }
        return query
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
