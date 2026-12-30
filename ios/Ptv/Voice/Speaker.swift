import SwiftUI

let spokenDirections = "Spoken directions"
let onlyWithHeadphones = "Only with headphones"

/// Shows whether the app would talk now. A tap opens the choices for this trip, and holding it stops the talking or starts it.
struct Speaker: View {
    let speech: Speech
    let usual: Speech
    let hasHeadphones: Bool
    let onChange: (Speech) -> Void

    var body: some View {
        MenuButton(speech: speech, isHeard: speech.isHeard(hasHeadphones), onChange: onChange) {
            var held = speech
            held.hold(usual: usual, headphones: hasHeadphones)
            onChange(held)
        }
        .frame(width: 44, height: 44)
    }
}

/// SwiftUI's own `Menu` opens when it's held too, so this one opens its menu by hand.
private struct MenuButton: UIViewRepresentable {
    let speech: Speech
    let isHeard: Bool
    let onChange: (Speech) -> Void
    let onHold: () -> Void

    func makeUIView(context: Context) -> Pad { Pad() }

    func updateUIView(_ pad: Pad, context: Context) {
        pad.onHold = onHold
        pad.show(speech, isHeard, onChange)
    }

    final class Pad: UIView {
        var onHold = {}
        private let button = UIButton(configuration: .bordered())
        private var shown: (Speech, Bool)?

        init() {
            super.init(frame: .zero)
            button.isUserInteractionEnabled = false
            button.showsMenuAsPrimaryAction = true
            // iOS turns a menu that opens upwards around, and these go from the least to the most as they do everywhere else.
            button.preferredMenuElementOrder = .fixed
            button.configuration?.cornerStyle = .capsule
            button.configuration?.preferredSymbolConfigurationForImage = .init(pointSize: 19)
            button.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            addSubview(button)
            addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(open)))
            let hold = UILongPressGestureRecognizer(target: self, action: #selector(hold(_:)))
            hold.minimumPressDuration = 0.45
            addGestureRecognizer(hold)
            isAccessibilityElement = true
            accessibilityTraits = .button
        }

        @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

        /// Setting a menu again would close it while the rider reads it.
        func show(_ speech: Speech, _ isHeard: Bool, _ onChange: @escaping (Speech) -> Void) {
            if let shown, shown == (speech, isHeard) { return }
            let isNew = shown == nil
            shown = (speech, isHeard)
            let action = { (title: String, isOn: Bool, change: @escaping (inout Speech) -> Void) in
                UIAction(title: title, state: isOn ? .on : .off) { _ in
                    var next = speech
                    change(&next)
                    onChange(next)
                }
            }
            button.menu = UIMenu(children: [
                UIMenu(options: .displayInline, children: Detail.choices.map { detail in action(detail.label, detail == speech.detail) { $0.detail = detail } }),
                UIMenu(options: .displayInline, children: [action(onlyWithHeadphones, speech.headphonesOnly) { $0.headphonesOnly.toggle() }]),
            ])
            let change = { [button] in
                button.configuration?.image = UIImage(resource: isHeard ? .loud : .silent)
                button.configuration?.baseForegroundColor = isHeard ? nil : .secondaryLabel
            }
            if isNew { change() } else { UIView.transition(with: button, duration: 0.2, options: [.transitionCrossDissolve, .allowUserInteraction], animations: change) }
            accessibilityLabel = "\(spokenDirections), \(isHeard ? speech.detail.label : "silent")"
            accessibilityCustomActions = [UIAccessibilityCustomAction(name: isHeard ? "Mute" : "Speak") { [weak self] _ in
                self?.onHold()
                return true
            }]
        }

        override func accessibilityActivate() -> Bool {
            open()
            return true
        }

        @objc private func open() { button.performPrimaryAction() }

        @objc private func hold(_ press: UILongPressGestureRecognizer) {
            guard press.state == .began else { return }
            UIImpactFeedbackGenerator(style: .medium, view: self).impactOccurred()
            if !UIAccessibility.isReduceMotionEnabled {
                button.transform = .init(scaleX: 1.2, y: 1.2)
                UIView.animate(springDuration: 0.35, bounce: 0.4) { button.transform = .identity }
            }
            onHold()
        }
    }
}
