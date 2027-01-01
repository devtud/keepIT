package org.hyperstarit.keepitapp.ui.notes

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.hyperstarit.keepitapp.BuildConfig
import org.hyperstarit.keepitapp.dev.Perf
import org.hyperstarit.keepitapp.ui.markdown.BODY_LINE_HEIGHT
import org.hyperstarit.keepitapp.ui.markdown.BodyLineHeightStyle
import org.hyperstarit.keepitapp.ui.markdown.HEADING_PREFIX
import org.hyperstarit.keepitapp.ui.markdown.LineMetrics
import org.hyperstarit.keepitapp.ui.markdown.MarkdownVisualTransformation
import org.hyperstarit.keepitapp.ui.markdown.headingScale
import org.hyperstarit.keepitapp.ui.markdown.isOnEmptyLineAbove
import org.hyperstarit.keepitapp.ui.theme.KeepItColors
import org.hyperstarit.keepitapp.ui.theme.LocalKeepItPalette
import org.hyperstarit.keepitapp.ui.theme.noteSp

/** From the field's edges to its text. */
private val INSET_X = 16.dp
private val INSET_Y = 8.dp

/** How long the cursor shows, and then doesn't. */
private const val CURSOR_BLINK_MS = 500L

/** What the phone's font takes above and below the baseline: it isn't the same on every phone. */
@Composable
internal fun rememberLineMetrics(fontSize: TextUnit): LineMetrics {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(measurer, density, fontSize) {
        // No line height given, so the line is as tall as the font.
        val line = measurer.measure("x", TextStyle(fontSize = fontSize))
        val size = with(density) { fontSize.toPx() }
        LineMetrics(ascent = line.firstBaseline / size, descent = (line.size.height - line.firstBaseline) / size)
    }
}

/**
 * A text note's body: the raw Markdown, styled in place ([MarkdownVisualTransformation]), with a gap
 * between paragraphs.
 *
 * The gap belongs to the line above it, and a field's own cursor and selection are as tall as their
 * lines, so they would fill it. This one draws both itself, as tall as the text.
 */
