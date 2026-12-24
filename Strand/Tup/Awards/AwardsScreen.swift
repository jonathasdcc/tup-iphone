import StrandDesign
import SwiftUI
import TupTrain

// The collection of awards: the page behind the trophy, the sheet of one award and the page that greets a new one.

// MARK: - Badges

/// The drawings, each painted once for the size it is shown at.
private enum Badges {
    static let mystery = "mystery"
    /// Room for the whole collection in the size of the grid, and an open one or two.
    private static let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.totalCostLimit = 64 * 1024 * 1024
        return c
    }()
    private static func key(_ name: String, _ size: CGFloat) -> NSString { "\(name) \(Int(size.rounded()))" as NSString }
    static func cached(_ name: String, _ size: CGFloat) -> UIImage? { cache.object(forKey: key(name, size)) }

    static func read(_ name: String, _ size: CGFloat, scale: CGFloat) async -> UIImage? {
        if let c = cached(name, size) { return c }
        return await Task.detached(priority: .userInitiated) {
            guard let file = Bundle.main.url(forResource: name, withExtension: "txt", subdirectory: "awards"), let text = try? String(contentsOf: file, encoding: .utf8) else { return nil }
            let image = BadgeDrawing.image(text, points: size, scale: scale)
            cache.setObject(image, forKey: key(name, size), cost: Int(size * scale * size * scale) * 4)
            return image
        }.value
    }
}

/// `lit` shows an award still to be earned in its colours.
struct AwardBadge: View {
    let item: AwardItem
    let size: CGFloat
    var lit = false
    /// One slow pass of light over the diamonds, then a rest.
    var shines = true
    @State private var image: UIImage?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale

    private var name: String { item.secret ? Badges.mystery : item.earned || lit ? item.award.key : item.award.key + "-off" }

    var body: some View {
        ZStack {
            Color.clear
            if let picture = Badges.cached(name, size) ?? image {
                let drawn = Image(uiImage: picture).resizable().scaledToFit()
                // The grey ones are drawn for a dark card; on white they would weigh more than the earned ones.
                drawn.opacity(scheme == .light && !item.earned && !lit ? 0.4 : 1)
                    .overlay {
                        // The light falls on the drawing only.
                        if shines && item.earned && item.award.tier == .diamond && !poseStill { Shine().mask { drawn } }
                    }
            }
        }
        .frame(width: size, height: size)
        .task(id: "\(name) \(size)") { image = await Badges.read(name, size, scale: scale) }
        .accessibilityHidden(true)
    }
}

private struct Shine: View {
    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30)) { c in
            Canvas { ctx, size in
                let t = c.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 6.8) / 2
                guard t < 1 else { return }
                let x = size.width * (-0.5 + 2 * t), band = size.width * 0.2
                ctx.fill(Path(CGRect(origin: .zero, size: size)), with: .linearGradient(
                    Gradient(colors: [.white.opacity(0), .white.opacity(0.6), .white.opacity(0)]), startPoint: CGPoint(x: x - band, y: 0), endPoint: CGPoint(x: x + band, y: band)))
            }
        }.allowsHitTesting(false)
    }
}

private struct TierMark: View {
    let tier: Awards.Tier
    var body: some View { RoundedRectangle(cornerRadius: 2).fill(tier.color).frame(width: 10, height: 10).rotationEffect(.degrees(45)) }
}

/// The way to the awards. The gold dot is there until a new one was looked at.
struct TrophyButton: View {
    @ObservedObject private var store = AwardsStore.shared
    @ObservedObject private var tab = TrainTab.shared
    @Environment(\.tupOpen) private var open
    var body: some View {
        let new = store.items.map { AwardsRead($0, training: tab.on).unvisited } ?? false
        Button { open(.awards) } label: {
            TIcon("TupTrophy", 21, Palette.textPrimary).frame(width: 34, height: 44)
                .overlay(alignment: .topTrailing) { if new { Circle().fill(medalGold).frame(width: 8, height: 8).padding(.top, 9).padding(.trailing, 5) } }
                .contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel(T("tuup_aw_title") + (new ? ". " + T("tuup_aw_new") : ""))
    }
}

// MARK: - The page

struct AwardsPage: View {
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var profile: ProfileStore
    @ObservedObject private var store = AwardsStore.shared
    @ObservedObject private var tab = TrainTab.shared
    @State private var open: AwardItem?

