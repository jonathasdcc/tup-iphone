import SwiftUI
import StrandDesign

// Twin of the Android EntranceArt.kt and of the opening in StrapEnergy.kt: the T that locks together when the app
// opens, the three photos of the way in, and the strap being found and connected.

// MARK: - The beat

/// The two-step squeeze of a real beat, as a scale.
func beatScale(_ t: CGFloat) -> CGFloat {
    if t < 0.10 { return 1 + 0.16 * (t / 0.10) }
    if t < 0.20 { return 1.16 - 0.14 * ((t - 0.10) / 0.10) }
    if t < 0.28 { return 1.02 + 0.08 * ((t - 0.20) / 0.08) }
    if t < 0.40 { return 1.10 - 0.10 * ((t - 0.28) / 0.12) }
    return 1
}

private func beatMs(_ bpm: Int) -> Double { 60_000 / Double(min(max(bpm, 35), 210)) }

/// The trace that scrolls with the pulse. Decorative: it follows the rate, it is not a recorded ECG.
struct PulseTrace: View {
    let bpm: Int?
    let color: Color
    var height: CGFloat = 96
    private static let shape: [CGPoint] = [
        CGPoint(x: 0, y: 0), CGPoint(x: 0.30, y: 0), CGPoint(x: 0.36, y: -0.14), CGPoint(x: 0.42, y: 0), CGPoint(x: 0.46, y: 0.10),
        CGPoint(x: 0.50, y: -1), CGPoint(x: 0.54, y: 0.46), CGPoint(x: 0.58, y: 0), CGPoint(x: 0.68, y: -0.24), CGPoint(x: 0.76, y: 0), CGPoint(x: 1, y: 0),
    ]
    private func trace(_ size: CGSize, _ shift: CGFloat) -> Path {
        let mid = size.height * 0.62
        return Path { p in
            guard bpm != nil else {
                p.move(to: CGPoint(x: 0, y: mid)); p.addLine(to: CGPoint(x: size.width, y: mid))
                return
            }
            let beat: CGFloat = 124, amp = size.height * 0.56
            var x0 = -beat * shift
            p.move(to: CGPoint(x: x0, y: mid))
            while x0 < size.width + beat {
                for q in Self.shape { p.addLine(to: CGPoint(x: x0 + q.x * beat, y: mid + q.y * amp)) }
                x0 += beat
            }
        }
    }
    private func fade(_ a: Double) -> LinearGradient {
        LinearGradient(stops: [.init(color: color.opacity(0), location: 0), .init(color: color.opacity(a), location: 0.16),
                               .init(color: color.opacity(a), location: 0.84), .init(color: color.opacity(0), location: 1)],
                       startPoint: .leading, endPoint: .trailing)
    }
    var body: some View {
        Pulse(ms: beatMs(bpm ?? 60), on: bpm != nil) { t in
            GeometryReader { g in
                let path = trace(g.size, poseStill ? 0.25 : t)
                ZStack {
                    path.stroke(fade(0.22), style: StrokeStyle(lineWidth: 9, lineCap: .round, lineJoin: .round))
                    path.stroke(fade(1), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                }
            }
        }.frame(height: height).clipped().accessibilityHidden(true)
    }
}

// MARK: - Opening

/// The bar of the T swings in, the leg lands under it, the app fades in. On black, whatever the theme.
struct Opening: View {
    let onDone: () -> Void
    private static let frames = 32
    /// The first ones cover the screen's width (390 units); the rest are the middle 174.5 units, sharper.
    private static let wide = 10
    @State private var reel: [UIImage] = []
    @State private var frame = 0
    @State private var gone = false

    var body: some View {
        GeometryReader { g in
            let unit = min(g.size.width / 390, g.size.height / 700)
            ZStack {
                Color.black
                if reel.indices.contains(frame) {
                    let image = reel[frame], still = reel.count == 1
                    let w = (frame < Self.wide && !still ? 390 : 174.5) * unit
                    Image(uiImage: image).resizable().interpolation(.medium)
                        .frame(width: w, height: w * image.size.height / max(image.size.width, 1))
                }
            }.frame(width: g.size.width, height: g.size.height)
        }
        .ignoresSafeArea().opacity(gone ? 0 : 1).contentShape(Rectangle()).accessibilityHidden(true)
        .task { await play() }
    }

    private static func image(_ i: Int) -> UIImage? { UIImage(named: String(format: "opening_%02d", i))?.preparingForDisplay() }

