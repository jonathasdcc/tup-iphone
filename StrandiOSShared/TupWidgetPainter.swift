#if canImport(UIKit)
import StrandDesign
import SwiftUI
import UIKit

/// Draws one widget as a picture, from `TupWidgetDay` alone. The same drawing as Android's `WidgetPainter`,
/// measure by measure, so a widget looks the same on both phones.
///
/// A layout is written for its design size and scaled to the space the phone really gives, stretching in
/// the direction that has room to spare.
final class TupWidgetPainter {
    private enum Format { case small, strip, square, wide, large }
    private enum Side { case left, center, right }
    private typealias Bar = TupWidgetDay.Bar
    private typealias Point = TupWidgetDay.Point

    private let nowSec: Int
    private let dark: Bool
    private let black: Bool
    private let card, track, ink, mute, green, orange, blue, estimate, amber, red: UIColor
    private let stageColors: [UIColor]
    private let words: Bundle
    private let locale: Locale

    private var c: CGContext!
    private var w: CGFloat = 0
    private var h: CGFloat = 0

    @MainActor init(look: String?, language: String?, phoneIsDark: Bool, now: Date = Date()) {
        let mode = AppearanceMode.resolve(look ?? "")
        nowSec = Int(now.timeIntervalSince1970)
        dark = mode == .light ? false : mode == .system ? phoneIsDark : true
        black = dark && mode != .night
        StrandPalette.isNight = mode == .night
        let trait = UITraitCollection(userInterfaceStyle: dark ? .dark : .light)
        func solid(_ color: Color) -> UIColor { UIColor(color).resolvedColor(with: trait) }
        card = solid(StrandPalette.surfaceRaised)
        track = black ? Self.hex(0x202227) : dark ? Self.hex(0x2A2E38) : solid(StrandPalette.surfaceInset)
        ink = solid(StrandPalette.textPrimary)
        mute = solid(StrandPalette.textSecondary)
        green = solid(StrandPalette.chargeColor)
        orange = solid(StrandPalette.effortColor)
        blue = solid(StrandPalette.restColor)
        estimate = solid(StrandPalette.metricCyan)
        amber = solid(StrandPalette.statusWarning)
        red = solid(StrandPalette.metricRose)
        stageColors = [StrandPalette.sleepAwake, StrandPalette.sleepREM, StrandPalette.sleepLight, StrandPalette.sleepDeep].map(solid)
        let path = language.flatMap { Bundle.main.path(forResource: $0, ofType: "lproj") }
        words = path.flatMap { Bundle(path: $0) } ?? .main
        let spoken = String((language ?? Bundle.main.preferredLocalizations.first ?? "en").prefix(2))
        locale = Locale(identifier: Locale.current.region.map { "\(spoken)_\($0.identifier)" } ?? spoken)
    }

    private func T(_ key: String, _ args: CVarArg...) -> String {
        let format = words.localizedString(forKey: key, value: key, table: "Tup")
        return args.isEmpty ? format : String(format: format, locale: locale, arguments: args)
    }

    /// What a screen reader says in place of the picture.
    func describe(_ kind: TupWidgetKind, _ d: TupWidgetDay) -> String {
        let value: String?
        switch kind {
        case .today, .day, .week:
            let all = [d.recovery.map { "\(T("today_metric_charge")) \($0)" }, d.sleep.map { "\(T("today_metric_rest")) \($0)" },
                       d.effort.map { "\(T("today_metric_effort")) \(one($0))" }].compactMap { $0 }
            value = all.isEmpty ? nil : all.joined(separator: ", ")
        case .recovery: value = d.recovery.map(String.init)
        case .sleep: value = d.asleepMin.map(spanOf)
        case .effort: value = d.effort.map(one)
        case .heart: value = d.heartNow.map { "\($0) bpm, \(clockOf(d.heartAt))" }
        case .stress: value = d.stress.map(one)
        case .energy: value = d.energy.map(String.init)
        case .steps: value = d.steps.map(String.init)
        case .strap: value = d.battery.map { "\($0)%" }
        }
        return "\(T(kind.title)): \(value ?? T("tuup_waiting"))"
    }

    /// The card's own color, for the edge the picture may leave.
    func edge(_ kind: TupWidgetKind, _ d: TupWidgetDay, _ size: CGSize) -> UIColor { background(kind, d, formatOf(kind, size)) }

