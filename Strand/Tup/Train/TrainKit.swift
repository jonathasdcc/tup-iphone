import StrandDesign
import SwiftUI
import TupTrain

// The pieces of the Training tab: the body drawing, the exercise pictures and the small parts its pages share.
// Twin of the Android file TrainKit.kt.

enum TrainColors {
    /// The muscle an exercise is for.
    static let main = Color(light: "#E8622B", dark: "#FF8552")
    /// The one that helps.
    static let helps = Color(light: "#4A6BE8", dark: "#7D9BFF")
    static let rest = Color(light: "#2B86C9", dark: "#62B8F5")
    static let idle = Color(light: "#C6CBD5", dark: "#36393F")
    static let body = Color(light: "#DFE3EA", dark: "#222529")
    /// The pictures are drawn on this, in every theme.
    static let picture = Color(hex: "#D6EEFA")

    private static let warm = [0.22, 0.45, 0.7].map { idle.mixed(with: main, $0) }

    /// How warm a muscle is with this many sets in the week.
    static func heat(_ sets: Double) -> Color {
        if sets <= 0 { return idle }
        if sets < 4 { return warm[0] }
        if sets < 7 { return warm[1] }
        return sets < TrainMath.weekGoal ? warm[2] : main
    }
}

// MARK: - Pages

enum TrainRoute: Hashable {
    case run, done, make, list, ladders, muscles, days, settings
    case exercise(String), progress(String), plan(String), workout(String)
}

/// What every page of the tab needs.
@MainActor struct TrainContext {
    let hub: TrainHub
    let data: TrainData
    let catalog: Catalog
    let open: TupOpen
    let back: () -> Void

    var store: TrainStore { hub.store }
    func go(_ to: TrainRoute) { open(.train(to)) }
    func minutes(_ items: [PlanItem]) -> Int { PlanMaker.minutes(items) { catalog[$0]?.timed == true } }
    func begin(_ plan: Plan) { hub.start(plan); go(.run) }
}

/// Gives its page the plans and the exercises, once both are read.
struct TrainLoaded<Content: View>: View {
    @ViewBuilder let content: (TrainContext) -> Content
    @ObservedObject private var store = TrainHub.shared.store
    @Environment(\.tupOpen) private var open
    @Environment(\.dismiss) private var dismiss
    init(@ViewBuilder content: @escaping (TrainContext) -> Content) { self.content = content }
    var body: some View {
        Group {
            if store.data.ready, let catalog = store.catalog {
                content(TrainContext(hub: .shared, data: store.data, catalog: catalog, open: open, back: { dismiss() }))
            } else { TrainFrame(T("tuup_gym_tab")) {} }
        }.task { await TrainHub.shared.prepare() }
    }
}

/// The page frame of the tab. Unlike `TupPage` it can catch the way back and hold long lists.
struct TrainFrame<Trailing: View, Content: View>: View {
    let title: String?
    var back: (() -> Void)?
    var gap: CGFloat
    @ViewBuilder let trailing: () -> Trailing
    @ViewBuilder let content: () -> Content
    @Environment(\.scrollToTopSignal) private var scrollToTop

    init(_ title: String?, back: (() -> Void)? = nil, gap: CGFloat = TM.gap, @ViewBuilder trailing: @escaping () -> Trailing, @ViewBuilder content: @escaping () -> Content) {
        self.title = title; self.back = back; self.gap = gap; self.trailing = trailing; self.content = content
    }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: gap) {
                    if let title {
                        ZStack {
                            Text(title).nt(NT.headline.sized(17)).lineLimit(2).minimumScaleFactor(0.85).multilineTextAlignment(.center).padding(.horizontal, 76)
                            HStack(spacing: 0) {
                                if let back { TupBack(action: back) }
                                Spacer(minLength: 0)
                                trailing()
                            }
                        }.frame(minHeight: 44).id("top")
                    }
                    content()
                }
                .padding(.horizontal, TM.screenPadding).padding(.top, 10).padding(.bottom, 28)
            }
            // A point of its own keeps the scroll out of the status bar, so nothing runs under the clock.
            .padding(.top, 1)
            .scrollDismissesKeyboard(.interactively)
            .onChange(of: scrollToTop) { _, _ in withAnimation(.easeOut(duration: 0.35)) { proxy.scrollTo("top", anchor: .bottom) } }
        }
        .background(Palette.surfaceBase.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }
}

