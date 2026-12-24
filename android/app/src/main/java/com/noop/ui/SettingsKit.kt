package com.noop.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

// The pieces every Settings page is made of: a card of rows, each row one thing in plain words.

/** Rows in one card, with a line between them and an optional name on top. */
@Composable
internal fun SetGroup(@StringRes title: Int? = null, vararg rows: (@Composable () -> Unit)?) {
    val shown = rows.filterNotNull()
    if (shown.isEmpty()) return
    NoopCard(padding = 0.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            if (title != null) SetTitle(title)
            shown.forEachIndexed { i, row ->
                if (i > 0) RowLine()
                row()
            }
        }
    }
}

@Composable
internal fun SetTitle(@StringRes title: Int, modifier: Modifier = Modifier) = Text(
    uiString(title), style = NoopType.subhead, color = Palette.textSecondary,
    modifier = modifier.padding(top = 10.dp, bottom = 2.dp).semantics { heading() },
)

/** The name of a part of the page, above its cards. */
@Composable
internal fun SetSection(@StringRes title: Int) = Text(
    uiString(title), style = NoopType.title2, color = Palette.textPrimary,
    modifier = Modifier.padding(start = 2.dp, top = 8.dp).semantics { heading() },
)

/** What it is, one line on what it is for, and what it is now. With [onClick] it opens something. */
@Composable
internal fun SetRow(
    title: String,
    sub: String? = null,
    value: String? = null,
    valueColor: Color = Palette.textSecondary,
    icon: ImageVector? = null,
    tint: Color = Palette.textSecondary,
    titleColor: Color = Palette.textPrimary,
    chevron: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 56.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        if (icon != null) TileIcon(icon, tint, size = 34.dp)
        SetWords(title, sub, Modifier.weight(1f), titleColor)
        value?.let { Note(it, color = valueColor) }
        trailing?.invoke()
        if (chevron && onClick != null) Chevron()
    }
}

@Composable
private fun SetWords(title: String, sub: String?, modifier: Modifier, color: Color = Palette.textPrimary) = Column(modifier) {
    Text(title, style = NoopType.body, color = color)
    if (!sub.isNullOrEmpty()) Text(sub, style = NoopType.footnote, color = Palette.textSecondary)
}

/** The whole row is the switch, so there is no small target to hit. */
@Composable
internal fun SetSwitch(title: String, sub: String? = null, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(on, remember { MutableInteractionSource() }, null, enabled, Role.Switch, onChange)
            .heightIn(min = 60.dp).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SetWords(title, sub, Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null, enabled = enabled)
    }
}

/** A choice between a few words, under its name. */
@Composable
internal fun <T> SetChoice(title: String, sub: String? = null, items: List<T>, picked: T, label: (T) -> String, onPick: (T) -> Unit) = Column(
    Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    SetWords(title, sub, Modifier)
    SegmentedPillControl(items, picked, label, onPick, Modifier.fillMaxWidth(), adaptsToAvailableWidth = true)
}

/** Free content in the same card. */
@Composable
internal fun SetCard(content: @Composable ColumnScope.() -> Unit) = NoopCard(padding = 16.dp) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
internal fun SetNote(text: String) = Text(text, style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.padding(horizontal = 4.dp))