    private func play() async {
        if UIAccessibility.isReduceMotionEnabled {
            if let last = Self.image(Self.frames - 1) { reel = [last] }
            try? await Task.sleep(for: .milliseconds(400))
            gone = true
            return onDone()
        }
        let loaded = await Task.detached(priority: .userInitiated) { (0..<Self.frames).compactMap { Self.image($0) } }.value
        guard loaded.count == Self.frames else { gone = true; return onDone() }
        reel = loaded
        let start = Date()
        while !Task.isCancelled {
            let i = Int(Date().timeIntervalSince(start) * 60)
            if i >= Self.frames + 14 { break }
            frame = min(i, Self.frames - 1)
            try? await Task.sleep(for: .milliseconds(8))
        }
        withAnimation(.easeInOut(duration: 0.18)) { gone = true }
        try? await Task.sleep(for: .milliseconds(200))
        onDone()
    }
}

// MARK: - The photos

private struct IntroSlide {
    let photo: String, line: String, icon: String, tint: Color, value: String, unit: String
}

/// Three photos that follow each other, told by the bars on top. Tapping a side moves by hand.
struct IntroPhotos: View {
    let onBegin: () -> Void
    private static let slides = [
        IntroSlide(photo: "intro_focus", line: "tuup_intro_body", icon: "Favorite", tint: Color(hex: "#FF5D6C"), value: "62", unit: "bpm"),
        IntroSlide(photo: "intro_run", line: "tuup_intro_train", icon: "Favorite", tint: Color(hex: "#FFC24B"), value: "148", unit: "bpm"),
        IntroSlide(photo: "intro_swim", line: "tuup_intro_rest", icon: "Bedtime", tint: Color(hex: "#7D9BFF"), value: "7h24", unit: ""),
    ]
    private static let seconds = 4.0
    @State private var index = 0
    @State private var part: CGFloat = 0

    private func move(_ by: Int) { withAnimation(.easeInOut(duration: 0.7)) { index = (index + by + Self.slides.count) % Self.slides.count } }