extension TrainFrame where Trailing == EmptyView {
    init(_ title: String?, back: (() -> Void)? = nil, gap: CGFloat = TM.gap, @ViewBuilder content: @escaping () -> Content) {
        self.init(title, back: back, gap: gap, trailing: { EmptyView() }, content: content)
    }
}

/// A sheet as tall as what is in it, up to the whole screen.
struct TrainSheet<Content: View>: View {
    @ViewBuilder let content: () -> Content
    @State private var height: CGFloat = 420
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12, content: content)
                .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20).padding(.top, 28).padding(.bottom, 20)
                .background(GeometryReader { g in Color.clear.onAppear { height = g.size.height }.onChange(of: g.size.height) { _, h in height = h } })
        }
        .scrollBounceBehavior(.basedOnSize)
        .background(Palette.surfaceRaised.ignoresSafeArea())
        .presentationDetents([.height(min(height, 760))]).presentationDragIndicator(.visible)
    }
}

/// Cards of rows with the same space between them.
struct TrainCard<Content: View>: View {
    var gap: CGFloat = 12
    @ViewBuilder let content: () -> Content
    init(_ gap: CGFloat = 12, @ViewBuilder content: @escaping () -> Content) { self.gap = gap; self.content = content }
    var body: some View { TCard { VStack(alignment: .leading, spacing: gap, content: content).frame(maxWidth: .infinity, alignment: .leading) } }
}

// MARK: - Body

struct BodyPaths {
    let outline: Path
    let regions: [(name: String, path: Path)]

    /// Front and back, drawn on a 100 by 200 box.
    static let both: (front: BodyPaths, back: BodyPaths) = {
        let empty = BodyPaths(outline: Path(), regions: [])
        guard let file = Bundle.main.url(forResource: "body", withExtension: "json", subdirectory: "train"), let data = try? Data(contentsOf: file),
              let all = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return (empty, empty) }
        func side(_ name: String) -> BodyPaths {
            let parts = all[name] as? [String: String] ?? [:]
            return BodyPaths(outline: path(parts["silhouette"] ?? ""), regions: parts.keys.filter { $0 != "silhouette" }.sorted().map { ($0, path(parts[$0] ?? "")) })
        }
        return (side("front"), side("back"))
    }()

    /// The drawing uses only absolute moves, curves and closes.
    private static func path(_ text: String) -> Path {
        var out = Path()
        let scan = Scanner(string: text)
        scan.charactersToBeSkipped = CharacterSet(charactersIn: " ,\n")
        func point() -> CGPoint? {
            guard let x = scan.scanDouble(), let y = scan.scanDouble() else { return nil }
            return CGPoint(x: x, y: y)
        }
        while !scan.isAtEnd, let command = scan.scanCharacter() {
            switch command {
            case "M": if let p = point() { out.move(to: p) }
            case "C": while let a = point(), let b = point(), let c = point() { out.addCurve(to: c, control1: a, control2: b) }
            case "Z": out.closeSubpath()
            default: return out
            }
        }
        return out
    }
}

/// One side of the body. `color` says how each part is painted.
struct BodySide: View {
    let back: Bool
    let height: CGFloat
    let color: (String) -> Color
    init(back: Bool, _ height: CGFloat, color: @escaping (String) -> Color) { self.back = back; self.height = height; self.color = color }
    var body: some View {
        let paths = back ? BodyPaths.both.back : BodyPaths.both.front
        Canvas { ctx, size in
            ctx.scaleBy(x: size.width / 100, y: size.height / 200)
            ctx.fill(paths.outline, with: .color(TrainColors.body))
            for r in paths.regions { ctx.fill(r.path, with: .color(color(r.name))) }
        }.frame(width: height / 2, height: height).accessibilityHidden(true)
    }
}

