package io.github.sampathkosireddy.homemediaserver.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sampathkosireddy.homemediaserver.R
import kotlinx.coroutines.launch

/*
 * The focus-design kit's components (from the focus-design skill), trimmed to what HomeStream
 * uses. Changes from the kit: the raised button and the round add button use Ink.button (teal
 * with navy words) instead of the accent, ListRow can colour its subtitle, and TextLink can be
 * turned off.
 */

// ---------------------------------------------------------------- screens

/**
 * A tab's screen: the gradient header behind the top, an optional big white title on it, and a
 * scrolling column of cards that starts over the header and runs onto the page.
 */
@Composable
fun TabScreen(
    title: String? = null,
    headerHeight: Dp = 280.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Ink.page)) {
        HeaderBackdrop(height = headerHeight)
        // Scrolled content stops at the bottom of the status bar, so the title and cards never
        // run under the clock and icons; the header's colour stays behind them. Once scrolled,
        // it fades out over a short strip there instead of being cut off sharply.
        val scroll = rememberScrollState()
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .clipToBounds()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val fade = minOf(scroll.value.toFloat(), 28.dp.toPx())
                    if (fade > 0f) {
                        drawRect(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fade),
                            size = Size(size.width, fade),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                }
        ) {
            // At least a screen tall, so a weighted child can take the space below short content.
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 14.dp),
            ) {
                if (title != null) ScreenTitle(title)
                content()
                VSpace(28.dp)
            }
        }
    }
}

/** The big white title on the header. */
@Composable
fun ScreenTitle(text: String) {
    Text(
        text, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 70.dp, bottom = 22.dp, start = 4.dp),
    )
}

/** The gradient behind the top of each tab, ending in a wide downward curve. */
@Composable
fun HeaderBackdrop(modifier: Modifier = Modifier, height: Dp = 300.dp) {
    val top = Ink.headerTop
    val bottom = Ink.headerBottom
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                val curve = 46.dp.toPx()
                val path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, size.height - curve)
                    quadraticTo(size.width / 2, size.height + curve, 0f, size.height - curve)
                    close()
                }
                drawPath(path, Brush.verticalGradient(listOf(top, bottom)))
            },
    )
}

/** A round translucent button on the header. */
@Composable
fun HeaderButton(icon: Painter, description: String?, onClick: () -> Unit) {
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = Color.White, modifier = Modifier.size(30.dp)) }
}

/** Bottom navigation: icon over label, accent when selected, no indicator and no ripple. */
data class BarItem(val label: String, val icon: Painter)

@Composable
fun BottomBar(items: List<BarItem>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Ink.page)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 10.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        items.forEachIndexed { i, item ->
            val color = if (i == selected) Ink.accent else Ink.faint
            Column(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                    ) { onSelect(i) }
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(item.icon, null, tint = color, modifier = Modifier.size(28.dp))
                Text(item.label, color = color, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- cards and rows

/** A soft rounded card with a hairline border. Cards hold everything below the header. */
@Composable
fun AppCard(modifier: Modifier = Modifier, padding: Dp = 20.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Ink.card)
            .border(BorderStroke(1.dp, Ink.cardBorder), RoundedCornerShape(28.dp))
            .padding(padding),
        content = content,
    )
}

/** A card's heading with an optional muted status line under it. */
@Composable
fun CardTitle(title: String, subtitle: String? = null, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 22.sp, color = Ink.text, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                VSpace(4.dp)
                Text(subtitle, fontSize = 17.sp, color = Ink.muted)
            }
        }
        trailing?.invoke(this)
    }
}

/** A plain row inside a card: leading thing, title over a muted line, trailing thing. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = Ink.muted,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); HSpace(14.dp) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, fontSize = 16.sp, color = subtitleColor, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke(this)
    }
}

/** A grey circle holding an emoji or small icon, at the start of rows. */
@Composable
fun IconCircle(size: Dp = 56.dp, content: @Composable () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(Ink.chip), contentAlignment = Alignment.Center) { content() }
}

@Composable
fun EmojiCircle(emoji: String, size: Dp = 56.dp) = IconCircle(size) { Text(emoji, fontSize = (size.value / 2).sp) }

/** A "›" drawn in code, so rows need no icon file. */
@Composable
fun Chevron(color: Color = Ink.muted, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val stroke = w * 0.12f
        drawLine(color, Offset(w * 0.38f, w * 0.2f), Offset(w * 0.68f, w * 0.5f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.68f, w * 0.5f), Offset(w * 0.38f, w * 0.8f), stroke, StrokeCap.Round)
    }
}

/**
 * A checklist line (setup steps, permissions): a status dot, title and detail, and an action
 * link until it's done. [done] null means "can't tell".
 */
@Composable
fun ChecklistRow(title: String, detail: String, done: Boolean?, required: Boolean = false, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(
                when (done) {
                    true -> Ink.good
                    false -> if (required) Ink.danger else Ink.chip
                    null -> Ink.chip
                },
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                when { done == true -> "✓"; required -> "!"; else -> "•" },
                color = if (done == true || required) Color.White else Ink.muted, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            )
        }
        HSpace(12.dp)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, color = Ink.text)
            Text(detail, fontSize = 16.sp, color = Ink.muted, lineHeight = 21.sp)
        }
        if (done != true) { HSpace(8.dp); TextLink(action, onClick = onAction) }
    }
}