    var body: some View {
        ZStack {
            Color.black
            ForEach(Self.slides.indices, id: \.self) { i in
                if i == index { Photo(name: Self.slides[i].photo, seconds: Self.seconds + 0.9).transition(.opacity) }
            }
            LinearGradient(stops: [.init(color: .black.opacity(0.55), location: 0), .init(color: .clear, location: 0.20), .init(color: .clear, location: 0.46),
                                   .init(color: .black.opacity(0.72), location: 0.78), .init(color: .black.opacity(0.94), location: 1)],
                           startPoint: .top, endPoint: .bottom)
        }
        .ignoresSafeArea()
        .overlay {
            GeometryReader { g in
                Color.clear.contentShape(Rectangle()).onTapGesture(coordinateSpace: .local) { at in move(at.x < g.size.width / 3 ? -1 : 1) }
            }
        }
        .overlay { words.padding(.horizontal, TM.screenPadding).padding(.top, 14).padding(.bottom, 16) }
        .task(id: index) {
            part = 0
            guard !poseStill else { part = 1; return }
            withAnimation(.linear(duration: Self.seconds)) { part = 1 }
            try? await Task.sleep(for: .seconds(Self.seconds))
            if !Task.isCancelled { move(1) }
        }
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 6) {
                ForEach(Self.slides.indices, id: \.self) { i in
                    Capsule().fill(.white.opacity(0.3)).frame(height: 3)
                        .overlay(alignment: .leading) {
                            GeometryReader { g in Rectangle().fill(.white).frame(width: g.size.width * (i < index ? 1 : i > index ? 0 : part)) }
                        }.clipShape(Capsule())
                }
            }.allowsHitTesting(false)
            Spacer()
            SlideWords(slide: Self.slides[index]).id(index)
                .transition(.asymmetric(insertion: .opacity.combined(with: .offset(y: 16)), removal: .opacity)).allowsHitTesting(false)
            PrimaryPill(T("tuup_start"), fill: .white, ink: .black, action: onBegin)
        }
    }

    private struct Photo: View {
        let name: String
        let seconds: Double
        @State private var zoom: CGFloat = 1
        var body: some View {
            GeometryReader { g in
                Image(name).resizable().scaledToFill().scaleEffect(zoom).frame(width: g.size.width, height: g.size.height).clipped()
            }.onAppear { if !poseStill { withAnimation(.linear(duration: seconds)) { zoom = 1.09 } } }
        }
    }

    private struct SlideWords: View {
        let slide: IntroSlide
        var body: some View {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 0) {
                    Pulse(ms: beatMs(Int(slide.value) ?? 60), on: !slide.unit.isEmpty) { t in
                        TIcon(slide.icon, 17, slide.tint).scaleEffect(slide.unit.isEmpty ? 1 : beatScale(t))
                    }
                    Text(slide.value).nt(NT.number(19), .white).padding(.leading, 9)
                    if !slide.unit.isEmpty { Text(slide.unit).nt(.subhead, Color(hex: "#A0A5B0")).padding(.leading, 5) }
                }
                .padding(.horizontal, 13).padding(.vertical, 9)
                .background(RoundedRectangle(cornerRadius: 12).fill(Color(hex: "#0C0D0F")))
                Text(T(slide.line)).nt(NT(size: 36, weight: .semibold, tracking: -0.6), .white).padding(.top, 16).padding(.bottom, 24)
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

// MARK: - Finding the strap

/// The strap inside two orbits. While searching, points circle it and an arc sweeps round; once it is found the
/// orbits turn green.
struct StrapFinder: View {
    let searching: Bool
    let found: Bool
    var body: some View {
        GeometryReader { g in
            let r = min(g.size.width, g.size.height) / 2 * 0.94
            let ring = found ? Palette.chargeColor.opacity(0.45) : Palette.hairlineStrong
            ZStack {
                Circle().stroke(ring, lineWidth: 1.5).frame(width: r * 2, height: r * 2)
                Circle().stroke(ring, lineWidth: 1.5).frame(width: r * 1.4, height: r * 1.4)
                if searching {
                    Pulse(ms: 6_000) { turn in
                        ZStack {
                            Circle().trim(from: 0, to: 70 / 360).stroke(Palette.chargeColor, style: StrokeStyle(lineWidth: 3, lineCap: .round))
                                .rotationEffect(.degrees(Double(turn) * 720 - 70)).frame(width: r * 2, height: r * 2)
                            dot(Palette.chargeColor, 12, r, turn * 2)
                            dot(Palette.restColor, 8, r * 0.7, 0.15 - turn)
                            dot(Palette.restColor, 6, r * 0.7, 0.62 - turn)
                        }
                    }
                }
                StrapPicture().frame(width: g.size.width * 0.42)
            }.frame(width: g.size.width, height: g.size.height)
        }.accessibilityHidden(true)
    }
    private func dot(_ color: Color, _ size: CGFloat, _ radius: CGFloat, _ turns: CGFloat) -> some View {
        let angle = Double(turns) * 2 * Double.pi
        return Circle().fill(color).frame(width: size, height: size).offset(x: radius * CGFloat(cos(angle)), y: radius * CGFloat(sin(angle)))
    }
}

/// The ring closes round the strap, then the check lands on it.
struct StrapConnected: View {
    @State private var t: CGFloat = 0
    var body: some View {
        GeometryReader { g in
            let r = min(g.size.width, g.size.height) / 2 * 0.86
            Animated(value: t) { t in
                let ring = Self.ease(min(t / 0.65, 1)), landing = min(max((t - 0.6) / 0.4, 0), 1)
                let check = landing < 0.7 ? landing / 0.7 * 1.15 : 1.15 - (landing - 0.7) / 0.3 * 0.15
                ZStack {
                    Circle().stroke(Palette.surfaceInset, lineWidth: 5).frame(width: r * 2, height: r * 2)
                    Circle().trim(from: 0, to: ring).stroke(Palette.chargeColor, style: StrokeStyle(lineWidth: 5, lineCap: .round))
                        .rotationEffect(.degrees(-90)).frame(width: r * 2, height: r * 2)
                    StrapPicture().frame(width: r * 0.98)
                    Circle().fill(Palette.chargeColor).frame(width: 46, height: 46)
                        .overlay { TIcon("Check", 26, Color(hex: "#0B0C0F")) }.scaleEffect(max(check, 0.001)).offset(y: r)
                }.frame(width: g.size.width, height: g.size.height)
            }
        }
        .onAppear { if poseStill { t = 1 } else { withAnimation(.linear(duration: 1.3)) { t = 1 } } }
        .accessibilityHidden(true)
    }
    /// Close to Compose's FastOutSlowIn, for a part of a longer run.
    private static func ease(_ x: CGFloat) -> CGFloat { x * x * (3 - 2 * x) }
}
