package com.noop.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.Awards.Award
import com.noop.analytics.Awards.Family
import com.noop.analytics.Awards.Tier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The collection of awards: the page behind the trophy, the sheet of one award and the page that greets a new one.

// MARK: - Badges

private object Badges {
    /** Room for the whole collection in the size of the grid. */
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    private fun key(name: String, small: Boolean) = if (small) "s$name" else name
    fun cached(name: String, small: Boolean): ImageBitmap? = cache.get(key(name, small))

    fun read(context: Context, name: String, small: Boolean): ImageBitmap? = cached(name, small) ?: runCatching {
        val options = BitmapFactory.Options().apply { if (small && !name.endsWith("-off") && name != MYSTERY) inSampleSize = 2 }
        context.assets.open("awards/$name.webp").use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
    }.getOrNull()?.also { cache.put(key(name, small), it) }
}

private const val MYSTERY = "mystery"

/** One slow pass of light over the diamonds, then a rest. Still, it is left out: the rays are part of the drawing. */
@Composable
private fun rememberShine(): State<Float>? {
    if (rememberPoseStill()) return null
    return rememberInfiniteTransition(label = "shine").animateFloat(0f, 3.4f, infiniteRepeatable(tween(6_800, easing = LinearEasing), RepeatMode.Restart), label = "shine")
}

/** The light falls on the drawing only: it is painted in a layer of its own, atop the badge. */
private fun Modifier.shine(at: State<Float>?): Modifier = if (at == null) this else drawWithContent {
    val t = at.value
    if (t >= 1f) return@drawWithContent drawContent()
    val x = size.width * (-0.5f + 2f * t)
    val band = size.width * 0.2f
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), Paint())
        drawContent()
        drawRect(
            Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.6f), Color.Transparent), Offset(x - band, 0f), Offset(x + band, band)),
            blendMode = BlendMode.SrcAtop,
        )
        canvas.restore()
    }
}

/** [lit] shows an award still to be earned in its colours. */
@Composable
internal fun Badge(item: AwardItem, size: Dp, shine: State<Float>?, modifier: Modifier = Modifier, lit: Boolean = false) {
    val context = LocalContext.current
    val name = if (item.secret) MYSTERY else if (item.earned || lit) item.award.key else "${item.award.key}-off"
    val small = size < 130.dp
    val picture = produceState(Badges.cached(name, small), name, small) { value = withContext(Dispatchers.IO) { Badges.read(context, name, small) } }.value
    Box(modifier.size(size).shine(shine.takeIf { item.earned && item.award.tier == Tier.DIAMOND })) {
        // The grey ones are drawn for a dark card; on white they would weigh more than the earned ones.
        picture?.let { Image(it, null, Modifier.fillMaxSize(), alpha = if (Palette.isLight && !item.earned && !lit) 0.4f else 1f) }
    }
}

@Composable
private fun TierMark(tier: Tier, modifier: Modifier = Modifier) = Box(modifier.size(10.dp).rotate(45f).clip(RoundedCornerShape(2.dp)).background(tier.color))

private fun nameOf(i: AwardItem) = uiString(if (i.secret) R.string.tuup_aw_surprise else awardWords(i.award).first)
private fun ruleOf(i: AwardItem) = uiString(if (i.secret) R.string.tuup_aw_surprise_r else awardWords(i.award).second)

// MARK: - The page

@Composable
internal fun AwardsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val items by AwardsStore.items.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { AwardsStore.refresh(vm) }
    // Opening the page is what puts out the dot on the trophy.
    LaunchedEffect(items) { items?.let { AwardsStore.mark(vm, it, AwardSeen.VISITED) } }
    AwardsPage(items?.let { AwardsRead(it, TrainTab.on) }, onBack)
}

