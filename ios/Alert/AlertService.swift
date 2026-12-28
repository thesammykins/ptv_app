import UserNotifications

/// Opens an alert that a server sealed for this phone, before iOS shows it. Nobody on the way could read it, so until then it
/// says only that there's trouble.
final class AlertService: UNNotificationServiceExtension {
    override func didReceive(_ request: UNNotificationRequest, withContentHandler show: @escaping (UNNotificationContent) -> Void) {
        let notice = request.content.mutableCopy() as! UNMutableNotificationContent, heard = Heard(kept: .shared), center = UNUserNotificationCenter.current()
        defer { show(notice) }
        guard let sealed = notice.userInfo["sealed"] as? String, let letter = Data(base64Encoded: sealed), let said = Letterbox.kept?.open(letter), let troubles = try? JSONDecoder().decode(Troubles.self, from: said).troubles else { return }
        heard.hasArrived = true
        // The first has no trouble in it, and only shows that they arrive.
        if troubles.isEmpty {
            (notice.title, notice.body, notice.sound, notice.interruptionLevel) = ("Alerts work", "Trouble on your lines will show up here", nil, .passive)
            return
        }
        let news = LineNews.about(troubles, on: lines).filter { !$0.lines.isEmpty }, new = news.filter { $0.ids.contains(where: heard.isNew) }
        guard let first = new.first ?? news.first else { return }
        first.write(on: notice)
        // iOS shows this one whatever it is. When the app found the trouble first, it takes that alert's place in silence. A passive
        // one would do that too, but iOS keeps those out of sight on the lock screen.
        if new.isEmpty {
            notice.sound = nil
            center.removeDeliveredNotifications(withIdentifiers: first.ids)
        }
        new.dropFirst().forEach { center.add($0.request()) }
        heard.add(troubles.map(\.notice.id))
    }

    private struct Followed: Decodable { let line: Line }

    private var lines: [Line] { UserDefaults.shared.data(forKey: "follows.lines").flatMap { try? JSONDecoder().decode([Followed].self, from: $0) }?.map(\.line) ?? [] }
}
