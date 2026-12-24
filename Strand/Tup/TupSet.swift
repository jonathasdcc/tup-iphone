import StrandDesign
import SwiftUI

// The pieces every Settings page is made of: a card of rows, each row one thing in plain words.
// Twin of the Android file SettingsKit.kt.

/// Rows in one card, with a line between them and an optional name on top. A nil row is left out.
struct SetGroup: View {
    let title: String?
    let rows: [AnyView]
    init(_ title: String? = nil, _ rows: [AnyView?]) { self.title = title; self.rows = rows.compactMap { $0 } }
    var body: some View {
        if !rows.isEmpty {
            TCard(padding: 0) {
                VStack(alignment: .leading, spacing: 0) {
                    if let title { SetTitle(title) }
                    ForEach(rows.indices, id: \.self) { i in
                        if i > 0 { RowLine() }
                        rows[i]
                    }
                }.padding(.horizontal, 16).padding(.vertical, 4)
            }
        }
    }
}

struct SetTitle: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).nt(.subhead, Palette.textSecondary).padding(.top, 10).padding(.bottom, 2).accessibilityAddTraits(.isHeader) }
}

/// The name of a part of the page, above its cards.
struct SetSection: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).nt(.title2).padding(.leading, 2).padding(.top, 8).accessibilityAddTraits(.isHeader) }
}

private struct SetWords: View {
    let title: String
    let sub: String?
    var color: Color = Palette.textPrimary
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).nt(.body, color)
            if let sub, !sub.isEmpty { Text(sub).nt(.footnote, Palette.textSecondary) }
        }.fixedSize(horizontal: false, vertical: true).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// What it is, one line on what it is for, and what it is now. With `onTap` it opens something.
struct SetRow<Trailing: View>: View {
    let title: String
    var sub: String?
    var value: String?
    var valueColor: Color
    var icon: String?
    var tint: Color
    var titleColor: Color
    var chevron: Bool
    var onTap: (() -> Void)?
    @ViewBuilder let trailing: () -> Trailing

    init(_ title: String, _ sub: String? = nil, value: String? = nil, valueColor: Color = Palette.textSecondary, icon: String? = nil, tint: Color = Palette.textSecondary,
         titleColor: Color = Palette.textPrimary, chevron: Bool = true, onTap: (() -> Void)? = nil, @ViewBuilder trailing: @escaping () -> Trailing) {
        self.title = title; self.sub = sub; self.value = value; self.valueColor = valueColor; self.icon = icon; self.tint = tint
        self.titleColor = titleColor; self.chevron = chevron; self.onTap = onTap; self.trailing = trailing
    }

    private var row: some View {
        HStack(spacing: 12) {
            if let icon { TileIcon(icon, tint, 34) }
            SetWords(title: title, sub: sub, color: titleColor)
            if let value { Note(value, valueColor) }
            trailing()
            if chevron, onTap != nil { Chevron() }
        }.padding(.vertical, 9).frame(minHeight: 56).contentShape(Rectangle())
    }
    var body: some View {
        if let onTap { Button(action: onTap) { row }.buttonStyle(.plain) } else { row }
    }
}

extension SetRow where Trailing == EmptyView {
    init(_ title: String, _ sub: String? = nil, value: String? = nil, valueColor: Color = Palette.textSecondary, icon: String? = nil, tint: Color = Palette.textSecondary,
         titleColor: Color = Palette.textPrimary, chevron: Bool = true, onTap: (() -> Void)? = nil) {
        self.init(title, sub, value: value, valueColor: valueColor, icon: icon, tint: tint, titleColor: titleColor, chevron: chevron, onTap: onTap) { EmptyView() }
    }
}

struct SetSwitch: View {
    let title: String
    let sub: String?
    let on: Bool
    var enabled: Bool
    let onChange: (Bool) -> Void
    init(_ title: String, _ sub: String? = nil, on: Bool, enabled: Bool = true, onChange: @escaping (Bool) -> Void) {
        self.title = title; self.sub = sub; self.on = on; self.enabled = enabled; self.onChange = onChange
    }
    var body: some View {
        Toggle(isOn: Binding(get: { on }, set: onChange)) { SetWords(title: title, sub: sub) }
            .tint(Palette.chargeColor).disabled(!enabled).padding(.vertical, 7).frame(minHeight: 60)
    }
}

/// A choice between a few words, under its name.
struct SetChoice<Item: Hashable>: View {
    let title: String
    let sub: String?
    let items: [Item]
    let picked: Item
    let label: (Item) -> String
    let onPick: (Item) -> Void
    init(_ title: String, _ sub: String? = nil, _ items: [Item], _ picked: Item, label: @escaping (Item) -> String, onPick: @escaping (Item) -> Void) {
        self.title = title; self.sub = sub; self.items = items; self.picked = picked; self.label = label; self.onPick = onPick
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            SetWords(title: title, sub: sub)
            TupSegments(items, picked, label: label, onSelect: onPick)
        }.padding(.vertical, 12)
    }
}

/// Free content in the same card.
struct SetCard<Content: View>: View {
    @ViewBuilder let content: () -> Content
    var body: some View { TCard { VStack(alignment: .leading, spacing: 12, content: content).frame(maxWidth: .infinity, alignment: .leading) } }
}

struct SetNote: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true).padding(.horizontal, 4) }
}