@Composable
internal fun AwardsPage(read: AwardsRead?, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var open by rememberSaveable { mutableStateOf<Award?>(null) }
    val shine = rememberShine()
    LazyColumn(
        Modifier.fillMaxSize().background(Palette.surfaceBase),
        contentPadding = PaddingValues(start = Metrics.screenPadding, end = Metrics.screenPadding, top = 10.dp, bottom = 28.dp + BottomBarStyleStore.barHeightForContent()),
        verticalArrangement = Arrangement.spacedBy(Metrics.gap),
    ) {
        item {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { BackButton(onBack) }
                Text(uiString(R.string.tuup_aw_title), style = NoopType.headline.copy(fontSize = NoopType.headline.fontSize * 1.08f), color = Palette.textPrimary, maxLines = 1, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.weight(1f))
            }
        }
        if (read == null) {
            item { PageEmpty(TuupIcons.Trophy, MedalGold, true, "") }
            return@LazyColumn
        }
        item { Collection(read) }
        val closest = read.closest
        if (closest.isNotEmpty()) item { Closest(closest) { open = it } }
        items(Family.entries.filter { f -> read.items.any { it.award.family == f } }, key = { it.name }) { f ->
            FamilyCard(f, read.items.filter { it.award.family == f }, shine) { open = it }
        }
    }
    val shown = read?.items?.firstOrNull { it.award == open }
    if (shown != null) AwardSheet(shown, shine) { open = null }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Collection(read: AwardsRead) = NoopCard {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("${read.earned}", style = NoopType.number(52f), color = Palette.textPrimary, maxLines = 1, modifier = Modifier.alignByBaseline())
            Text(" " + uiString(R.string.tuup_aw_of, read.items.size), style = NoopType.headline, color = Palette.textSecondary, maxLines = 1, modifier = Modifier.alignByBaseline().weight(1f))
            Text(uiString(R.string.tuup_aw_share, read.earned * 100 / read.items.size), style = NoopType.subhead, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Family.entries.forEach { f ->
                val part = read.items.filter { it.award.family == f }
                if (part.isNotEmpty()) FillBar(part.count { it.earned }.toFloat() / part.size, f.color, Modifier.weight(1f), height = 8.dp)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Tier.entries.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TierMark(t)
                    Text(" ${read.items.count { it.earned && it.award.tier == t }} ", style = NoopType.number(16f), color = Palette.textPrimary, maxLines = 1)
                    Caption(uiString(t.label))
                }
            }
        }
    }
}

@Composable
private fun Closest(items: List<AwardItem>, onOpen: (Award) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(uiString(R.string.tuup_aw_near), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.padding(start = 4.dp, top = 6.dp).semantics { heading() })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in items) NoopCard(Modifier.weight(1f).clickable(role = Role.Button) { onOpen(i.award) }, padding = 10.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Badge(i, 72.dp, null, Modifier.alpha(0.6f), lit = true)
                AwardName(nameOf(i), Palette.textPrimary)
                FillBar(i.fraction, i.award.family.color, height = 6.dp)
                Caption(awardLeft(i))
            }
        }
        repeat(3 - items.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** Two lines are always kept, so the row under it stays level. */
@Composable
private fun AwardName(text: String, color: Color) = Text(
    text, style = NoopType.caption.copy(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold), color = color,
    textAlign = TextAlign.Center, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
)

@Composable
private fun FamilyCard(family: Family, items: List<AwardItem>, shine: State<Float>?, onOpen: (Award) -> Unit) = NoopCard(padding = 10.dp) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(uiString(family.label), style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.weight(1f).semantics { heading() })
            Text(uiString(R.string.tuup_x_of_y, items.count { it.earned }, items.size), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = family.color, maxLines = 1)
        }
        for (row in items.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in row) Cell(i, shine, Modifier.weight(1f)) { onOpen(i.award) }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Cell(i: AwardItem, shine: State<Float>?, modifier: Modifier, onClick: () -> Unit) {
    val name = nameOf(i)
    val said = listOf(name, ruleOf(i), i.on?.let { "${uiString(R.string.tuup_aw_won_on)} ${dayAndMonth(it)}" } ?: if (i.secret || i.award.target == 1) uiString(R.string.tuup_aw_once) else awardProgress(i)).joinToString(". ")
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = said },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Badge(i, 74.dp, shine)
        AwardName(name, if (i.earned) Palette.textPrimary else Palette.textSecondary)
        Box(Modifier.heightIn(min = 16.dp), contentAlignment = Alignment.Center) {
            if (i.on != null) Caption(dayAndMonth(i.on))
            else if (!i.secret) FillBar(i.fraction, i.award.family.color, Modifier.width(52.dp), height = 4.dp)
        }
    }
}

// MARK: - One award

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AwardSheet(i: AwardItem, shine: State<Float>?, onClose: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.surfaceRaised, tonalElevation = 0.dp) {
        AwardDetail(i, shine, onClose)
    }

@Composable
internal fun AwardDetail(i: AwardItem, shine: State<Float>?, onClose: () -> Unit) = Column(
    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 20.dp).navigationBarsPadding(),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Badge(i, 196.dp, shine)
    Naming(i, 26f)
    if (i.on != null) {
        RowLine()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Note(uiString(R.string.tuup_aw_won_on))
            Text("${dayAndMonth(i.on)} ${i.on.year}", style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1)
        }
    } else if (!i.secret) Step(if (i.award.target == 1) uiString(R.string.tuup_aw_once) else awardProgress(i), awardLeft(i).takeIf { i.award.target > 1 }.orEmpty(), i.fraction, i.award.family.color)
    if (!i.earned && i.left == 0) Note(uiString(R.string.tuup_aw_ready))
    Spacer(Modifier.height(2.dp))
    PrimaryPill(uiString(R.string.tuup_aw_close), onClose)
}

