import SwiftUI

/// What two screens have in common goes from its place on one to its place on the other. This says whose it is, and
/// whether this screen is the one that has it.
struct Passage {
    let line: String
    /// Nil for a rider who has asked for less motion.
    let space: Namespace.ID?
    let isHere: Bool
}

extension View {
    /// Moves this from its place on the last screen, or shows nothing when it's on another one. Without a passage it belongs
    /// to nobody else. It's whole from the start, because the one on the last screen goes at once. With `leads` off it only
    /// keeps to a twin on the same screen.
    @ViewBuilder func travels(_ part: String, _ passage: Passage?, anchor: UnitPoint = .leading, resizes: Bool = false, leads: Bool = true) -> some View {
        if let passage {
            if !passage.isHere {
                hidden()
            } else if let space = passage.space {
                matchedGeometryEffect(id: "\(part) \(passage.line)", in: space, properties: resizes ? .frame : .position, anchor: resizes ? .center : anchor, isSource: leads).transition(.asymmetric(insertion: .identity, removal: .goes))
            } else {
                transition(.asymmetric(insertion: .opacity, removal: .goes))
            }
        } else {
            self
        }
    }

    /// Comes in around what has come from the last screen, once that's out of the way.
    func arrives(from above: CGFloat = 24, after wait: Double = 0.08) -> some View { modifier(Arrival(above: above, wait: wait)) }

    /// Starts at its size on the last screen, which is this many times its own.
    func grows(from scale: CGFloat, anchor: UnitPoint) -> some View { modifier(Growth(scale: scale, anchor: anchor)) }

    /// Goes quickly to make room for the next screen, and takes its time to come back.
    func gives(way isGone: Bool, back wait: Double = 0.06) -> some View { animation(isGone ? .easeOut(duration: 0.12) : .move.delay(wait)) { $0.opacity(isGone ? 0 : 1) } }
}

extension AnyTransition {
    /// Out of sight before what comes next is in its place.
    static var goes: AnyTransition { .opacity.animation(.easeOut(duration: 0.12)) }
}

private struct Arrival: ViewModifier {
    let above: CGFloat
    let wait: Double
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isStill

    func body(content: Content) -> some View { content.opacity(isHere ? 1 : 0).offset(y: isHere || isStill ? 0 : above).onAppear { withAnimation(.move.delay(wait)) { isHere = true } } }
}

private struct Growth: ViewModifier {
    let scale: CGFloat
    let anchor: UnitPoint
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isStill

    func body(content: Content) -> some View { content.scaleEffect(isHere || isStill ? 1 : scale, anchor: anchor).onAppear { withAnimation(.move) { isHere = true } } }
}
