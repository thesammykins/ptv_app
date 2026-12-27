import SwiftUI

/// While there is no timetable, nothing else can work. Only `onAllow` lets the next one use the rider's mobile data.
struct TimetableScreen: View {
    let state: Timetables.State
    let onAllow: (Loaded?) -> Void
    let onRetry: () -> Void
    @Environment(\.isLarge) private var isLarge

    var body: some View {
        GeometryReader { room in
            ScrollView {
                // The top stays where it is when what's below it changes.
                content.buttonBorderShape(.roundedRectangle(radius: corner)).controlSize(.large).frame(maxWidth: 440, alignment: .leading)
                    .padding(24).padding(.top, room.size.height * (isLarge ? 0.05 : 0.32)).frame(maxWidth: .infinity)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 20) {
            switch state {
            case .opening, .ready: EmptyView()
            case .downloading(let loaded, let isFree):
                heading("Getting the timetable")
                progress(loaded)
                // Once it's all here, there's nothing left to stop.
                if let loaded, !isFree, loaded.have < loaded.most {
                    Text("\(megabytes(loaded.have)) of \(megabytes(loaded.most)) MB").monospacedDigit().foregroundStyle(.secondary)
                    Button("Stop") { onAllow(nil) }.fontWeight(.medium).buttonStyle(.glass)
                }
            case .ended(let day, let loaded):
                heading("The timetable ended on \(dayAndMonth(day))")
                if let loaded {
                    if loaded.have > 0 { progress(loaded) }
                    Button("Use up to \(megabytes(loaded.most) - megabytes(loaded.have)) MB of mobile data") { onAllow(loaded) }.fontWeight(.medium).buttonStyle(.glassProminent)
                }
            case .offline(let loaded):
                heading("Connect to the internet to get the timetable")
                if let loaded { progress(loaded) }
            case .missing(let why):
                heading(why == .unanswered ? "The timetable didn’t arrive" : "The timetable didn’t open")
                Button("Try again", action: onRetry).fontWeight(.medium).buttonStyle(.glassProminent)
            }
        }
    }

    private func heading(_ text: String) -> some View { Text(text).font(.title2.bold()).fixedSize(horizontal: false, vertical: true) }

    private func progress(_ loaded: Loaded?) -> some View { ProgressView(value: loaded.map { Double($0.have) / Double($0.most) } ?? 0).animation(.default, value: loaded) }

    private func megabytes(_ bytes: Int) -> Int { bytes / 1_000_000 }
}