/// Front and back side by side.
struct BodyPair: View {
    let height: CGFloat
    let description: String
    let color: (String) -> Color
    init(_ height: CGFloat, _ description: String, color: @escaping (String) -> Color) { self.height = height; self.description = description; self.color = color }
    var body: some View {
        HStack(spacing: 0) {
            BodySide(back: false, height, color: color)
            BodySide(back: true, height, color: color)
        }.accessibilityElement().accessibilityLabel(description)
    }
}

func exerciseColor(_ main: Set<String>, _ helps: Set<String>) -> (String) -> Color {
    { main.contains($0) ? TrainColors.main : helps.contains($0) ? TrainColors.helps : TrainColors.idle }
}

/// Which side shows more of what is painted.
func showsBack(_ regions: Set<String>) -> Bool {
    regions.intersection(["upperBack", "lowerBack", "glutes", "hamstrings", "traps"]).count * 2 > regions.count
}

/// Main or helping body parts over a whole workout.
func regionsOf(_ pairs: [ExerciseSets], main: Bool) -> Set<String> {
    pairs.filter { $0.exercise.kind == .strength }.reduce(into: []) { $0.formUnion(main ? $1.exercise.regions : $1.exercise.alsoRegions) }
}

// MARK: - Exercise pictures

private enum Pictures {
    private static let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.totalCostLimit = 24 * 1024 * 1024
        return c
    }()
    private static func key(_ name: String, _ small: Bool) -> NSString { (small ? "s" + name : name) as NSString }
    static func cached(_ name: String, small: Bool) -> UIImage? { cache.object(forKey: key(name, small)) }

    static func read(_ name: String, small: Bool) async -> UIImage? {
        if let c = cached(name, small: small) { return c }
        guard let file = Bundle.main.url(forResource: name, withExtension: "webp", subdirectory: "train/img"), let image = UIImage(contentsOfFile: file.path) else { return nil }
        let ready = small ? await image.byPreparingThumbnail(ofSize: CGSize(width: 180, height: 180)) : await image.byPreparingForDisplay()
        guard let ready else { return image }
        cache.setObject(ready, forKey: key(name, small), cost: Int(ready.size.width * ready.scale * ready.size.height * ready.scale) * 4)
        return ready
    }
}

private struct Picture: View {
    let name: String
    let small: Bool
    @State private var image: UIImage?
    var body: some View {
        ZStack {
            Color.clear
            if let image = Pictures.cached(name, small: small) ?? image { Image(uiImage: image).resizable().scaledToFit() }
        }.task(id: name) { image = await Pictures.read(name, small: small) }
    }
}

/// The small square picture of a list row.
struct ExerciseThumb: View {
    let e: Exercise?
    var size: CGFloat = 60
    init(_ e: Exercise?, _ size: CGFloat = 60) { self.e = e; self.size = size }
    var body: some View {
        ZStack {
            if let e {
                if e.own { Text(e.name.prefix(1).uppercased()).nt(.title2) } else { Picture(name: e.picture(end: true), small: true) }
            }
        }
        .frame(width: size, height: size).background(e?.own == true ? Palette.surfaceInset : TrainColors.picture)
        .clipShape(RoundedRectangle(cornerRadius: size * 0.23)).accessibilityHidden(true)
    }
}