    func draw(_ kind: TupWidgetKind, _ day: TupWidgetDay, _ size: CGSize, scale: CGFloat = 3) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).image { r in
            c = r.cgContext
            let shape = formatOf(kind, size)
            c.setFillColor(background(kind, day, shape).cgColor)
            c.fill(CGRect(origin: .zero, size: size))
            let (wide, high) = (size.width, size.height)
            let fit: CGFloat
            switch shape {
            case .small: fit = min(wide, high) / 78
            case .strip: fit = min(high / 78, wide / 330, 1.35)
            case .square: fit = min(wide, high) / 170
            case .wide: fit = min(wide / 340, high / 166)
            case .large: fit = min(wide / 340, high / 330)
            }
            c.scaleBy(x: fit, y: fit)
            w = wide / fit
            h = high / fit
            // Nothing to chart yet: the square's sentence and picture fill a bigger card better than an empty chart.
            let waiting: Bool
            switch kind {
            case .sleep: waiting = day.asleepMin == nil
            case .stress: waiting = day.stress == nil
            case .energy: waiting = day.energy == nil
            default: waiting = false
            }
            switch shape {
            case .wide: if waiting { grown(kind, day, 1) } else { self.wide(kind, day) }
            case .large: if waiting { grown(kind, day, 1.6) } else { large(kind, day) }
            case .small:
                c.translateBy(x: (w - 78) / 2, y: (h - 78) / 2)
                w = 78
                h = 78
                small(kind, day)
            case .strip: dayLine(day, 16)
            case .square: square(kind, day)
            }
        }
    }

    /// The square's layout, `by` times as big, over the whole card.
    private func grown(_ kind: TupWidgetKind, _ d: TupWidgetDay, _ by: CGFloat) {
        c.scaleBy(x: by, y: by)
        w /= by
        h /= by
        square(kind, d)
    }

    private func formatOf(_ kind: TupWidgetKind, _ s: CGSize) -> Format {
        if s.width < 115 { return .small }
        if kind == .day && s.width >= 245 { return .strip }
        if s.width < 245 { return .square }
        return s.height < 290 ? .wide : .large
    }

    private func background(_ kind: TupWidgetKind, _ d: TupWidgetDay, _ shape: Format) -> UIColor {
        if kind == .sleep, shape != .small, d.asleepMin == nil { return Self.hex(black ? 0x090D22 : 0x232C5E) }
        if kind == .sleep, shape == .square { return Self.hex(black ? 0x0B1236 : 0x3348C4) }
        return card
    }

    // MARK: - One cell

    private func small(_ kind: TupWidgetKind, _ d: TupWidgetDay) {
        let m: CGFloat = 39
        switch kind {
        case .today, .recovery, .day:
            recoveryArc(d, m, m, 66, 6, 20)
            icon(Self.pulse, m - 7.5, 57, 15, d.recovery.map(recoveryColor) ?? mute)
        case .sleep:
            arcScore(m, m, 66, 6, d.sleep.map(String.init), Double(d.sleep ?? 0) / 100, blue, 20, Self.moon)
            if d.sleep != nil { icon(Self.moon, m - 7.5, 57, 15, blue) }
        case .effort:
            arcScore(m, m, 66, 6, d.effort.map(one), (d.effort ?? 0) / d.effortMax, orange, 20, Self.bolt)
            if d.effort != nil { icon(Self.bolt, m - 7.5, 57, 15, orange) }
        case .heart:
            heart(m - 10, 11, 20, heartColor(d))
            stack(d.heartNow.map(String.init), "bpm", heartOld(d) ? mute : ink)
        case .steps:
            icon(Self.feet, m - 10, 11, 20, green)
            stack(d.steps.map(whole), T("tuup_steps").lowercased(), ink)
        case .stress:
            guard let s = d.stress else {
                icon(Self.pulse, m - 10, 11, 20, mute)
                stack(nil, "", ink)
                return
            }
            number(one(s), m, 12, 20, align: .center)
            stressBars(d, 13, 36, 52, 16, 9, 4)
            text(stressWord(s), m, 57, 11, 600, stressColor(s), .center)
        case .energy:
            pile(d.energy, 14, 16, 20, 42)
            if let e = d.energy { number("\(e)", 42, 29, 20) } else { text("\u{2013}", 46, 28, 18, 600, mute) }
        case .strap:
            icon(Self.strap, m - 10, 10, 20, strapColor(d))
            number(d.battery.map(String.init) ?? "\u{2013}", m, 35, 20, unit: d.battery != nil ? "%" : "", align: .center)
            bar(16, 61, 46, 5, Double(d.battery ?? 0) / 100, batteryColor(d))
        case .week:
            text(T("tuup_week"), m, 10, 11, 500, mute, .center)
            weekBars(d, { $0.recovery.map(Double.init) }, 100, recoveryColor, 11, 28, 56, 38, 6, numbers: false, letters: false)
        }
    }

    private func stack(_ value: String?, _ unit: String, _ color: UIColor) {
        fitted(value ?? "\u{2013}", 39, 35, 20, 66, value == nil ? mute : color)
        if value != nil { text(unit, 39, 57, 11, 500, mute, .center) }
    }

    // MARK: - The day on one line

    /// The day from midnight to midnight: the night, the last workout and where we are now. iPhone has no size of
    /// one row, so the name and the hours take the room around the line.
    private func dayLine(_ d: TupWidgetDay, _ p: CGFloat) {
        let start = startOf(d.day)
        let y = h / 2 - 14
        let wide = w - 2 * p
        func x(_ sec: Int) -> CGFloat { p + min(1, max(0, CGFloat(sec - start) / 86_400)) * wide }
        head(Self.pulse, T("tuup_my_day"), green, p)
        text(clockOf(nowSec), w - p, p + 1, 12, 500, mute, .right)
        round(p, y, wide, 12, 6, track)
        if let bed = d.bed, let wake = d.wake, wake > start {
            let a = x(bed)
            round(a, y, max(12, x(wake) - a), 12, 6, blue)
        }
        if let job = d.workout {
            let a = x(job.start)
            round(a, y, max(12, x(job.end) - a), 12, 6, orange)
        }
        let here = min(w - p - 7, max(p + 7, x(nowSec)))
        dot(here, y + 6, 10, card)
        dot(here, y + 6, 7, ink)
        hours(p, y + 21)
        let ty = h - p - 17
        icon(Self.moon, p, ty + 1, 14, blue)
        text(d.asleepMin.map { spanOf($0) } ?? T("tuup_after_sleep"), p + 19, ty, 13, 600, d.asleepMin == nil ? mute : ink)
        if let job = d.workout {
            let effort = job.effort.map { "\(T("today_metric_effort").lowercased()) \(one($0))" } ?? ""
            text(effort, w - p, ty + 1, 12, 500, mute, .right)
            let right = w - p - (effort.isEmpty ? 0 : width(effort, 12, 500) + 6)
            let title = "\(job.name) \(max(1, (job.end - job.start) / 60)) min"
            let room = right - p - 100
            text(title, right, ty, 13, 600, ink, .right, max: room)
            icon(Self.run, right - min(width(title, 13, 600), room) - 20, ty, 15, orange)
        } else {
            text(d.effort.map { "\(T("today_metric_effort")) \(one($0))" } ?? "", w - p, ty, 13, 600, orange, .right)
        }
    }

    // MARK: - Two by two

    private func square(_ kind: TupWidgetKind, _ d: TupWidgetDay) {
        let p: CGFloat = 14
        let cx = w / 2, cy = h / 2
        switch kind {
        case .today, .day:
            recoveryArc(d, cx, cy - 18, 106, 10, 34)
            let y = h - 36
            func foot(_ x: CGFloat, _ mark: String, _ value: String?, _ color: UIColor) {
                let v = value ?? "\u{2013}"
                let total = 22 + width(v, 20, 700)
                icon(mark, x - total / 2, y + 2, 16, color)
                number(v, x - total / 2 + 22, y, 20, color: value == nil ? mute : ink)
            }
            foot(w * 0.28, Self.moon, d.sleep.map(String.init), blue)
            foot(w * 0.72, Self.bolt, d.effort.map(one), orange)
        case .recovery:
            recoveryArc(d, cx, cy, 138, 11, 44, ticks: true)
            text(T("today_metric_charge"), cx, cy + 49, 12, 600, d.recovery.map(recoveryColor) ?? mute, .center)
        case .effort: effortGauge(d, cx, cy, 138, 40, 25, 17, 49)
        case .sleep:
            sky(w, h, 1.15, w - 66, 12, faded: d.asleepMin == nil)
            text(T("today_metric_rest"), p, p, 13, 600, .white)
            guard let asleep = d.asleepMin else {
                paragraph(T("tuup_w_sleep_wait"), p, h - p - 50, 13, w - 2 * p, Self.nightText)
                return
            }
            number(spanOf(asleep), p, h - 101, 36, color: .white)
            text(nightSpan(d), p, h - 57, 12, 500, Self.nightText)
            bar(p, h - 35, w - 2 * p, 6, Double(asleep) / Double(d.needMin ?? 480), .white, Self.hex(black ? 0x24327A : 0x5A6CE0))
            if let need = d.needMin { text("\(T("tuup_goal")) \(spanOf(need))", p, h - 25, 11, 500, Self.nightText) }
            if let s = d.sleep { text(T("tuup_w_score", s), w - p, h - 25, 11, 600, .white, .right) }
        case .heart:
            heart(p, p, 16, heartColor(d))
            text(T("tuup_heart"), p + 22, p, 13, 600, ink)
            guard let now = d.heartNow else {
                paragraph(T("tuup_heart_waiting"), p, h - p - 34, 13, w - 2 * p, mute)
                return
            }
            let old = heartOld(d)
            text(clockOf(d.heartAt), w - p, p + 1, 11, old ? 600 : 500, old ? amber : mute, .right)
            number("\(now)", p, 38, 34, unit: "bpm", color: old ? mute : ink)
            curve(d.heart, p, 78, w - 2 * p, h - 78 - 34, heartColor(d), gap: Self.heartGap)
            text("\(T("tuup_min")) \(d.heartMin ?? now)", p, h - 28, 11, 500, mute)
            text("\(T("tuup_max")) \(d.heartMax ?? now)", w - p, h - 28, 11, 500, mute, .right)
        case .stress:
            head(Self.pulse, T("nav_stress"), d.stress.map(stressColor) ?? mute, p)
            guard let s = d.stress else {
                paragraph(T("tuup_stress_waiting"), p, h - p - 34, 13, w - 2 * p, mute)
                return
            }
            text(stressWord(s), w - p, p, 12, 600, stressColor(s), .right)
            number(one(s), p, 38, 34)
            stressBars(d, p, 82, w - 2 * p, h - 82 - 34, 24, 4)
            text("0h", p, h - 28, 11, 500, mute)
            text("24h", w - p, h - 28, 11, 500, mute, .right)
        case .energy:
            head(Self.flame, T("tuup_tr_energy"), d.energy.map(energyColor) ?? mute, p)
            pile(d.energy, w - p - 36, h - p - 76, 36, 76)
            guard let e = d.energy else {
                paragraph(T("tuup_after_sleep"), p, h - p - 18, 13, w - 80, mute)
                return
            }
            number("\(e)", p, h - 78, 42)
            if let woke = d.energyWake { paragraph(T("tuup_w_woke", woke), p, h - 29, 11, w - 2 * p - 42, mute) }
        case .steps:
            head(Self.feet, T("tuup_steps"), green, p)
            number(d.steps.map(whole) ?? "\u{2013}", p, 38, 34, color: d.steps == nil ? mute : ink)
            weekBars(d, { $0.steps.map(Double.init) }, nil, { _ in self.green }, p, 82, w - 2 * p, h - 82 - 14, 14, numbers: false, letters: true)
        case .strap:
            head(Self.strap, T("tuup_strap"), strapColor(d), p)
            picture(cx - 70, 34, 140, h - 34 - 66)
            let y = h - 62
            if far(d) {
                text(T("tuup_w_far"), p, y, 13, 600, amber)
                text(lastOf(d.lastSeen), p, y + 20, 12, 500, mute, max: w - 2 * p)
            } else {
                number(d.battery.map(String.init) ?? "\u{2013}", p, y, 26, unit: d.battery != nil ? "%" : "")
                if let left = daysLeft(d) { text(left, w - p, y + 9, 12, 500, mute, .right) }
                bar(p, h - 24, w - 2 * p, 8, Double(d.battery ?? 0) / 100, batteryColor(d))
            }
        case .week:
            head(Self.rise, T("tuup_week"), green, p)
            if let mean = average(d, { $0.recovery.map(Double.init) }) { text("\(T("tuup_avg")) \(plain(mean))", w - p, p + 1, 11, 500, mute, .right) }
            weekBars(d, { $0.recovery.map(Double.init) }, 100, recoveryColor, p, 40, w - 2 * p, h - 40 - 14, 15, numbers: true, letters: true)
        }
    }

    private func effortGauge(_ d: TupWidgetDay, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ z: CGFloat, _ up: CGFloat, _ of: CGFloat, _ name: CGFloat) {
        arc(x, y, size, 11, (d.effort ?? 0) / d.effortMax, orange, goal: d.effortGoal.map { $0 / d.effortMax })
        if let e = d.effort {
            number(one(e), x, y - up, z, align: .center)
            if let goal = d.effortGoal { text(T("tuup_w_of", plain(goal)), x, y + of, 12, 500, mute, .center) }
        } else {
            text(T("tuup_waiting"), x, y - 9, 14, 600, mute, .center)
        }
        text(T("today_metric_effort"), x, y + name, 12, 600, orange, .center)
    }

    // MARK: - Four by two

    private func wide(_ kind: TupWidgetKind, _ d: TupWidgetDay) {
        let p: CGFloat = 16
        switch kind {
        case .today, .day: threeArcs(d, h / 2 + 2, 92, 126, 26, 40)
        case .heart: heartPanel(d, p, p, h - p)
        case .sleep: sleepPanel(d, p, p, h - p)
        case .week: weekPanel(d, p, p, h - p, effort: false)
        case .recovery:
            let x = p + 66, y = h / 2 + 2
            recoveryArc(d, x, y, 132, 11, 42, ticks: true)
            text(T("today_metric_charge"), x, y + 48, 12, 600, d.recovery.map(recoveryColor) ?? mute, .center)
            beside(d, p, { $0.recovery.map(Double.init) }, 100, recoveryColor)
        case .effort:
            effortGauge(d, p + 66, h / 2 + 2, 132, 38, 24, 16, 48)
            beside(d, p, { $0.effort }, d.effortMax, { _ in self.orange })
        case .stress: stressPanel(d, p, p, h - p)
        case .energy: energyPanel(d, p, p, h - p)
        case .steps: stepsPanel(d, p, p, h - p)
        case .strap: strapPanel(d, p)
        }
    }

    /// The week that stands right of a gauge.
    private func beside(_ d: TupWidgetDay, _ p: CGFloat, _ value: @escaping (Bar) -> Double?, _ top: Double, _ color: @escaping (Int) -> UIColor) {
        let x = p + 158
        text(T("tuup_week"), x, p, 12, 500, mute)
        weekBars(d, value, top, color, x, p + 22, w - p - x, h - 2 * p - 22, 15, numbers: true, letters: true)
    }

    // MARK: - Four by four

    private func large(_ kind: TupWidgetKind, _ d: TupWidgetDay) {
        let p: CGFloat = 16
        switch kind {
        case .today, .day:
            threeArcs(d, 82, 86, 114, 24, 36)
            line(p, 153)
            heartPanel(d, p, 163, h - 72)
            line(p, h - 60)
            let items: [(mark: String, name: String, value: String?)] = [
                (Self.feet, T("tuup_steps"), d.steps.map(whole)), (Self.pulse, T("nav_stress"), d.stress.map(one)),
                (Self.flame, T("tuup_tr_energy"), d.energy.map(String.init)), (Self.strap, T("tuup_strap"), d.battery.map { "\($0)%" }),
            ]
            let used = items.map { max(width($0.name, 11, 500) + 18, width($0.value ?? "\u{2013}", 18, 700)) }
            let gap = (w - 2 * p - used.reduce(0, +)) / 3
            var x = p
            for (i, item) in items.enumerated() {
                icon(item.mark, x, h - 49, 13, mute)
                text(item.name, x + 18, h - 50, 11, 500, mute)
                number(item.value ?? "\u{2013}", x, h - 32, 18, color: item.value == nil ? mute : ink)
                x += used[i] + gap
            }
        case .week: weekPanel(d, p, p, h - p, effort: true)
        case .heart: heartPanel(d, p, p, h - p)
        case .sleep: sleepPanel(d, p, p, h - p)
        case .stress: stressPanel(d, p, p, h - p)
        case .energy: energyPanel(d, p, p, h - p)
        case .steps: stepsPanel(d, p, p, h - p)
        // The square, twice as big: the picture is what fills the room here.
        case .strap: grown(kind, d, 1.8)
        case .recovery, .effort:
            let recovery = kind == .recovery
            let r: CGFloat = 160
            let cy = p + r / 2
            if recovery {
                recoveryArc(d, w / 2, cy, r, 13, 52, ticks: true)
            } else {
                arc(w / 2, cy, r, 13, (d.effort ?? 0) / d.effortMax, orange, goal: d.effortGoal.map { $0 / d.effortMax })
                if let e = d.effort { number(one(e), w / 2, cy - 26, 48, align: .center) } else { text(T("tuup_waiting"), w / 2, cy - 9, 14, 600, mute, .center) }
            }
            let tint = recovery ? d.recovery.map(recoveryColor) ?? mute : orange
            text(T(recovery ? "today_metric_charge" : "today_metric_effort"), w / 2, cy + 54, 13, 600, tint, .center)
            line(p, p + r + 6)
            let y = p + r + 18
            weekBars(d, { recovery ? $0.recovery.map(Double.init) : $0.effort }, recovery ? 100 : d.effortMax, { recovery ? self.recoveryColor($0) : self.orange },
                     p, y, w - 2 * p, h - p - y, 28, numbers: true, letters: true)
        }
    }

    // MARK: - Panels shared by the big sizes

    private func threeArcs(_ d: TupWidgetDay, _ cy: CGFloat, _ side: CGFloat, _ mid: CGFloat, _ zSide: CGFloat, _ zMid: CGFloat) {
        let low = cy + mid / 2 - 8
        let cx = [16 + side / 2, w / 2, w - 16 - side / 2]
        for (i, name) in ["today_metric_rest", "today_metric_charge", "today_metric_effort"].enumerated() {
            let s = i == 1 ? mid : side
            third(i, d, cx[i], low - s / 2 - 4, s, i == 1 ? 11 : 8, i == 1 ? zMid : zSide)
            text(T(name), cx[i], low, 12, 600, thirdColor(i, d), .center)
        }
    }

    private func third(_ i: Int, _ d: TupWidgetDay, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ stroke: CGFloat, _ z: CGFloat) {
        switch i {
        case 0: arcScore(x, y, size, stroke, d.sleep.map(String.init), Double(d.sleep ?? 0) / 100, blue, z, Self.moon)
        case 1: recoveryArc(d, x, y, size, stroke, z)
        default: arcScore(x, y, size, stroke, d.effort.map(one), (d.effort ?? 0) / d.effortMax, orange, z, Self.bolt)
        }
    }

    private func thirdColor(_ i: Int, _ d: TupWidgetDay) -> UIColor { i == 0 ? blue : i == 1 ? d.recovery.map(recoveryColor) ?? green : orange }

    private func heartPanel(_ d: TupWidgetDay, _ p: CGFloat, _ top: CGFloat, _ bottom: CGFloat) {
        heart(p, top + 3, 16, heartColor(d))
        text(T("tuup_heart"), p + 22, top + 3, 13, 600, ink)
        if let now = d.heartNow {
            let old = heartOld(d)
            text("bpm", w - p, top + 7, 11, 500, mute, .right)
            let x = w - p - width(" bpm", 11, 500)
            number("\(now)", x, top, 24, color: old ? mute : ink, align: .right)
            text(clockOf(d.heartAt), x - width("\(now)", 24, 700) - 8, top + 7, 11, old ? 600 : 500, old ? amber : mute, .right)
        } else {
            text(T("tuup_waiting"), w - p, top + 3, 12, 500, mute, .right)
        }
        let y = top + 34, foot = bottom - 15
        grid(p, y, foot - 6)
        dayCurve(d, d.heart, p, y, foot - 6, heartColor(d), gap: Self.heartGap)
        hours(p, foot)
    }

    private func stressPanel(_ d: TupWidgetDay, _ p: CGFloat, _ top: CGFloat, _ bottom: CGFloat) {
        head(Self.pulse, T("nav_stress"), d.stress.map(stressColor) ?? mute, p, top + 3)
        guard let s = d.stress else { return }
        number(one(s), w - p, top, 24, align: .right)
        text(stressWord(s), w - p - width(one(s), 24, 700) - 8, top + 6, 12, 600, stressColor(s), .right)
        let foot = bottom - 15
        stressBars(d, p, top + 38, w - 2 * p, foot - 8 - top - 38, 48, 4.5)
        hours(p, foot)
    }

    private func energyPanel(_ d: TupWidgetDay, _ p: CGFloat, _ top: CGFloat, _ bottom: CGFloat) {
        head(Self.flame, T("tuup_tr_energy"), d.energy.map(energyColor) ?? mute, p, top + 3)
        guard let e = d.energy else { return }
        number("\(e)", w - p, top, 24, align: .right)
        if let woke = d.energyWake { text(T("tuup_w_woke", woke), w - p - width("\(e)", 24, 700) - 8, top + 7, 11, 500, mute, .right) }
        let foot = bottom - 15
        grid(p, top + 34, foot - 6)
        dayCurve(d, d.energyCurve, p, top + 34, foot - 6, energyColor(e), lo: 0, hi: 100)
        hours(p, foot)
    }

    private func stepsPanel(_ d: TupWidgetDay, _ p: CGFloat, _ top: CGFloat, _ bottom: CGFloat) {
        head(Self.feet, T("tuup_steps"), green, p, top + 3)
        number(d.steps.map(whole) ?? "\u{2013}", w - p, top, 24, color: d.steps == nil ? mute : ink, align: .right)
        weekBars(d, { $0.steps.map(Double.init) }, nil, { _ in self.green }, p, top + 34, w - 2 * p, bottom - top - 34, 28, numbers: true, letters: true) { self.short($0.steps ?? 0) }
    }

    private func strapPanel(_ d: TupWidgetDay, _ p: CGFloat) {
        picture(p, p + 6, w * 0.42, h - 2 * p - 12)
        let x = p + w * 0.42 + 20
        let y = h / 2
        text(T("tuup_strap"), x, y - 48, 13, 600, ink)
        number(d.battery.map(String.init) ?? "\u{2013}", x, y - 24, 36, unit: d.battery != nil ? "%" : "")
        bar(x, y + 20, w - p - x, 9, Double(d.battery ?? 0) / 100, batteryColor(d))
        text(far(d) ? lastOf(d.lastSeen) : daysLeft(d) ?? "", x, y + 36, 12, 500, far(d) ? amber : mute, max: w - p - x)
    }

    private func weekPanel(_ d: TupWidgetDay, _ p: CGFloat, _ top: CGFloat, _ bottom: CGFloat, effort: Bool) {
        func part(_ name: String, _ y0: CGFloat, _ y1: CGFloat, _ tint: UIColor, _ value: @escaping (Bar) -> Double?, _ most: Double,
                  _ color: @escaping (Int) -> UIColor, _ mean: (Double) -> String) {
            text(name, p, y0, 13, 600, tint)
            if let m = average(d, value) { text("\(T("tuup_avg")) \(mean(m))", w - p, y0 + 1, 12, 500, mute, .right) }
            weekBars(d, value, most, color, p, y0 + 26, w - 2 * p, y1 - y0 - 26, 28, numbers: true, letters: true)
        }
        if !effort {
            part(T("tuup_w_recovery_week"), top, bottom, ink, { $0.recovery.map(Double.init) }, 100, recoveryColor, plain)
            return
        }
        head(Self.rise, T("tuup_w_your_week"), green, p, top)
        let y = top + 28
        let half = (bottom - y) / 2
        part(T("today_metric_charge"), y, y + half - 10, green, { $0.recovery.map(Double.init) }, 100, recoveryColor, plain)
        line(p, y + half - 1)
        part(T("today_metric_effort"), y + half + 9, bottom, orange, { $0.effort }, d.effortMax, { _ in self.orange }, one)
    }

    private func sleepPanel(_ d: TupWidgetDay, _ p: CGFloat, _ top: CGFloat, _ bottom: CGFloat) {
        head(Self.moon, T("today_metric_rest"), blue, p, top + 3)
        guard let asleep = d.asleepMin else { return }
        let span = spanOf(asleep)
        number(span, w - p, top, 24, align: .right)
        if let s = d.sleep { text(T("tuup_w_score", s), w - p - width(span, 24, 700) - 10, top + 6, 12, 600, blue, .right) }
        let foot = bottom - 15
        guard let first = d.stages.first, let last = d.stages.last else {
            bar(p, (top + 30 + foot) / 2 - 6, w - 2 * p, 12, Double(asleep) / Double(d.needMin ?? 480), blue)
            text(nightSpan(d), p, foot, 11, 500, mute)
            if let need = d.needMin { text("\(T("tuup_goal")) \(spanOf(need))", w - p, foot, 11, 500, mute, .right) }
            return
        }
        let y = top + 36
        let lane = (foot - 10 - y) / 4
        let each = (w - 2 * p) / CGFloat(max(1, last.end - first.start))
        func x(_ sec: Int) -> CGFloat { p + CGFloat(sec - first.start) * each }
        for (a, b) in zip(d.stages, d.stages.dropFirst()) where a.kind != b.kind {
            let low = y + (CGFloat(min(a.kind, b.kind)) + 0.5) * lane
            let high = y + (CGFloat(max(a.kind, b.kind)) + 0.5) * lane
            segment(x(b.start), low, x(b.start), high, dark ? Self.hex(0x454B5A) : track, 1)
        }
        for s in d.stages {
            let wide = max(2.5, x(s.end) - x(s.start) - 0.6)
            round(x(s.start), y + CGFloat(s.kind) * lane + 2, wide, min(lane - 4, 26), 3, stageColors[s.kind])
        }
        let names: [(kind: Int, name: String, value: String)] = [(3, "tuup_w_deep"), (1, "tuup_w_rem"), (2, "tuup_w_light"), (0, "tuup_w_awake")]
            .map { ($0.0, T($0.1), spanOf(d.stageMinutes($0.0))) }
        let used = names.map { 16 + width($0.name, 11, 500) + width($0.value, 11, 600) }
        let gap = (w - 2 * p - used.reduce(0, +)) / 3
        var at = p
        for (i, n) in names.enumerated() {
            round(at, foot + 3, 8, 8, 3, stageColors[n.kind])
            text(n.name, at + 12, foot, 11, 500, mute)
            text(n.value, at + 16 + width(n.name, 11, 500), foot, 11, 600, ink)
            at += used[i] + gap
        }
    }

    // MARK: - Pieces

    private func head(_ mark: String, _ name: String, _ tint: UIColor, _ p: CGFloat, _ y: CGFloat? = nil) {
        icon(mark, p, y ?? p, 16, tint)
        text(name, p + 22, y ?? p, 13, 600, ink)
    }

    private func recoveryArc(_ d: TupWidgetDay, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ stroke: CGFloat, _ z: CGFloat, ticks: Bool = false) {
        if d.recovery == nil, let nights = d.nights {
            let all = max(1, d.nightsNeeded)
            let r = size / 2 - stroke / 2 - 1
            let gap: CGFloat = 5
            let step = (270 + gap) / CGFloat(all)
            for i in 0..<all { sweep(x, y, r, 135 + CGFloat(i) * step, step - gap, i < nights ? green : track, stroke) }
            if size >= 100 {
                text(T("tuup_w_night"), x, y - 26, 12, 500, mute, .center)
                number(T("tuup_w_n_of", nights, all), x, y - 8, z * 0.6, align: .center)
            } else {
                number("\(nights)/\(all)", x, y - z * 0.45, z * 0.9, align: .center)
            }
            return
        }
        let tint = d.recovery.map(recoveryColor) ?? green
        arcScore(x, y, size, stroke, d.recovery.map(String.init), Double(d.recovery ?? 0) / 100, d.carried ? faint(tint) : tint, z, Self.pulse, color: d.carried ? mute : ink, ticks: ticks)
    }

    /// A score in its arc; before there is one, the arc is empty and holds the score's own mark.
    private func arcScore(_ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ stroke: CGFloat, _ value: String?, _ share: Double, _ tint: UIColor, _ z: CGFloat, _ mark: String,
                          color: UIColor? = nil, ticks: Bool = false) {
        arc(x, y, size, stroke, share, tint, ticks: ticks)
        if let value { fitted(value, x, y - z / 2, z, size - 2 * stroke - 6, color ?? ink) } else { icon(mark, x - size * 0.15, y - size * 0.15, size * 0.3, mute) }
    }

    private func arc(_ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ stroke: CGFloat, _ share: Double, _ tint: UIColor, ticks: Bool = false, goal: Double? = nil) {
        let r = size / 2 - stroke / 2 - 1
        func at(_ part: Double, _ radius: CGFloat) -> CGPoint {
            let a = CGFloat(135 + 270 * part) * .pi / 180
            return CGPoint(x: x + radius * cos(a), y: y + radius * sin(a))
        }
        sweep(x, y, r, 135, 270, track, stroke)
        let s = min(1, max(0, share))
        if s > 0 { sweep(x, y, r, 135, CGFloat(270 * s), tint, stroke) }
        if ticks {
            for i in 1...19 {
                let a = at(Double(i) / 20, r - stroke / 2 - 5), b = at(Double(i) / 20, r - stroke / 2 - 9)
                segment(a.x, a.y, b.x, b.y, dark ? Self.hex(0x4A4F5C) : mute, 1.5)
            }
        }
        if let goal {
            let g = at(min(1, max(0, goal)), r)
            dot(g.x, g.y, stroke / 2 + 1, card)
            c.setStrokeColor(ink.cgColor)
            c.setLineWidth(2)
            c.strokeEllipse(in: CGRect(x: g.x - stroke / 2 - 1, y: g.y - stroke / 2 - 1, width: stroke + 2, height: stroke + 2))
        } else if s > 0 {
            let g = at(s, r)
            dot(g.x, g.y, stroke * 0.26, .white)
        }
    }

    private func sweep(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ from: CGFloat, _ by: CGFloat, _ color: UIColor, _ width: CGFloat) {
        let path = UIBezierPath(arcCenter: CGPoint(x: x, y: y), radius: r, startAngle: from * .pi / 180, endAngle: (from + by) * .pi / 180, clockwise: true)
        stroke(path.cgPath, color, width)
    }

    private func bar(_ x: CGFloat, _ y: CGFloat, _ wide: CGFloat, _ high: CGFloat, _ share: Double, _ tint: UIColor, _ behind: UIColor? = nil) {
        round(x, y, wide, high, high / 2, behind ?? track)
        let s = CGFloat(min(1, max(0, share)))
        if s > 0 { round(x, y, max(high, wide * s), high, high / 2, tint) }
    }

    private func pile(_ level: Int?, _ x: CGFloat, _ y: CGFloat, _ wide: CGFloat, _ high: CGFloat) {
        round(x + wide * 0.3, y, wide * 0.4, 4, 2, track)
        let body = CGRect(x: x, y: y + 6, width: wide, height: high - 6)
        let shape = UIBezierPath(roundedRect: body, cornerRadius: min(8, wide * 0.3)).cgPath
        fill(shape, track)
        guard let level else { return }
        c.saveGState()
        c.addPath(shape)
        c.clip()
        let tall = body.height * CGFloat(min(100, max(0, level))) / 100
        c.setFillColor(energyColor(level).cgColor)
        c.fill(CGRect(x: x, y: body.maxY - tall, width: wide, height: tall))
        c.restoreGState()
    }

    /// Seven bars, today in full colour. `label` replaces the figure over a bar.
    private func weekBars(_ d: TupWidgetDay, _ value: (Bar) -> Double?, _ top: Double?, _ color: (Int) -> UIColor, _ x: CGFloat, _ y: CGFloat, _ wide: CGFloat, _ high: CGFloat,
                          _ bar: CGFloat, numbers: Bool, letters: Bool, label: ((Bar) -> String)? = nil) {
        let week = d.week.isEmpty ? (0...6).reversed().map { Bar(day: TupWidgetDay.shift(d.day, -$0)) } : d.week
        let highest = week.compactMap(value).max() ?? 0
        let most = top ?? (highest > 0 ? highest : 1)
        let room = high - (numbers ? 19 : 0) - (letters ? 19 : 0)
        let base = y + high - (letters ? 19 : 0)
        let step = (wide - bar) / 6
        if numbers, high > 80, week.allSatisfy({ value($0) == nil }) { text(T("tuup_waiting"), x + wide / 2, base - room / 2 - 8, 13, 500, mute, .center) }
        for (i, b) in week.enumerated() {
            let left = x + CGFloat(i) * step
            let now = i == week.count - 1
            let v = value(b)
            let tall = v.map { max(min(bar, 6), min(room, CGFloat($0 / most) * room)) } ?? 4
            let tint = v.map { color(Int($0.rounded())) } ?? track
            round(left, base - tall, bar, tall, min(bar / 2, 6), now || v == nil ? tint : faint(tint))
            if numbers, let v {
                let s = label?(b) ?? (top == 21 ? one(v) : plain(v))
                text(s, left + bar / 2, base - tall - 18, 11, now ? 600 : 500, now ? ink : mute, .center)
            }
            if letters { text(letter(b.day), left + bar / 2, base + 5, 11, now ? 700 : 500, now ? ink : mute, .center) }
        }
    }

    /// The day's stress in `slots` equal parts; with few of them, only the latest hours.
    private func stressBars(_ d: TupWidgetDay, _ x: CGFloat, _ y: CGFloat, _ wide: CGFloat, _ high: CGFloat, _ slots: Int, _ bar: CGFloat) {
        let start = startOf(d.day)
        let day = slots >= 24
        let each = day ? 86_400 / slots : 3_600
        func means(_ points: [Point]) -> [Int: Double] {
            Dictionary(grouping: points.filter { $0.sec >= start }) { ($0.sec - start) / each }.mapValues { p in p.reduce(0) { $0 + $1.value } / Double(p.count) }
        }
        let read = means(d.stressCurve), guess = means(d.stressEstimate)
        let last = day ? slots - 1 : max(slots - 1, read.keys.max() ?? 0)
        let step = (wide - bar) / CGFloat(slots - 1)
        for i in 0..<slots {
            let slot = last - slots + 1 + i
            let v = read[slot] ?? guess[slot]
            let tall = v.map { max(4, min(high, CGFloat($0 / 3) * high)) } ?? 3
            let tint = v.map { read[slot] == nil ? faint(estimate) : stressColor($0) } ?? track
            round(x + CGFloat(i) * step, y + high - tall, bar, tall, min(bar / 2, tall / 2), tint)
        }
    }

    private func grid(_ p: CGFloat, _ y0: CGFloat, _ y1: CGFloat) {
        for y in [y0, (y0 + y1) / 2, y1] { segment(p, y, w - p, y, track, 1) }
    }

    private func hours(_ p: CGFloat, _ y: CGFloat) {
        for i in 0...4 {
            let x = p + (w - 2 * p) * CGFloat(i) / 4
            text("\(i * 6)h", x, y, 11, 500, mute, i == 0 ? .left : i == 4 ? .right : .center)
        }
    }

    private func dayCurve(_ d: TupWidgetDay, _ points: [Point], _ p: CGFloat, _ y0: CGFloat, _ y1: CGFloat, _ tint: UIColor, lo: Double? = nil, hi: Double? = nil, gap: Int? = nil) {
        let start = startOf(d.day)
        let part = points.filter { $0.sec >= start }
        guard part.count > 1, let first = part.first, let last = part.last else { return }
        func x(_ sec: Int) -> CGFloat { p + min(1, CGFloat(sec - start) / 86_400) * (w - 2 * p) }
        let a = x(first.sec)
        curve(part, a, y0, max(8, x(last.sec) - a), y1 - y0, tint, lo: lo, hi: hi, gap: gap)
    }

    private func curve(_ points: [Point], _ x: CGFloat, _ y: CGFloat, _ wide: CGFloat, _ high: CGFloat, _ tint: UIColor, lo: Double? = nil, hi: Double? = nil, gap: Int? = nil) {
        guard points.count > 1, let from = points.first?.sec, let to = points.last?.sec else { return }
        // About one point every three units: enough for the shape, few enough to stay smooth.
        let span = max(1, to - from)
        let slots = min(120, max(6, Int(wide / 3)))
        let groups = Dictionary(grouping: points) { ($0.sec - from) * slots / span }.sorted { $0.key < $1.key }.map(\.value)
        let mean = groups.map { g -> (sec: Double, value: Double) in
            (g.reduce(0) { $0 + Double($1.sec) } / Double(g.count), g.reduce(0) { $0 + $1.value } / Double(g.count))
        }
        // Where the readings stop for longer than `gap`, the line is an estimate: dashed, in its own color.
        let silent = zip(groups, groups.dropFirst()).map { a, b -> Bool in
            guard let gap, let end = a.last?.sec, let next = b.first?.sec else { return false }
            return next - end > gap
        }
        let low = lo ?? mean.map(\.value).min() ?? 0
        let top = max(hi ?? mean.map(\.value).max() ?? 1, low + 1)
        let pts = mean.map { m -> CGPoint in
            let across = CGFloat((m.sec - Double(from)) / Double(span)) * (wide - 4)
            let up = CGFloat((m.value - low) / (top - low)) * (high - 10)
            return CGPoint(x: x + across, y: y + high - 4 - up)
        }
        func area(_ part: [CGPoint], _ line: CGPath, _ color: UIColor, _ alpha: CGFloat) {
            let shape = CGMutablePath()
            shape.addPath(line)
            shape.addLine(to: CGPoint(x: part[part.count - 1].x, y: y + high))
            shape.addLine(to: CGPoint(x: part[0].x, y: y + high))
            shape.closeSubpath()
            fill(shape, color.withAlphaComponent(alpha))
        }
        var first = 0
        for i in 1...pts.count {
            if i < pts.count, !silent[i - 1] { continue }
            let part = Array(pts[first..<i])
            if part.count == 1 {
                dot(part[0].x, part[0].y, 1.4, tint)
            } else {
                let path = CGMutablePath()
                path.move(to: part[0])
                for k in 1..<part.count {
                    let a = part[k - 1], b = part[k]
                    path.addQuadCurve(to: CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2), control: a)
                }
                path.addLine(to: part[part.count - 1])
                area(part, path, tint, dark ? 0.24 : 0.18)
                stroke(path, tint, 2.4)
            }
            if i < pts.count {
                let join = CGMutablePath()
                join.move(to: pts[i - 1])
                join.addLine(to: pts[i])
                area([pts[i - 1], pts[i]], join, estimate, 0.08)
                c.saveGState()
                c.setLineDash(phase: 0, lengths: [2, 4])
                stroke(join, estimate, 2)
                c.restoreGState()
            }
            first = i
        }
        if let end = pts.last { dot(end.x, end.y, 4, tint) }
    }

    private func sky(_ wide: CGFloat, _ high: CGFloat, _ scale: CGFloat, _ x: CGFloat, _ y: CGFloat, faded: Bool) {
        let stars: [(CGFloat, CGFloat, CGFloat)] = [(20, high * 0.34, 1.2), (wide * 0.52, high * 0.13, 1.5), (wide * 0.39, high * 0.235, 1), (wide - 22, high * 0.45, 1.3)]
        for s in stars { dot(s.0, s.1, s.2, UIColor(white: 1, alpha: 0.85)) }
        c.saveGState()
        c.translateBy(x: x, y: y)
        c.scaleBy(x: scale, y: scale)
        fill(SVGPath.of("M44 33A21 21 0 1 1 21 8a17 17 0 0 0 23 25z"), Self.hex(faded ? 0x6473BD : 0xFFE3A1))
        c.restoreGState()
    }

    private func picture(_ x: CGFloat, _ y: CGFloat, _ wide: CGFloat, _ high: CGFloat) {
        guard let image = UIImage(named: "strap_band"), image.size.width > 0 else { return }
        let s = min(wide / image.size.width, high / image.size.height)
        let size = CGSize(width: image.size.width * s, height: image.size.height * s)
        image.draw(in: CGRect(x: x + (wide - size.width) / 2, y: y + (high - size.height) / 2, width: size.width, height: size.height))
    }

    private func line(_ p: CGFloat, _ y: CGFloat) {
        c.setFillColor(track.cgColor)
        c.fill(CGRect(x: p, y: y, width: w - 2 * p, height: 1))
    }
    private func round(_ x: CGFloat, _ y: CGFloat, _ wide: CGFloat, _ high: CGFloat, _ r: CGFloat, _ color: UIColor) {
        guard wide > 0, high > 0 else { return }
        fill(UIBezierPath(roundedRect: CGRect(x: x, y: y, width: wide, height: high), cornerRadius: min(r, wide / 2, high / 2)).cgPath, color)
    }
    private func dot(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ color: UIColor) {
        c.setFillColor(color.cgColor)
        c.fillEllipse(in: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r))
    }
    private func segment(_ x0: CGFloat, _ y0: CGFloat, _ x1: CGFloat, _ y1: CGFloat, _ color: UIColor, _ width: CGFloat) {
        let path = CGMutablePath()
        path.move(to: CGPoint(x: x0, y: y0))
        path.addLine(to: CGPoint(x: x1, y: y1))
        stroke(path, color, width)
    }
    private func fill(_ path: CGPath, _ color: UIColor) {
        c.setFillColor(color.cgColor)
        c.addPath(path)
        c.fillPath()
    }
    private func stroke(_ path: CGPath, _ color: UIColor, _ width: CGFloat) {
        c.setStrokeColor(color.cgColor)
        c.setLineWidth(width)
        c.setLineCap(.round)
        c.setLineJoin(.round)
        c.addPath(path)
        c.strokePath()
    }

    private func icon(_ d: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ color: UIColor) { mark(d, x, y, size) { stroke($0, color, 2) } }
    private func heart(_ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ color: UIColor) { mark(Self.heartShape, x, y, size) { fill($0, color) } }
    private func mark(_ d: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ paint: (CGPath) -> Void) {
        c.saveGState()
        c.translateBy(x: x, y: y)
        c.scaleBy(x: size / 24, y: size / 24)
        paint(SVGPath.of(d))
        c.restoreGState()
    }

    // MARK: - Text

    private func style(_ size: CGFloat, _ weight: Int, _ color: UIColor) -> [NSAttributedString.Key: Any] {
        let name = weight == 700 ? "TupFigtree-Bold" : weight == 600 ? "TupFigtree-SemiBold" : "TupFigtree-Medium"
        let font = UIFont(name: name, size: size) ?? .systemFont(ofSize: size, weight: weight == 700 ? .bold : weight == 600 ? .semibold : .medium)
        return [.font: font, .foregroundColor: color, .kern: weight == 700 ? -0.02 * size : 0]
    }

    private func width(_ s: String, _ size: CGFloat, _ weight: Int) -> CGFloat { NSAttributedString(string: s, attributes: style(size, weight, ink)).size().width }

    /// Writes `s` with its foot on `baseline`.
    private func write(_ s: String, _ left: CGFloat, _ baseline: CGFloat, _ look: [NSAttributedString.Key: Any]) {
        let ascender = (look[.font] as? UIFont)?.ascender ?? 0
        NSAttributedString(string: s, attributes: look).draw(at: CGPoint(x: left, y: baseline - ascender))
    }

    /// One line whose top is `y`; shrinks to stay inside `max`.
    private func text(_ s: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ weight: Int, _ color: UIColor, _ align: Side = .left, max most: CGFloat = .infinity) {
        if s.isEmpty { return }
        var wide = width(s, size, weight)
        var z = size
        if wide > most, most > 0 {
            z = size * most / wide
            wide = most
        }
        write(s, align == .left ? x : align == .right ? x - wide : x - wide / 2, y + size * 0.975, style(z, weight, color))
    }

    /// A figure whose digits fill the height from `y` to `y + size`.
    private func number(_ s: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, unit: String = "", color: UIColor? = nil, align: Side = .left) {
        let small = max(11, size * 0.42)
        let own = width(s, size, 700)
        let gap = unit.isEmpty ? 0 : size * 0.1
        let total = own + gap + (unit.isEmpty ? 0 : width(unit, small, 500))
        let left = align == .left ? x : align == .right ? x - total : x - total / 2
        write(s, left, y + size * 0.85, style(size, 700, color ?? ink))
        if !unit.isEmpty { write(unit, left + own + gap, y + size * 0.85, style(small, 500, color ?? mute)) }
    }

    private func fitted(_ s: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ most: CGFloat, _ color: UIColor) {
        let z = min(size, size * most / max(1, width(s, size, 700)))
        number(s, x, y + (size - z) / 2, z, color: color, align: .center)
    }

    private func paragraph(_ s: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ most: CGFloat, _ color: UIColor) {
        var lines: [String] = []
        for word in s.split(separator: " ").map(String.init) {
            let joined = lines.last.map { "\($0) \(word)" } ?? word
            if lines.isEmpty || width(joined, size, 500) > most { lines.append(word) } else { lines[lines.count - 1] = joined }
        }
        for (i, l) in lines.enumerated() { text(l, x, y + CGFloat(i) * size * 1.27, size, 500, color, max: most) }
    }

    // MARK: - Words and colours

    private func one(_ v: Double) -> String { String(format: "%.1f", locale: locale, v) }
    private func whole(_ v: Int) -> String { v.formatted(.number.locale(locale)) }
    private func plain(_ v: Double) -> String { "\(Int(v.rounded()))" }
    private func short(_ v: Int) -> String { v >= 1_000 ? one(Double(v) / 1_000) + "k" : "\(v)" }
    private func spanOf(_ m: Int) -> String { "\(m / 60)h" + String(format: "%02d", m % 60) }
    private func startOf(_ day: String) -> Int { Int(Calendar.current.startOfDay(for: TupWidgetDay.date(day)).timeIntervalSince1970) }
    private func average(_ d: TupWidgetDay, _ value: (Bar) -> Double?) -> Double? {
        let v = d.week.compactMap(value)
        return v.isEmpty ? nil : v.reduce(0, +) / Double(v.count)
    }
    private func clockOf(_ sec: Int) -> String {
        let t = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: TimeInterval(sec)))
        return "\(t.hour ?? 0):" + String(format: "%02d", t.minute ?? 0)
    }
    private func letter(_ day: String) -> String {
        let f = DateFormatter()
        f.locale = locale
        f.dateFormat = "EEEEE"
        return f.string(from: TupWidgetDay.date(day)).uppercased()
    }

    private func nightSpan(_ d: TupWidgetDay) -> String {
        guard let bed = d.bed, let wake = d.wake else { return "" }
        return "\(clockOf(bed)) \u{2013} \(clockOf(wake))"
    }
    private func daysLeft(_ d: TupWidgetDay) -> String? {
        guard let n = d.batteryDays, n > 0 else { return nil }
        return n == 1 ? T("tuup_w_day_left", n) : T("tuup_w_days_left", n)
    }
    /// The time for something from today, the date for anything older.
    private func lastOf(_ sec: Int) -> String {
        let at = Date(timeIntervalSince1970: TimeInterval(sec))
        if Calendar.current.isDate(at, inSameDayAs: Date(timeIntervalSince1970: TimeInterval(nowSec))) { return T("tuup_w_last_at", clockOf(sec)) }
        let day = Calendar.current.dateComponents([.day, .month], from: at)
        return T("tuup_w_last_on", "\(day.day ?? 0)/\(day.month ?? 0)")
    }

    private func stressWord(_ v: Double) -> String { v < 1 ? T("tuup_low") : v < 2 ? T("tuup_medium") : T("tuup_high") }
    private func stressColor(_ v: Double) -> UIColor { v < 1 ? green : v < 2 ? amber : orange }
    private func recoveryColor(_ v: Int) -> UIColor { v >= 67 ? green : v >= 34 ? amber : red }
    private func energyColor(_ v: Int) -> UIColor { v >= 60 ? green : v >= 25 ? amber : red }
    private func batteryColor(_ d: TupWidgetDay) -> UIColor { d.battery.map { $0 > 30 ? green : $0 > 15 ? amber : red } ?? mute }
    private func strapColor(_ d: TupWidgetDay) -> UIColor { far(d) ? amber : batteryColor(d) }
    private func heartOld(_ d: TupWidgetDay) -> Bool { nowSec - d.heartAt > 3_600 }
    private func heartColor(_ d: TupWidgetDay) -> UIColor { d.heartNow == nil ? mute : heartOld(d) ? faint(red) : red }
    private func far(_ d: TupWidgetDay) -> Bool { d.lastSeen > 0 && nowSec - d.lastSeen > 2 * 3_600 }

    /// The colour at half strength over the card, solid so overlapping shapes do not show through.
    private func faint(_ color: UIColor) -> UIColor {
        var a: (r: CGFloat, g: CGFloat, b: CGFloat, a: CGFloat) = (0, 0, 0, 0), b = a
        color.getRed(&a.r, green: &a.g, blue: &a.b, alpha: &a.a)
        card.getRed(&b.r, green: &b.g, blue: &b.b, alpha: &b.a)
        return UIColor(red: (a.r + b.r) / 2, green: (a.g + b.g) / 2, blue: (a.b + b.b) / 2, alpha: 1)
    }

    private static func hex(_ v: Int) -> UIColor {
        UIColor(red: CGFloat(v >> 16 & 255) / 255, green: CGFloat(v >> 8 & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: 1)
    }

    private static let heartGap = 300
    private static let nightText = hex(0xDFE5FF)
    private static let heartShape = "M12 20.5S3.8 15.4 3.8 9.6A4.5 4.5 0 0 1 12 7a4.5 4.5 0 0 1 8.2 2.6c0 5.8-8.2 10.9-8.2 10.9z"
    private static let moon = "M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10z"
    private static let pulse = "M2.5 12.5h5l2.5-7 4 13 2.500-6h5"
    private static let bolt = "M13 3L5.500 13.500H12L11 21l7.500-10.500H12z"
    private static let run = "M12.700 4.800a1.800 1.800 0 1 0 3.600 0a1.800 1.800 0 1 0-3.600 0M7 11l3.500-2.800L14 10l2 3h3M12.500 9.500l-2 4.500 3 2.500V21M10 14l-1.500 3.500H5"
    private static let rise = "M4 17l5-6 4 3.500L20 7M15.500 7H20v4.500"
    private static let flame = "M12 3c.6 3.6 5.6 5.600 5.600 11a5.600 5.600 0 0 1-11.200 0c0-2.200 1-3.600 2.200-4.800.3 1.600 1 2.400 1.900 2.800C10.300 8.600 10.600 5.600 12 3z"
    private static let strap = "M8 8h8v8h-8zM9.500 8V3.500M14.500 8V3.500M9.500 16v4.500M14.500 16v4.500"
    private static let feet = "M8 4c2 0 3 2 3 4.500S10 13 8.500 13 5.500 11 5.500 8.500 6 4 8 4zM6.500 15.500h3.500v1.700a1.750 1.750 0 0 1-3.500 0zM16 7.500c2 0 2.500 2 2.500 4.500s-1.500 4.500-3 4.500-2.500-2-2.500-4.500 1-4.500 3-4.500zM14 19h3.500v.7a1.750 1.750 0 0 1-3.500 0z"
}

