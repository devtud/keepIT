package org.hyperstarit.keepitapp.ui.notes

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.hyperstarit.keepitapp.ui.markdown.BodyLineHeightStyle
import org.hyperstarit.keepitapp.ui.markdown.MarkdownVisualTransformation
import org.hyperstarit.keepitapp.ui.theme.KeepItColors
import org.hyperstarit.keepitapp.ui.theme.noteSp

/** How long the cursor shows, and then doesn't. */
private const val CURSOR_BLINK_MS = 500L

/** How far below the baseline the cursor reaches, as a part of the text size: as far as a "g". */
private const val CURSOR_DESCENT_EM = 0.3f

/**
 * A text note's body: the raw Markdown, styled in place by [styling], with a gap between paragraphs.
 *
 * The gap belongs to the line above it, and the field's own cursor is as tall as its line, so it
 * would hang down into the gap. This one draws its own, as tall as the text.
 */
@Composable
internal fun BodyField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    styling: MarkdownVisualTransformation,
    modifier: Modifier = Modifier,
) {
    val style = TextStyle(
        fontSize = noteSp(14),
        lineHeight = noteSp(21),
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
    val cursorColor = KeepItColors.AccentInk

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
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (value.text.isEmpty()) Text("Take a note…", style = style.copy(color = KeepItColors.TextFaint))
                Box(
                    propagateMinConstraints = true,
                    modifier = Modifier.fillMaxWidth().drawWithContent {
                        drawContent()
                        val text = layout
                        val at = value.selection.start
                        if (hasCursor && blinkOn && text != null && at <= text.layoutInput.text.length) {
                            val line = text.getCursorRect(at)
                            val baseline = text.getLineBaseline(text.getLineForOffset(at))
                            val bottom = (baseline + style.fontSize.toPx() * CURSOR_DESCENT_EM).coerceAtMost(line.bottom)
                            val width = 2.dp.toPx()
                            drawRect(
                                color = cursorColor,
                                topLeft = Offset((line.left - width / 2).coerceIn(0f, (size.width - width).coerceAtLeast(0f)), line.top),
                                size = Size(width, bottom - line.top),
                            )
                        }
                    },
                ) {
                    field()
                }
            }
        },
        modifier = modifier,
    )
}
