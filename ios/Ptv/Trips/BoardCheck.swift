import SwiftUI

/// Checks access for the exact service and stops picked on a line or vehicle screen.
@MainActor struct BoardCheck: ViewModifier {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    let selection: RideKey?
    @Binding var checking: Bool
    let here: Here?
    @State private var pending: Following?
    @State private var problem: String?

    private struct Check: Equatable {
        let ride: RideKey?
        let stepFree: Bool
    }

    func body(content: Content) -> some View {
        let check = Check(ride: selection, stepFree: parts.stepFree)
        content
            .onChange(of: check) { checking = false; pending = nil; problem = nil }
            .onDisappear { checking = false; pending = nil; problem = nil }
            .task(id: checking ? check : nil) {
                guard checking, let ride = check.ride else { return }
                defer { if !Task.isCancelled { checking = false } }
                do {
                    let trip = try await parts.board(ride, from: here, planner, stepFree: check.stepFree)
                    guard !Task.isCancelled, checking, parts.stepFree == check.stepFree else { return }
                    if trip.itinerary.unknown.isEmpty { start(trip) } else { pending = trip }
                } catch {
                    guard !Task.isCancelled, checking, check.stepFree, parts.stepFree else { return }
                    problem = (error as? RefusedError)?.errorDescription ?? "Connie couldn’t check step-free access for this trip."
                }
            }
            .alert("Step-free access unknown", isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }), presenting: pending) { trip in
                Button("Take this unconfirmed trip") { if parts.stepFree { start(trip) } }
                Button("Cancel", role: .cancel) {}
            } message: { trip in Text(trip.itinerary.unknown) }
            .alert("Step-free trip unavailable", isPresented: Binding(get: { problem != nil }, set: { if !$0 { problem = nil } })) {
                Button("OK", role: .cancel) {}
            } message: { Text(problem ?? "") }
    }

    private func start(_ trip: Following) {
        parts.follower.start(trip)
        screens.show(.way)
    }
}