@Composable
private fun Naming(i: AwardItem, size: Float) {
    if (!i.secret) Row(verticalAlignment = Alignment.CenterVertically) {
        TierMark(i.award.tier)
        Spacer(Modifier.width(8.dp))
        Text(uiString(i.award.tier.label), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textSecondary, maxLines = 1)
    }
    Text(nameOf(i), style = NoopType.title1.copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp), color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
    Text(ruleOf(i), style = NoopType.body, color = Palette.textSecondary, textAlign = TextAlign.Center)
}

@Composable
private fun Step(left: String, right: String, fraction: Float, color: Color) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(left, style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, modifier = Modifier.weight(1f))
        if (right.isNotEmpty()) Note(right)
    }
    FillBar(fraction, color, height = 10.dp)
}

// MARK: - A new one

/** More than this at once are greeted together. */
private const val ONE_BY_ONE = 2

/**
 * Works the awards out in the background and greets a new one the next time Today is on screen with nothing
 * over it. [free] is false while something else asks for attention.
 */
@Composable
internal fun NewAwards(vm: AppViewModel, free: Boolean, onOpenAll: () -> Unit) {
    val days by vm.recentDays.collectAsStateWithLifecycle()
    val items by AwardsStore.items.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // Data arrives in bursts while the strap syncs, so it waits for a quiet moment.
    LaunchedEffect(days) {
        delay(4_000)
        AwardsStore.refresh(vm)
    }
    val read = items?.let { AwardsRead(it, TrainTab.on) }
    val fresh = read?.fresh.orEmpty()
    // What is on the page stays there while it fades out.
    var showing by remember { mutableStateOf<List<AwardItem>>(emptyList()) }
    val open = free && fresh.isNotEmpty()
    if (open) showing = if (fresh.size > ONE_BY_ONE) fresh else fresh.take(1)
    val fade = if (rememberReduceMotion()) 0 else 260
    AnimatedVisibility(open, enter = fadeIn(tween(fade)), exit = fadeOut(tween(fade))) {
        val r = read ?: return@AnimatedVisibility
        fun seen() { scope.launch { AwardsStore.mark(vm, showing, AwardSeen.SHOWN) } }
        if (showing.size == 1) NewAwardPage(showing[0], r, ::seen)
        else if (showing.isNotEmpty()) ManyAwardsPage(showing, r, ::seen) { seen(); onOpenAll() }
    }
}

@Composable
private fun Cover(onBack: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().background(Palette.surfaceBase).pointerInput(Unit) {}.systemBarsPadding().padding(horizontal = 24.dp).padding(top = 20.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, content = content,
    )
}

@Composable
internal fun NewAwardPage(i: AwardItem, read: AwardsRead, onKeep: () -> Unit) = Cover(onKeep) {
    val shine = rememberShine()
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(uiString(R.string.tuup_aw_new), style = NoopType.headline, color = Palette.textSecondary)
        Badge(i, 300.dp, shine, Modifier.padding(vertical = 6.dp))
        Naming(i, 32f)
        Spacer(Modifier.height(10.dp))
        val next = read.after(i.award)
        if (next != null) Step(uiString(R.string.tuup_aw_next, nameOf(next)), awardProgress(next), next.fraction, next.award.family.color)
        else Step(uiString(R.string.tuup_aw_collection), uiString(R.string.tuup_x_of_y, read.earned, read.items.size), read.earned.toFloat() / read.items.size, Palette.accent)
    }
    Spacer(Modifier.height(16.dp))
    PrimaryPill(uiString(R.string.tuup_aw_keep), onKeep, Modifier.height(54.dp))
}

/** The first opening after the awards arrive, or after a long time away. The finest three are in front. */
@Composable
internal fun ManyAwardsPage(items: List<AwardItem>, read: AwardsRead, onKeep: () -> Unit, onOpenAll: () -> Unit) = Cover(onKeep) {
    val shine = rememberShine()
    val best = remember(items) { items.sortedWith(compareByDescending<AwardItem> { it.award.tier }.thenByDescending { it.on }).take(3) }
    val first = items.size == read.earned
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Badge(best[0], 220.dp, shine)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) { best.drop(1).forEach { Badge(it, 126.dp, shine) } }
        Spacer(Modifier.height(6.dp))
        Text(
            uiString(if (first) R.string.tuup_aw_have else R.string.tuup_aw_many, items.size), style = NoopType.title1.copy(fontSize = 28.sp, lineHeight = 34.sp),
            color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
        )
        if (first) Text(uiString(R.string.tuup_aw_have_r), style = NoopType.body, color = Palette.textSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Step(uiString(R.string.tuup_aw_collection), uiString(R.string.tuup_x_of_y, read.earned, read.items.size), read.earned.toFloat() / read.items.size, Palette.accent)
    }
    Spacer(Modifier.height(16.dp))
    PrimaryPill(uiString(R.string.tuup_aw_see_all), onOpenAll, Modifier.height(54.dp))
    Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onKeep), contentAlignment = Alignment.Center) {
        Text(uiString(R.string.tuup_aw_keep), style = NoopType.headline, color = Palette.textSecondary)
    }
}