// ---------------------------------------------------------------- buttons and controls

/**
 * The chunky pill button: an edge under it that it sinks into when pressed. One per card, full
 * width, at the bottom.
 */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Ink.button,
    textColor: Color = Ink.onButton,
    raised: Boolean = true,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill = if (enabled) color else Ink.chip
    val edge = if (!enabled) Ink.cardBorder else if (color == Ink.button) Ink.buttonEdge else Ink.cardBorder
    Box(modifier.fillMaxWidth().height(if (raised) 64.dp else 58.dp)) {
        if (raised) Box(Modifier.fillMaxWidth().height(58.dp).offset(y = 6.dp).clip(CircleShape).background(edge))
        Row(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .offset { IntOffset(0, if (pressed && raised) 4.dp.roundToPx() else 0) }
                .clip(CircleShape)
                .background(fill)
                .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, color = if (enabled) textColor else Ink.faint, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The round + at the end of a card's title row: the card's one way to add. */
@Composable
fun AddButton(description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Ink.button).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(R.drawable.ic_add), description, tint = Ink.onButton, modifier = Modifier.size(24.dp)) }
}

/** A text button: accent by default, danger red for a destructive second step. */
@Composable
fun TextLink(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Ink.accent,
    fontSize: TextUnit = 18.sp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Text(
        text, color = if (enabled) color else Ink.faint, fontSize = fontSize, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/**
 * Confirming in place instead of a dialog: the question, a big button that keeps things as they
 * are, and a red link that goes ahead.
 */
@Composable
fun ColumnScope.InlineConfirm(question: String, keep: String, confirm: String, onKeep: () -> Unit, onConfirm: () -> Unit) {
    Text(question, color = Ink.text, fontSize = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    VSpace(12.dp)
    PrimaryButton(keep, onClick = onKeep)
    VSpace(6.dp)
    TextLink(confirm, color = Ink.danger, modifier = Modifier.align(Alignment.CenterHorizontally), onClick = onConfirm)
}

/** A grey track with a white (or raised dark) pill on the chosen option. */
@Composable
fun Segmented(options: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp).alpha(if (enabled) 1f else 0.45f).clip(CircleShape).background(Ink.chip).padding(4.dp)) {
        options.forEachIndexed { i, label ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (i == selected) Ink.surface else Color.Transparent)
                    .clickable(enabled = enabled, role = Role.RadioButton) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) { Text(label, fontSize = 17.sp, color = if (i == selected) Ink.text else Ink.faint, maxLines = 1, softWrap = false) }
        }
    }
}

@Composable
fun AppSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Switch(
        checked = checked, onCheckedChange = onChange, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = Ink.accent, uncheckedTrackColor = Ink.chip,
            uncheckedBorderColor = Ink.cardBorder, uncheckedThumbColor = Ink.faint,
        ),
    )
}

/** A pill badge on the header. Not named Badge: material3 has one. */
@Composable
fun PillBadge(background: Color, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.height(54.dp).clip(CircleShape).background(background).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** A muted grey pill of text ("4 folders ready"). */
@Composable
fun InfoPill(text: String) {
    Text(text, color = Ink.muted, fontSize = 17.sp, modifier = Modifier.clip(CircleShape).background(Ink.chip).padding(horizontal = 20.dp, vertical = 9.dp))
}

// ---------------------------------------------------------------- sheets

/**
 * Every edit happens in a bottom sheet: page-coloured, big top corners, drag handle, fully
 * expanded. full = nearly full height, for long content. The content gets close(), which slides
 * the sheet down and then calls onDismiss: use it after Save so the sheet doesn't just vanish.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(
    onDismiss: () -> Unit,
    full: Boolean = false,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismiss)
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { latestDismiss() } }
    // Never higher than just under the status bar, with only the navigation bar's inset. Material adds the status
    // bar's height as padding once a sheet reaches it, which pushes it back down, and the sheet wobbles nonstop.
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(top = top),
        sheetState = state,
        containerColor = Ink.page,
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
        contentWindowInsets = { WindowInsets.navigationBars },
    ) {
        // The sheet is a window of its own, which Compose draws at the phone's density: put the app's scale back.
        AppScale {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (full) Modifier.fillMaxHeight() else Modifier)
                    .imePadding()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 22.dp),
            ) { content(close) }
        }
    }
}

/** A sheet's title. */
@Composable
fun SheetTitle(text: String) {
    Text(
        text, fontSize = 26.sp, fontWeight = FontWeight.Medium, color = Ink.text,
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
    )
}

// ---------------------------------------------------------------- spacing

@Composable
fun VSpace(dp: Dp) = Spacer(Modifier.height(dp))

@Composable
fun HSpace(dp: Dp) = Spacer(Modifier.width(dp))
