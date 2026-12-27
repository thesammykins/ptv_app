import SwiftUI

@main
struct PtvApp: App {
    @State private var parts: Parts
    @Environment(\.scenePhase) private var phase

    init() {
        let parts = Parts()
        _parts = State(initialValue: parts)
        UpdateTask.register(parts.timetables)
    }

    var body: some Scene {
        WindowGroup { RootView(parts: parts) }
            .onChange(of: phase) { if phase == .background { Task { await UpdateTask.schedule(parts.timetables) } } }
    }
}