/// Start and end position taking turns, which is all it takes to see the movement.
struct ExerciseMotion: View {
    let e: Exercise
    let size: CGFloat
    @State private var end = false
    var body: some View {
        let still = poseStill
        ZStack {
            if e.moves && still {
                HStack(spacing: 0) { ForEach([false, true], id: \.self) { Picture(name: e.picture(end: $0), small: false).aspectRatio(1, contentMode: .fit) } }
            } else {
                ZStack {
                    Picture(name: e.picture(end: false), small: false)
                    if e.moves { Picture(name: e.picture(end: true), small: false).opacity(end ? 1 : 0) }
                }.frame(width: size, height: size)
            }
        }
        .frame(maxWidth: .infinity).background(TrainColors.picture).clipShape(RoundedRectangle(cornerRadius: TM.cardRadius))
        .task(id: e.id) {
            end = false
            guard e.moves, !still else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(1100))
                withAnimation(.fastOutSlowIn(350)) { end.toggle() }
            }
        }
        .accessibilityElement().accessibilityLabel(T("tuup_gym_picture_of", e.name))
    }
}

// MARK: - Words

func labels(_ keys: [String]) -> String { keys.distinct().map { T($0) }.joined(separator: ", ") }
func groupNames(_ groups: [MuscleGroup]) -> String { labels(groups.map(\.label)) }

/// Finer than the group: "front of the shoulder" and not only "shoulder".
func mainNames(_ e: Exercise) -> String { labels(e.primary.map(\.label)) }
func helpNames(_ e: Exercise) -> String {
    let main = Set(e.primary.map(\.label))
    return labels(e.secondary.map(\.label).filter { !main.contains($0) })
}

func setsWord(_ n: Int) -> String { n == 1 ? T("tuup_gym_one_set") : T("tuup_gym_n_sets", n) }
func minutesWord(_ seconds: Int) -> String { "\(whole(Double(seconds) / 60)) min" }

/// "Seg".
func shortDay(_ day: TrainDay) -> String { dated("EEE", day.date).upperFirst }
func fullDay(_ day: TrainDay) -> String { dated("EEEE", day.date) }
/// Monday is 0.
func weekdayName(_ n: Int) -> String { (fullDay(TrainMath.weekStart(.today) + n).split(separator: "-").first.map(String.init) ?? "").upperFirst }

func dayWord(_ day: TrainDay) -> String {
    let today = TrainDay.today
    return day == today ? T("tuup_aj_today") : day == today - 1 ? T("tuup_aj_yesterday") : dayAndMonth(day.key)
}

func agoWord(_ day: TrainDay, _ today: TrainDay) -> String {
    let n: Int = today - day
    return n <= 0 ? T("tuup_aj_today") : n == 1 ? T("tuup_aj_yesterday") : T("tuup_gym_days_ago", n)
}

/// Main muscles in orange, helpers in blue.
struct MuscleLine: View {
    let e: Exercise
    init(_ e: Exercise) { self.e = e }
    var body: some View {
        let helps = helpNames(e)
        let main = Text(mainNames(e)).nt(NT.caption.sized(13), TrainColors.main)
        (helps.isEmpty ? main : main + Text(" \u{00B7} " + helps).nt(NT.caption.sized(13), TrainColors.helps))
            .lineLimit(2).multilineTextAlignment(.leading)
    }
}

/// Text that may take as many lines as it needs.
struct TrainWords: View {
    let text: String
    let style: NT
    let color: Color
    init(_ text: String, _ style: NT = .subhead, _ color: Color = Palette.textSecondary) { self.text = text; self.style = style; self.color = color }
    var body: some View { Text(text).nt(style, color).fixedSize(horizontal: false, vertical: true).multilineTextAlignment(.leading) }
}

// MARK: - Small parts

struct ColorDot: View {
    let color: Color
    var size: CGFloat = 8
    init(_ color: Color, _ size: CGFloat = 8) { self.color = color; self.size = size }
    var body: some View { Circle().fill(color).frame(width: size, height: size) }
}

struct TrainKey: View {
    let color: Color
    let text: String
    init(_ color: Color, _ text: String) { self.color = color; self.text = text }
    var body: some View { HStack(spacing: 6) { ColorDot(color); Text(text).nt(.overline, Palette.textSecondary).lineLimit(1) } }
}

