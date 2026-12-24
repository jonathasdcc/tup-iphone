import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// How far a card must be pulled, as a share of its width, to leave when the finger lets go.
let swipeAwayShare: CGFloat = 0.32

/// A quick flick leaves too, however short; one back toward the middle never does. Speed in points per second.
func leavesOnRelease(_ x: CGFloat, width: CGFloat, speed: CGFloat) -> Bool {
    if x == 0 || width <= 0 { return false }
    if abs(speed) >= 700 { return (speed > 0) == (x > 0) }
    return abs(x) >= width * swipeAwayShare
}

/// A notice that is pulled away to either side. It follows the finger, tilting and fading a little; let go early
/// and it springs back, far enough and it flies out while what is below slides up into its place.
/// `label` is the same action for a screen reader. Give each notice an `id`, so the next one starts in place.
struct SwipeAway<Content: View>: View {
    let label: String
    let onGone: () -> Void
    @ViewBuilder let content: () -> Content
    @State private var x: CGFloat = 0
    @State private var size: CGSize = .zero
    @State private var leaving = false
    @State private var closed = false
    /// Decided at the first movement, so a drag that began by scrolling never moves the card.
    @State private var sideways: Bool?
    @Environment(\.accessibilityReduceMotion) private var reduce

    var body: some View {
        let share = size.width > 0 ? min(max(x / size.width, -1), 1) : 0
        content()
            .background(GeometryReader { g in Color.clear.onAppear { size = g.size }.onChange(of: g.size) { _, s in if !leaving { size = s } } })
            .scaleEffect(1 - abs(share) * 0.05)
            .rotationEffect(.degrees(share * 5))
            .opacity(1 - abs(share) * 0.85)
            .offset(x: x)
            .frame(height: leaving ? (closed ? 0 : size.height) : nil, alignment: .top)
            .allowsHitTesting(!leaving)
            .simultaneousGesture(drag)
            .accessibilityAction(named: Text(label)) { leave(right: true) }
    }

    private var drag: some Gesture {
        DragGesture(minimumDistance: 14)
            .onChanged { g in
                guard !leaving else { return }
                if sideways == nil { sideways = abs(g.translation.width) > abs(g.translation.height) * 1.4 }
                guard sideways == true else { return }
                let past = abs(x) >= size.width * swipeAwayShare
                x = g.translation.width
                // A small tick says that letting go now sends it away.
                if !past, size.width > 0, abs(x) >= size.width * swipeAwayShare { tick() }
            }
            .onEnded { g in
                defer { sideways = nil }
                guard !leaving, sideways == true else { return }
                if leavesOnRelease(x, width: size.width, speed: g.velocity.width) { leave(right: x > 0, fast: abs(g.velocity.width) > 700) }
                else { withAnimation(.spring(response: 0.35, dampingFraction: 0.62)) { x = 0 } }
            }
    }

    private func leave(right: Bool, fast: Bool = false) {
        guard !leaving else { return }
        guard !reduce else { onGone(); return }
        leaving = true
        withAnimation(.easeInOut(duration: fast ? 0.17 : 0.24)) { x = (right ? 1.15 : -1.15) * size.width }
        withAnimation(.easeInOut(duration: 0.3).delay(0.09)) { closed = true }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 400_000_000)
            onGone()
        }
    }

    private func tick() {
        #if os(iOS)
        UISelectionFeedbackGenerator().selectionChanged()
        #endif
    }
}
