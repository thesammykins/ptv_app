import SwiftUI

/// What the app says on every trip.
struct SpeechPage: View {
    let choice: SpeechChoice
    let voice: Voice

    var body: some View {
        Form { Choices(speech: Binding { choice.usual } set: { choice.said = $0 }, voice: voice) }
            .barTitle(spokenDirections)
            .onDisappear(perform: voice.stop)
    }
}

/// Asks what to say out loud, on the rider's first trip. Closing it keeps what it shows.
struct SpeechSheet: View {
    let choice: SpeechChoice
    let voice: Voice
    @State private var speech = Speech()
    @State private var height: CGFloat = 480
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Form { Choices(speech: $speech, voice: voice, question: "What should Connie say out loud?") }
            .scrollBounceBehavior(.basedOnSize).contentMargins(.top, 8, for: .scrollContent)
            .safeAreaBar(edge: .bottom) {
                Button { dismiss() } label: { Text("Done").font(.plex(.headline, .semibold)).frame(maxWidth: .infinity, minHeight: 34) }
                    .buttonStyle(.glassProminent).buttonBorderShape(.capsule).padding(.horizontal, edge).padding(.bottom, 8)
            }
            .onScrollGeometryChange(for: CGFloat.self) { $0.contentSize.height + $0.contentInsets.top + $0.contentInsets.bottom } action: { height = $1 }
            .presentationDetents([.height(height)])
            .onDisappear {
                voice.stop()
                choice.said = speech
            }
    }
}

/// How much to say, and to whom. A tap on a choice says something of the kind, as long as it would be heard now.
private struct Choices: View {
    @Binding var speech: Speech
    let voice: Voice
    var question: String?

    var body: some View {
        Section {
            ForEach(Detail.choices, id: \.self) { detail in
                Button { pick(detail) } label: {
                    HStack {
                        Text(detail.label).foregroundStyle(Color.primary).frame(maxWidth: .infinity, alignment: .leading)
                        if detail == speech.detail { Image(.done).foregroundStyle(.tint) }
                    }
                }
                .accessibilityAddTraits(detail == speech.detail ? .isSelected : [])
            }
        } header: {
            if let question { Text(question).font(.plex(.title2, .bold)).foregroundStyle(Color.primary).textCase(nil).padding(.bottom, 6) }
        }
        Section { Toggle(onlyWithHeadphones, isOn: $speech.headphonesOnly) }
            .onChange(of: speech.headphonesOnly) { if !speech.isHeard(voice.hasHeadphones) { voice.stop() } }
    }

    private func pick(_ detail: Detail) {
        speech.detail = detail
        voice.stop()
        if speech.isHeard(voice.hasHeadphones) { voice.say(detail.sample) }
    }
}

private extension Detail {
    var sample: String {
        switch self {
        case .getOff: "Get off in 2 minutes at Clifton Hill. Then walk 5 minutes to the 86 tram."
        case .steps: "The 86 tram to Waterfront City Docklands leaves in 2 minutes."
        case .turns: "Turn left onto the path."
        case .nothing: ""
        }
    }
}