/// A card title with something to tap or read on the right.
struct TrainHead<Trailing: View>: View {
    let title: String
    @ViewBuilder let trailing: () -> Trailing
    init(_ title: String, @ViewBuilder trailing: @escaping () -> Trailing) { self.title = title; self.trailing = trailing }
    var body: some View {
        HStack(spacing: 10) {
            Text(title).nt(.headline).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading).accessibilityAddTraits(.isHeader)
            trailing()
        }
    }
}

extension TrainHead where Trailing == EmptyView { init(_ title: String) { self.init(title) { EmptyView() } } }

struct TextLink: View {
    let text: String
    var color: Color
    var icon: String?
    let action: () -> Void
    init(_ text: String, _ color: Color = Palette.textSecondary, icon: String? = nil, action: @escaping () -> Void) {
        self.text = text; self.color = color; self.icon = icon; self.action = action
    }
    var body: some View {
        Button(action: action) {
            HStack(spacing: 4) {
                if let icon { TIcon(icon, 18, color) }
                Text(text).nt(NT.headline.bold(.medium), color).lineLimit(1)
            }.fixedSize().frame(minHeight: 44).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}

/// A choice in a row of choices.
struct TrainChoice: View {
    let text: String
    let on: Bool
    var wide = false
    let action: () -> Void
    init(_ text: String, _ on: Bool, wide: Bool = false, action: @escaping () -> Void) { self.text = text; self.on = on; self.wide = wide; self.action = action }
    var body: some View {
        Button(action: action) {
            Text(text).nt(NT.body.bold(.medium), on ? Palette.surfaceBase : Palette.textPrimary).lineLimit(1).minimumScaleFactor(0.75)
                .padding(.horizontal, wide ? 4 : 14).frame(maxWidth: wide ? .infinity : nil, minHeight: 44)
                .background(RoundedRectangle(cornerRadius: 14).fill(on ? Palette.textPrimary : Palette.surfaceInset))
        }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// Choices in one line that slides sideways to the edges of the screen.
struct ChoiceRow<Content: View>: View {
    @ViewBuilder let content: () -> Content
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) { HStack(spacing: 8, content: content) }.scrollClipDisabled()
    }
}

/// A square button with an icon on it, big enough for a sweaty finger.
struct SquareButton: View {
    let icon: String
    let label: String
    var size: CGFloat
    var tint: Color
    var enabled: Bool
    let action: () -> Void
    init(_ icon: String, _ label: String, _ size: CGFloat = 48, tint: Color = Palette.textPrimary, enabled: Bool = true, action: @escaping () -> Void) {
        self.icon = icon; self.label = label; self.size = size; self.tint = tint; self.enabled = enabled; self.action = action
    }
    var body: some View {
        Button(action: action) {
            TIcon(icon, 22, enabled ? tint : Palette.textTertiary).frame(width: size, height: size)
                .background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset)).contentShape(Rectangle())
        }.buttonStyle(TupPress()).disabled(!enabled).accessibilityLabel(label)
    }
}

struct QuietButton: View {
    let text: String
    var icon: String?
    var color: Color
    let action: () -> Void
    init(_ text: String, icon: String? = nil, color: Color = Palette.textPrimary, action: @escaping () -> Void) {
        self.text = text; self.icon = icon; self.color = color; self.action = action
    }
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let icon { TIcon(icon, 20, color) }
                Text(text).nt(.headline, color).lineLimit(1).minimumScaleFactor(0.75)
            }.padding(.horizontal, 14).frame(maxWidth: .infinity, minHeight: 48).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset))
        }.buttonStyle(TupPress())
    }
}

