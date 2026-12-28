import CryptoKit
import Foundation

/// The keys that open what a server seals for this phone, as Web Push has them.
struct Letterbox: Codable {
    private let key: Data
    let secret: Data

    /// The one that this phone has, or a new one.
    static func own() -> Letterbox {
        if let kept { return kept }
        let new = Letterbox(key: P256.KeyAgreement.PrivateKey().rawRepresentation, secret: Data((0..<16).map { _ in UInt8.random(in: 0...255) }))
        Keychain.write(.letterbox, try? JSONEncoder().encode(new))
        return new
    }

    static var kept: Letterbox? { Keychain.read(.letterbox).flatMap { try? JSONDecoder().decode(Letterbox.self, from: $0) } }

    var publicKey: Data { try! P256.KeyAgreement.PrivateKey(rawRepresentation: key).publicKey.x963Representation }

    /// What a letter says, or nil when it isn't for this phone or someone has changed it. RFC 8291 has the rules.
    func open(_ letter: Data) -> Data? {
        // The salt, the size of a record, and the key that was used once, which is always 65 bytes long.
        let letter = Data(letter), salt = letter.prefix(16), from = letter.dropFirst(21).prefix(65), sealed = letter.dropFirst(86)
        guard sealed.count > 16, letter[20] == 65, let theirs = try? P256.KeyAgreement.PublicKey(x963Representation: from), let mine = try? P256.KeyAgreement.PrivateKey(rawRepresentation: key), let shared = try? mine.sharedSecretFromKeyAgreement(with: theirs) else { return nil }
        let first = shared.hkdfDerivedSymmetricKey(using: SHA256.self, salt: secret, sharedInfo: Data("WebPush: info\0".utf8) + publicKey + from, outputByteCount: 32)
        let derived = { (what: String, bytes: Int) in HKDF<SHA256>.deriveKey(inputKeyMaterial: first, salt: salt, info: Data("Content-Encoding: \(what)\0".utf8), outputByteCount: bytes) }
        guard let nonce = try? derived("nonce", 12).withUnsafeBytes({ try AES.GCM.Nonce(data: $0) }), let box = try? AES.GCM.SealedBox(nonce: nonce, ciphertext: sealed.dropLast(16), tag: sealed.suffix(16)), let plain = try? AES.GCM.open(box, using: derived("aes128gcm", 16)) else { return nil }
        // A 2 ends what it says, and zeros can follow.
        guard let end = plain.lastIndex(where: { $0 != 0 }), plain[end] == 2 else { return nil }
        return Data(plain[..<end])
    }
}
