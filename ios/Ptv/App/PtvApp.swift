import SwiftUI

@main
struct PtvApp: App {
    @State private var parts = Parts()

    var body: some Scene {
        WindowGroup { RootView(parts: parts) }
    }
}
