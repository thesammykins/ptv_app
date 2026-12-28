import Foundation

/// Lets one phone join the server at `host`, once.
struct Invitation: Identifiable, Hashable {
    let host: String
    let code: String
    var id: Self { self }

    /// Reads the link that a server gives, or the one that its page opens the app with.
    init?(_ link: String) {
        let link = link.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let found = link.wholeMatch(of: /(?:https:\/\/)?([A-Za-z0-9.-]+(?::[0-9]+)?)\/join#([A-Za-z0-9-]+)/) ?? link.wholeMatch(of: /ptv:\/\/([A-Za-z0-9.-]+(?::[0-9]+)?)\/join\?code=([A-Za-z0-9-]+)/) else { return nil }
        (host, code) = (found.1.lowercased(), String(found.2))
    }
}