/// Sets per muscle against the week's ten.
struct SetsBar: View {
    let name: String
    let sets: Double
    var nameWidth: CGFloat
    init(_ name: String, _ sets: Double, _ nameWidth: CGFloat = 118) { self.name = name; self.sets = sets; self.nameWidth = nameWidth }
    var body: some View {
        HStack(spacing: 8) {
            Text(name).nt(NT.subhead.bold(.medium)).lineLimit(1).frame(width: nameWidth, alignment: .leading)
            FillBar(sets / TrainMath.weekGoal, TrainColors.main, height: 8)
            Text(TrainText.number(sets)).nt(.number(15)).lineLimit(1).frame(minWidth: 34, alignment: .trailing)
        }
    }
}

extension Dictionary where Key == MuscleGroup, Value == MuscleSets {
    func of(_ g: MuscleGroup) -> Double { self[g]?.total ?? 0 }
}

/// A name, a value and minus and plus around it.
struct Amount: View {
    let name: String
    let value: String
    let change: (Int) -> Void
    init(_ name: String, _ value: String, change: @escaping (Int) -> Void) { self.name = name; self.value = value; self.change = change }
    var body: some View {
        HStack(spacing: 8) {
            Text(name).nt(.body).frame(maxWidth: .infinity, alignment: .leading)
            SquareButton("TupMinus", T("tuup_gym_less_x", name), 44) { change(-1) }
            Text(value).nt(.number(17)).lineLimit(1).frame(minWidth: 76)
            SquareButton("TupPlus", T("tuup_gym_more_x", name), 44) { change(1) }
        }
    }
}

/// Muscles with their sets, main ones first.
struct MuscleTotals: View {
    let sets: [MuscleGroup: MuscleSets]
    init(_ sets: [MuscleGroup: MuscleSets]) { self.sets = sets }
    var body: some View {
        let order = MuscleGroup.allCases.compactMap { g in sets[g].map { (group: g, sets: $0) } }
            .stable { ($0.sets.main > 0 ? 0 : 1, -$0.sets.total) < ($1.sets.main > 0 ? 0 : 1, -$1.sets.total) }
        VStack(alignment: .leading, spacing: 8) {
            ForEach(order.prefix(6), id: \.group) { it in
                HStack(spacing: 8) {
                    ColorDot(it.sets.main > 0 ? TrainColors.main : TrainColors.helps, 10)
                    Text(T(it.group.label)).nt(.headline).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                    Text(TrainText.number(it.sets.total)).nt(.number(16))
                }
            }
            if sets.values.contains(where: { $0.helped > 0 }) { TrainWords(T("tuup_gym_blue_half"), .caption) }
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension View {
    /// Asks before something that cannot be taken back.
    func confirm(_ shown: Binding<Bool>, _ title: String, _ text: String, _ yes: String, onYes: @escaping () -> Void) -> some View {
        alert(title, isPresented: shown) {
            Button(T("tuup_gym_cancel"), role: .cancel) {}
            Button(yes, role: .destructive, action: onYes)
        } message: { Text(text) }
    }

    /// A button without looks, over the whole of the view.
    func tap(_ action: @escaping () -> Void) -> some View { Button(action: action) { contentShape(Rectangle()) }.buttonStyle(.plain) }
}

/// Children from left to right, going down a line when there is no room.
struct FlowRow: Layout {
    var spacing: CGFloat = 8
    private func place(_ width: CGFloat, _ subviews: Subviews) -> (points: [CGPoint], size: CGSize) {
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, widest: CGFloat = 0
        var out: [CGPoint] = []
        for v in subviews {
            let s = v.sizeThatFits(.unspecified)
            if x > 0, x + s.width > width { x = 0; y += line + spacing; line = 0 }
            out.append(CGPoint(x: x, y: y))
            x += s.width + spacing
            line = max(line, s.height)
            widest = max(widest, x - spacing)
        }
        return (out, CGSize(width: widest, height: y + line))
    }
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize { place(proposal.width ?? .infinity, subviews).size }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (v, p) in zip(subviews, place(bounds.width, subviews).points) {
            v.place(at: CGPoint(x: bounds.minX + p.x, y: bounds.minY + p.y), proposal: .unspecified)
        }
    }
}
