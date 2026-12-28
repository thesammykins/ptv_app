import BackgroundTasks

/// Looks for a newer timetable once a day while nobody is using the phone. It waits for a charger until the last two weeks
/// of a timetable. iOS stops it when someone picks the phone up, and the next one carries on from there.
@MainActor enum UpdateTask {
    private static let name = "com.sammykins.ptv.timetable"
    private static let day: TimeInterval = 86_400

    /// iOS has to hear of it before the app has finished launching. `then` is what to do with a newer timetable.
    static func register(_ timetables: Timetables, then: @escaping () async -> Void) {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: name, using: .main) { task in
            // The next one is set first, in case iOS ends the app during this one.
            set(after: day, timetables)
            let work = Task {
                let isDone = (try? await timetables.update()) != nil
                if isDone { await then() } else { set(after: day / 24, timetables) }
                task.setTaskCompleted(success: isDone)
            }
            // iOS calls this on a thread of its own.
            task.expirationHandler = { @Sendable in work.cancel() }
        }
    }

    /// Sets the next one, unless it's set already. Setting it again would put it off each time that the app opens.
    static func schedule(_ timetables: Timetables) async {
        // Whether the one that's set needs a charger, or nil when none is.
        let needsPower: Bool? = await withCheckedContinuation { said in
            BGTaskScheduler.shared.getPendingTaskRequests { @Sendable all in said.resume(returning: all.lazy.compactMap { $0 as? BGProcessingTaskRequest }.first?.requiresExternalPower) }
        }
        if needsPower == nil || needsPower == true && timetables.endsSoon { set(after: 0, timetables) }
    }

    private static func set(after wait: TimeInterval, _ timetables: Timetables) {
        let next = BGProcessingTaskRequest(identifier: name)
        next.requiresNetworkConnectivity = true
        next.requiresExternalPower = !timetables.endsSoon
        next.earliestBeginDate = Date(timeIntervalSinceNow: wait)
        try? BGTaskScheduler.shared.submit(next)
    }
}
