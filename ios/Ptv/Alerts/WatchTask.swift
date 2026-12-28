import BackgroundTasks

/// Looks for trouble on the lines that the rider follows, while they travel and the app is out of sight. This asks for every
/// 15 minutes. iOS goes by how often someone uses the app, and can take hours or never let it.
@MainActor enum WatchTask {
    private static let name = "com.sammykins.ptv.lines"

    /// iOS has to hear of it before the app has finished launching.
    static func register(_ watcher: Watcher) {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: name, using: .main) { task in
            let work = Task {
                await watcher.check()
                // The next one is set first, in case iOS ends the app during this one.
                schedule(watcher)
                await watcher.look()
                task.setTaskCompleted(success: !Task.isCancelled)
            }
            // iOS calls this on a thread of its own.
            task.expirationHandler = { @Sendable in work.cancel() }
        }
    }

    /// Sets the next one, in place of one that's set already.
    static func schedule(_ watcher: Watcher) {
        guard let at = watcher.next else { return BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: name) }
        let next = BGAppRefreshTaskRequest(identifier: name)
        next.earliestBeginDate = Date(timeIntervalSinceNow: Double(at - watcher.now()))
        try? BGTaskScheduler.shared.submit(next)
    }
}
