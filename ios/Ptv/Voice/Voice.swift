import AVFoundation
import Observation

/// Says things in the phone's own voice, and has music go quiet meanwhile.
@MainActor @Observable final class Voice: NSObject, AVSpeechSynthesizerDelegate {
    /// Whether only the rider would hear it. A Bluetooth speaker or a car can look the same.
    private(set) var hasHeadphones = false
    @ObservationIgnored private let mouth = AVSpeechSynthesizer()
    @ObservationIgnored private let session = AVAudioSession.sharedInstance()
    /// The last thing it was given to say. The synthesizer can still call itself busy as it says that this is over.
    @ObservationIgnored private var last: AVSpeechUtterance?
    @ObservationIgnored private var isDone = true

    override init() {
        super.init()
        mouth.delegate = self
        look()
        Task { [weak self] in for await _ in NotificationCenter.default.notifications(named: AVAudioSession.routeChangeNotification).map({ _ in }) { self?.look() } }
    }

    private func look() { hasHeadphones = session.currentRoute.outputs.contains { [.headphones, .bluetoothA2DP, .bluetoothLE, .bluetoothHFP, .usbAudio].contains($0.portType) } }

    /// Says it after whatever it's saying now. Someone on a call hears nothing, because iOS lets nothing else have the sound then.
    func say(_ text: String, after wait: TimeInterval = 0) {
        do {
            try session.setCategory(.playback, mode: .voicePrompt, options: [.duckOthers, .interruptSpokenAudioAndMixWithOthers])
            try session.setActive(true)
        } catch { return }
        let line = AVSpeechUtterance(string: text)
        // A phone without an Australian voice uses its own.
        line.voice = AVSpeechSynthesisVoice(language: "en-AU")
        line.preUtteranceDelay = wait
        (last, isDone) = (line, false)
        mouth.speak(line)
    }

    func stop() {
        guard !isDone else { return }
        isDone = true
        mouth.stopSpeaking(at: .immediate)
        // Something else to say can come straight after.
        Task { rest() }
    }

    /// Music gets louder again only once nothing is left to say.
    private func rest() { if isDone { try? session.setActive(false, options: .notifyOthersOnDeactivation) } }

    private func end(_ line: ObjectIdentifier) {
        guard let last, ObjectIdentifier(last) == line, !isDone else { return }
        isDone = true
        rest()
    }

    nonisolated func speechSynthesizer(_: AVSpeechSynthesizer, didFinish line: AVSpeechUtterance) { let line = ObjectIdentifier(line); Task { @MainActor in end(line) } }

    nonisolated func speechSynthesizer(_: AVSpeechSynthesizer, didCancel line: AVSpeechUtterance) { let line = ObjectIdentifier(line); Task { @MainActor in end(line) } }
}