@Composable
internal fun BodyField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontSize = noteSp(14)
    val metrics = rememberLineMetrics(fontSize)
    val palette = LocalKeepItPalette.current
    val styling = remember(palette, metrics) { MarkdownVisualTransformation(palette, metrics) }
    val style = TextStyle(
        fontSize = fontSize,
        lineHeight = BODY_LINE_HEIGHT.em,
        lineHeightStyle = BodyLineHeightStyle,
        color = KeepItColors.Text,
    )
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val hasCursor = isFocused && LocalWindowInfo.current.isWindowFocused && value.selection.collapsed
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var blinkOn by remember { mutableStateOf(true) }
    // From the start at each key press, so that the cursor shows while typing.
    LaunchedEffect(hasCursor, value.text, value.selection) {
        blinkOn = true
        while (hasCursor) {
            delay(CURSOR_BLINK_MS)
            blinkOn = !blinkOn
        }
    }
    // For what runs outside composition: the state as it is then.
    val current by rememberUpdatedState(value)
    val focusedNow by rememberUpdatedState(isFocused)
    val change by rememberUpdatedState(onValueChange)

    // The keyboard takes its room from the page, and can open over the line that was tapped.
    val cursorInView = remember { BringIntoViewRequester() }
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(isFocused, density) {
        if (!isFocused) return@LaunchedEffect
        var before = keyboard.getBottom(density)
        snapshotFlow { keyboard.getBottom(density) }.collectLatest { height ->
            val isOpening = height > before
            before = height
            if (!isOpening) return@collectLatest
            withFrameNanos { } // the page has made room by then
            val text = layout ?: return@collectLatest
            val at = current.selection.max
            if (at > text.layoutInput.text.length) return@collectLatest
            val line = text.getCursorRect(at)
            val room = with(density) { 24.dp.toPx() }
            cursorInView.bringIntoView(Rect(line.left, line.top - room, line.left + 1f, line.bottom + room))
        }
    }
    val cursorColor = KeepItColors.AccentInk
    val selectionColors = LocalTextSelectionColors.current
    val noSelection = remember(selectionColors) {
        TextSelectionColors(handleColor = selectionColors.handleColor, backgroundColor = Color.Transparent)
    }

    CompositionLocalProvider(LocalTextSelectionColors provides noSelection) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = style,
            visualTransformation = styling,
            interactionSource = interactions,
            // Unspecified is how the field is told to draw none.
            cursorBrush = SolidColor(Color.Unspecified),
            minLines = 6,
            onTextLayout = { layout = it },
            decorationBox = { field ->
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = INSET_X, vertical = INSET_Y)) {
                    if (value.text.isEmpty()) Text("Take a note…", style = style.copy(color = KeepItColors.TextFaint))
                    Box(
                        propagateMinConstraints = true,
                        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(cursorInView).timeLayout().drawWithContent {
                            // The styling adds no characters, so positions in the two are the same. For
                            // a moment the layout can be that of the text before the last key press.
                            val text = layout?.takeIf { value.selection.max <= it.layoutInput.text.length }
                            val size = style.fontSize.toPx()
                            if (text != null && !value.selection.collapsed) {
                                val from = value.selection.min
                                // A selection that takes in a line break ends on that line, not the next.
                                val first = text.textExtent(value.text, from, size, metrics)
                                val last = text.textExtent(value.text, value.selection.max - 1, size, metrics)
                                clipRect(top = first.start, bottom = last.endInclusive) {
                                    drawPath(text.getPathForRange(from, value.selection.max), selectionColors.backgroundColor)
                                }
                            }
                            drawContent()
                            if (text != null && hasCursor && blinkOn) {
                                val extent = text.textExtent(value.text, value.selection.start, size, metrics)
                                val x = text.getCursorRect(value.selection.start).left
                                val width = 2.dp.toPx()
                                drawRect(
                                    color = cursorColor,
                                    topLeft = Offset(
                                        (x - width / 2).coerceIn(0f, (this.size.width - width).coerceAtLeast(0f)),
                                        extent.start,
                                    ),
                                    size = Size(width, extent.endInclusive - extent.start),
                                )
                            }
                        }
                            // A layer for the text alone: the cursor blinks without drawing it again.
                            .graphicsLayer()
                            .timeDrawing(),
                    ) {
                        field()
                    }
                }
            },
            modifier = modifier.pointerInput(Unit) {
                // On getting the focus the field scrolls to the cursor it has then, and only after that
                // takes the one of the tap: in a note just opened, that went to the start of it. So the
                // cursor goes to the finger first, before anyone can see it.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val text = layout
                    if (!focusedNow && text != null && text.layoutInput.text.length == current.text.length) {
                        val at = text.getOffsetForPosition(down.position - Offset(INSET_X.toPx(), INSET_Y.toPx()))
                        change(current.copy(selection = TextRange(at)))
                    }
                }
            }.onPreviewKeyEvent { event ->
                // From the empty line between two pieces of a long text, which the field takes for
                // the line below it, the keys would stay where they are or go one line too far.
                val at = value.selection.start
                val stuck = value.selection.collapsed && layout?.layoutInput?.text?.isOnEmptyLineAbove(at) == true
                val to = when (event.key) {
                    Key.DirectionUp -> at - 1
                    Key.DirectionDown -> at + 1
                    else -> null
                }
                if (!stuck || to == null || event.type != KeyEventType.KeyDown || event.isShiftPressed) {
                    false
                } else {
                    onValueChange(value.copy(selection = TextRange(to)))
                    true
                }
            },
        )
    }
}

/** Times the drawing of what it is on, in a test build. */
private fun Modifier.timeDrawing(): Modifier =
    if (!BuildConfig.DEV) this else drawWithContent { Perf.time("Editor: draw the text") { drawContent() } }

/** Times the laying out of what it is on, in a test build. */
private fun Modifier.timeLayout(): Modifier = if (!BuildConfig.DEV) this else layout { measurable, constraints ->
    val placeable = Perf.time("Editor: lay out the text") { measurable.measure(constraints) }
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * From the top to the bottom of what is on the line of [offset] in [text], without the room the line has
 * around it: what the font takes, [size] being the body's text size, and more in a heading.
 */
private fun TextLayoutResult.textExtent(
    text: String,
    offset: Int,
    size: Float,
    metrics: LineMetrics,
): ClosedFloatingPointRange<Float> {
    val line = getLineForOffset(offset) - if (layoutInput.text.isOnEmptyLineAbove(offset)) 1 else 0
    val baseline = getLineBaseline(line)
    val start = if (offset == 0) 0 else text.lastIndexOf('\n', offset - 1) + 1
    val level = text.substring(start, minOf(start + 7, text.length)).let { HEADING_PREFIX.find(it)?.value?.trim()?.length }
    val scaled = size * (level?.let(::headingScale) ?: 1f)
    val top = (baseline - scaled * metrics.ascent).coerceAtLeast(getLineTop(line))
    val bottom = (baseline + scaled * metrics.descent).coerceAtMost(getLineBottom(line))
    return top..maxOf(top, bottom)
}
