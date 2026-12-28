import SwiftUI

@main
struct PtvApp: App {
    @UIApplicationDelegateAdaptor private var delegate: AppDelegate
    @State private var parts: Parts
    @Environment(\.scenePhase) private var phase

    init() {
        let parts = Parts()
        _parts = State(initialValue: parts)
        AppDelegate.onToken = parts.push.arrive
        UpdateTask.register(parts.timetables, then: parts.watcher.plan)
        WatchTask.register(parts.watcher)
    }

    var body: some Scene {
        WindowGroup { RootView(parts: parts) }
            .onChange(of: phase) {
                guard phase == .background else { return }
                WatchTask.schedule(parts.watcher)
                Task { await UpdateTask.schedule(parts.timetables) }
            }
    }
}