/// Turns the path of an SVG drawing into one Core Graphics can fill or stroke. Knows M L H V C S A Z, in both cases.
enum SVGPath {
    static func of(_ d: String) -> CGPath {
        let path = CGMutablePath()
        let chars = Array(d.utf8)
        var i = 0
        var at = CGPoint.zero, start = CGPoint.zero, lastControl: CGPoint?
        var command: UInt8 = 0

        func skip() { while i < chars.count, chars[i] == 32 || chars[i] == 44 { i += 1 } }
        func next() -> CGFloat {
            skip()
            let from = i
            var dot = false
            if i < chars.count, chars[i] == 45 { i += 1 }
            while i < chars.count, (48...57).contains(chars[i]) || (chars[i] == 46 && !dot) {
                if chars[i] == 46 { dot = true }
                i += 1
            }
            if i == from { i += 1 }
            return CGFloat(Double(String(decoding: chars[from..<min(i, chars.count)], as: UTF8.self)) ?? 0)
        }
        /// The two flags of an arc may stand against the next number.
        func flag() -> Bool {
            skip()
            defer { i += 1 }
            return i < chars.count && chars[i] == 49
        }
        func point(_ relative: Bool) -> CGPoint {
            let x = next(), y = next()
            return relative ? CGPoint(x: at.x + x, y: at.y + y) : CGPoint(x: x, y: y)
        }

        while true {
            skip()
            if i >= chars.count { break }
            if (65...90).contains(chars[i]) || (97...122).contains(chars[i]) {
                command = chars[i]
                i += 1
            } else if command == 77 { command = 76 } else if command == 109 { command = 108 }
            let relative = command >= 97
            var control: CGPoint?
            switch command & 0xDF {
            case 77:
                at = point(relative)
                start = at
                path.move(to: at)
            case 76:
                at = point(relative)
                path.addLine(to: at)
            case 72:
                let x = next()
                at.x = relative ? at.x + x : x
                path.addLine(to: at)
            case 86:
                let y = next()
                at.y = relative ? at.y + y : y
                path.addLine(to: at)
            case 67, 83:
                let first = command & 0xDF == 67 ? point(relative) : lastControl.map { CGPoint(x: 2 * at.x - $0.x, y: 2 * at.y - $0.y) } ?? at
                let second = point(relative), end = point(relative)
                path.addCurve(to: end, control1: first, control2: second)
                at = end
                control = second
            case 65:
                let rx = next(), ry = next()
                _ = next()
                let big = flag(), clockwise = flag()
                let end = point(relative)
                arc(path, at, end, max(rx, ry), big, clockwise)
                at = end
            case 90:
                path.closeSubpath()
                at = start
            default: return path
            }
            lastControl = control
        }
        return path
    }

    /// A circle's arc between two points; every drawing here uses round ones.
    private static func arc(_ path: CGMutablePath, _ a: CGPoint, _ b: CGPoint, _ radius: CGFloat, _ big: Bool, _ clockwise: Bool) {
        let dx = b.x - a.x, dy = b.y - a.y
        let apart = (dx * dx + dy * dy).squareRoot()
        guard apart > 0 else { return }
        let r = max(radius, apart / 2)
        let away = max(0, r * r - apart * apart / 4).squareRoot() * (big == clockwise ? -1 : 1)
        let center = CGPoint(x: (a.x + b.x) / 2 - dy / apart * away, y: (a.y + b.y) / 2 + dx / apart * away)
        // Core Graphics counts turns with y pointing up, and here it points down.
        path.addArc(center: center, radius: r, startAngle: atan2(a.y - center.y, a.x - center.x), endAngle: atan2(b.y - center.y, b.x - center.x), clockwise: !clockwise)
    }
}
#endif