    var body: some View {
        TupPage(title: T("tuup_aw_title"), trailing: { EmptyView() }) {
            if let all = store.items {
                let read = AwardsRead(all, training: tab.on)
                Collection(read: read)
                if !read.closest.isEmpty { Closest(items: read.closest) { open = $0 } }
                ForEach(Awards.Family.allCases, id: \.self) { f in
                    let part = read.items.filter { $0.award.family == f }
                    if !part.isEmpty { FamilyCard(family: f, items: part) { open = $0 } }
                }
            } else {
                PageEmpty("TupTrophy", medalGold, loading: true, "")
            }
        }
        .task { await store.refresh(repo, profile) }
        // Opening the page is what puts out the dot on the trophy.
        .task(id: store.items) { if let all = store.items { await store.mark(repo, all, .visited) } }
        .sheet(item: $open) { i in AwardSheet(item: i) }
    }
}

private struct Collection: View {
    let read: AwardsRead
    var body: some View {
        TCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .firstTextBaseline, spacing: 0) {
                    Text("\(read.earned)").nt(.number(52)).lineLimit(1)
                    Text(" " + T("tuup_aw_of", read.items.count)).nt(.headline, Palette.textSecondary).lineLimit(1)
                    Spacer(minLength: 8)
                    Text(T("tuup_aw_share", read.earned * 100 / max(1, read.items.count))).nt(.subhead).lineLimit(1)
                }
                HStack(spacing: 4) {
                    ForEach(Awards.Family.allCases, id: \.self) { f in
                        let part = read.items.filter { $0.award.family == f }
                        if !part.isEmpty { FillBar(Double(part.filter(\.earned).count) / Double(part.count), f.color, height: 8) }
                    }
                }
                HStack(spacing: 0) {
                    ForEach(Awards.Tier.allCases, id: \.self) { t in
                        if t != .bronze { Spacer(minLength: 4) }
                        HStack(spacing: 0) {
                            TierMark(tier: t)
                            Text(" \(read.items.filter { $0.earned && $0.award.tier == t }.count) ").nt(.number(16)).lineLimit(1)
                            Caption(t.label)
                        }.fixedSize()
                    }
                }
            }
        }
    }
}

private struct Closest: View {
    let items: [AwardItem]
    let onOpen: (AwardItem) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(T("tuup_aw_near")).nt(.headline).padding(.leading, 4).padding(.top, 6).accessibilityAddTraits(.isHeader)
            HStack(alignment: .top, spacing: 8) {
                ForEach(items) { i in
                    Button { onOpen(i) } label: {
                        VStack(spacing: 8) {
                            AwardBadge(item: i, size: 72, lit: true).opacity(0.6)
                            AwardName(text: i.name, color: Palette.textPrimary)
                            FillBar(i.fraction, i.award.family.color, height: 6)
                            Caption(i.leftText)
                        }
                        .frame(maxWidth: .infinity).padding(10)
                        .background(NoopPanelSurface(cornerRadius: TM.cardRadius))
                    }.buttonStyle(TupPress())
                }
                ForEach(0..<(3 - items.count), id: \.self) { _ in Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
            }
        }
    }
}

/// Two lines are always kept, so the row under it stays level.
private struct AwardName: View {
    let text: String
    let color: Color
    var body: some View {
        Text(text).nt(NT.caption.sized(12.5).bold(), color).multilineTextAlignment(.center).lineLimit(2, reservesSpace: true).minimumScaleFactor(0.85)
    }
}

