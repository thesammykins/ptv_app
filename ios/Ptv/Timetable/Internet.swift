import Foundation
import Network
import Observation

/// What a download may go over.
enum Connection: Hashable, Sendable {
    /// Wi-Fi, for something that nobody waits for. Low Data Mode is about those.
    case quiet
    /// Wi-Fi, and anything else that costs nothing by the megabyte.
    case free
    /// The rider's mobile data.
    case paid
}

extension URLRequest {
    /// iOS holds to this even when the phone changes to another connection halfway.
    mutating func keep(to connection: Connection) {
        allowsExpensiveNetworkAccess = connection == .paid
        allowsConstrainedNetworkAccess = connection != .quiet
    }
}

/// The connection that the phone has now.
@MainActor @Observable final class Internet {
    /// Nil when there's none.
    private(set) var connection: Connection?
    /// How often it has changed, because another connection is worth another try. It's 0 until iOS has said what there is.
    private(set) var changes = 0

    init() {
        Task { [weak self] in
            var last: NWPath?
            for await path in NWPathMonitor() where path != last {
                guard let self else { return }
                last = path
                connection = path.status != .satisfied ? nil : path.isExpensive ? .paid : .free
                changes += 1
            }
        }
    }
}
