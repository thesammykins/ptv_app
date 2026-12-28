import SwiftUI

/// Follows a line, or stops following it. The app has to be allowed to alert the rider first, and the first line that they
/// follow asks when they travel.
struct FollowButton: View {
    let watcher: Watcher
    let line: Line
    /// Where the rider would get on.
    let spot: Here?
    /// The notices that are on the screen already.
    var seen: [String] = []
    @State private var isRefused = false
    /// Whether the rider has gone to iOS's own settings to allow it.
    @State private var isAway = false
    @State private var asksWhen = false
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var phase

    var body: some View {
        let isOn = watcher.follows.has(line)
        Button("Follow \(line.asTrain.name)", image: isOn ? .following : .follow) { if isOn { watcher.follows.unfollow(line) } else { Task { await follow() } } }
            .labelStyle(.iconOnly).contentTransition(.symbolEffect(.replace)).accessibilityAddTraits(.isToggle).accessibilityValue(isOn ? "On" : "Off").sensoryFeedback(.selection, trigger: isOn)
            .alert("Notifications are off", isPresented: $isRefused) {
                Button("Not now", role: .cancel) {}
                Button("Settings") {
                    isAway = true
                    openURL(URL(string: UIApplication.openNotificationSettingsURLString)!)
                }
            } message: { Text("To follow a line, turn them on in Settings.") }
            .onChange(of: phase) {
                guard phase == .active, isAway else { return }
                isAway = false
                Task {
                    await watcher.check()
                    if watcher.isAllowed { await follow() }
                }
            }
            .sheet(isPresented: $asksWhen) { TravelSheet(follows: watcher.follows) }
    }

    private func follow() async {
        guard let spot else { return }
        switch await watcher.ask() {
        case true?:
            watcher.follows.follow(line, from: spot, seen: seen)
            asksWhen = watcher.follows.said == nil
        case false?: isRefused = true
        case nil: break
        }
    }
}