private struct FamilyCard: View {
    let family: Awards.Family
    let items: [AwardItem]
    let onOpen: (AwardItem) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text(family.label).nt(.headline).lineLimit(1).accessibilityAddTraits(.isHeader)
                Spacer(minLength: 8)
                Text(T("tuup_x_of_y", items.filter(\.earned).count, items.count)).nt(NT.subhead.bold(), family.color).lineLimit(1)
            }.padding(.horizontal, 6)
            ForEach(Array(stride(from: 0, to: items.count, by: 4)), id: \.self) { at in
                HStack(alignment: .top, spacing: 4) {
                    ForEach(0..<4, id: \.self) { n in
                        if at + n < items.count { Cell(item: items[at + n]) { onOpen(items[at + n]) } } else { Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                    }
                }
            }
        }
        .padding(.horizontal, 10).padding(.vertical, 16)
        .background(NoopPanelSurface(cornerRadius: TM.cardRadius))
    }
}

private struct Cell: View {
    let item: AwardItem
    let onTap: () -> Void
    private var said: String {
        let state = item.on.map { T("tuup_aw_won_on") + " " + dayAndMonth($0.key) } ?? (item.secret || item.award.target == 1 ? T("tuup_aw_once") : item.progress)
        return [item.name, item.rule, state].joined(separator: ". ")
    }
    var body: some View {
        Button(action: onTap) {
            VStack(spacing: 5) {
                AwardBadge(item: item, size: 74)
                AwardName(text: item.name, color: item.earned ? Palette.textPrimary : Palette.textSecondary)
                ZStack {
                    if let on = item.on { Caption(dayAndMonth(on.key)) } else if !item.secret { FillBar(item.fraction, item.award.family.color, height: 4).frame(width: 52) }
                }.frame(minHeight: 16)
            }.frame(maxWidth: .infinity).contentShape(Rectangle())
        }.buttonStyle(TupPress()).accessibilityElement(children: .ignore).accessibilityLabel(said).accessibilityAddTraits(.isButton)
    }
}

// MARK: - One award

private struct AwardSheet: View {
    let item: AwardItem
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        TrainSheet {
            VStack(spacing: 12) {
                AwardBadge(item: item, size: 196)
                Naming(item: item, size: 26)
                if let on = item.on {
                    RowLine()
                    HStack {
                        Note(T("tuup_aw_won_on"))
                        Spacer(minLength: 8)
                        Text("\(dayAndMonth(on.key)) \(String(on.parts.year))").nt(NT.subhead.bold()).lineLimit(1)
                    }
                } else if !item.secret {
                    let one = item.award.target == 1
                    Step(left: one ? T("tuup_aw_once") : item.progress, right: one ? "" : item.leftText, fraction: item.fraction, color: item.award.family.color)
                }
                if !item.earned && item.left == 0 { Note(T("tuup_aw_ready")) }
                PrimaryPill(T("tuup_aw_close")) { dismiss() }.padding(.top, 2)
            }.frame(maxWidth: .infinity)
        }
    }
}

private struct Naming: View {
    let item: AwardItem
    let size: CGFloat
    var body: some View {
        if !item.secret {
            HStack(spacing: 8) {
                TierMark(tier: item.award.tier)
                Text(item.award.tier.label).nt(NT.subhead.bold(), Palette.textSecondary).lineLimit(1)
            }
        }
        Text(item.name).nt(NT.title1.sized(size)).multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true).accessibilityAddTraits(.isHeader)
        Text(item.rule).nt(.body, Palette.textSecondary).multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
    }
}

private struct Step: View {
    let left: String
    let right: String
    let fraction: Double
    let color: Color
    var body: some View {
        VStack(spacing: 9) {
            HStack(spacing: 10) {
                Text(left).nt(NT.subhead.bold()).frame(maxWidth: .infinity, alignment: .leading)
                if !right.isEmpty { Note(right).fixedSize() }
            }
            FillBar(fraction, color, height: 10)
        }
    }
}

// MARK: - A new one

/// Works the awards out in the background and greets a new one the next time Today is on screen with nothing
/// over it. `free` is false while something else asks for attention.
struct NewAwards: View {
    let free: Bool
    let onOpenAll: () -> Void
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var profile: ProfileStore
    @ObservedObject private var store = AwardsStore.shared
    @ObservedObject private var tab = TrainTab.shared
    /// More than this at once are greeted together.
    private static let oneByOne = 2

    /// Screenshots of the other pages would only show this one.
    private var asked: Bool {
        #if DEBUG
        return !CommandLine.arguments.contains("--demo-seed") || CommandLine.arguments.contains("--demo-awards")
        #else
        return true
        #endif
    }

    var body: some View {
        let read = store.items.map { AwardsRead($0, training: tab.on) }
        let fresh = read?.fresh ?? []
        let showing = fresh.count > Self.oneByOne ? fresh : Array(fresh.prefix(1))
        ZStack {
            if free && asked, let read, !showing.isEmpty {
                Greeting(items: showing, read: read, onKeep: { seen(showing) }, onOpenAll: { seen(showing); onOpenAll() }).transition(.opacity)
            }
        }
        .animation(poseStill ? nil : .easeInOut(duration: 0.26), value: showing.map(\.id) + [free ? "1" : "0"])
        // Data arrives in bursts while the strap syncs, so it waits for a quiet moment.
        .task(id: repo.refreshSeq) {
            try? await Task.sleep(for: .seconds(4))
            guard !Task.isCancelled else { return }
            // Its own task: a new burst must not leave the work half done.
            Task { await store.refresh(repo, profile) }
        }
    }

    private func seen(_ items: [AwardItem]) { Task { await store.mark(repo, items, .shown) } }
}

private struct Greeting: View {
    let items: [AwardItem]
    let read: AwardsRead
    let onKeep: () -> Void
    let onOpenAll: () -> Void
    var body: some View {
        VStack(spacing: 0) {
            GeometryReader { g in
                ScrollView {
                    VStack(spacing: 12) {
                        if items.count == 1 { One(item: items[0], read: read) } else { Many(items: items, read: read) }
                    }.frame(maxWidth: .infinity, minHeight: g.size.height)
                }.scrollBounceBehavior(.basedOnSize)
            }
            if items.count == 1 {
                PrimaryPill(T("tuup_aw_keep"), action: onKeep).padding(.top, 16)
            } else {
                PrimaryPill(T("tuup_aw_see_all"), action: onOpenAll).padding(.top, 16)
                Button(action: onKeep) { Text(T("tuup_aw_keep")).nt(.headline, Palette.textSecondary).frame(maxWidth: .infinity).frame(height: 48).contentShape(Rectangle()) }.buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 24).padding(.vertical, 20)
        .background(Palette.surfaceBase.ignoresSafeArea())
        .accessibilityAddTraits(.isModal)
    }
}

private struct One: View {
    let item: AwardItem
    let read: AwardsRead
    var body: some View {
        Text(T("tuup_aw_new")).nt(.headline, Palette.textSecondary)
        AwardBadge(item: item, size: 300).padding(.vertical, 6)
        Naming(item: item, size: 32)
        Group {
            if let next = read.after(item.award) {
                Step(left: T("tuup_aw_next", next.name), right: next.progress, fraction: next.fraction, color: next.award.family.color)
            } else { Collected(read: read) }
        }.padding(.top, 10)
    }
}

/// The first opening after the awards arrive, or after a long time away. The finest three are in front.
private struct Many: View {
    let items: [AwardItem]
    let read: AwardsRead
    var body: some View {
        let best = Array(AwardsRead.finest(items).prefix(3))
        let first = items.count == read.earned
        AwardBadge(item: best[0], size: 220)
        HStack(spacing: 18) { ForEach(best.dropFirst()) { AwardBadge(item: $0, size: 126) } }
        Text(T(first ? "tuup_aw_have" : "tuup_aw_many", items.count)).nt(NT.title1.sized(28)).multilineTextAlignment(.center).padding(.top, 6).accessibilityAddTraits(.isHeader)
        if first { Text(T("tuup_aw_have_r")).nt(.body, Palette.textSecondary).multilineTextAlignment(.center) }
        Collected(read: read).padding(.top, 10)
    }
}

private struct Collected: View {
    let read: AwardsRead
    var body: some View {
        Step(left: T("tuup_aw_collection"), right: T("tuup_x_of_y", read.earned, read.items.count), fraction: Double(read.earned) / Double(max(1, read.items.count)), color: Palette.accent)
    }
}
