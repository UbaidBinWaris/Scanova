package app.scanova.feature.scan.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.scanova.core.data.model.MarkupStroke
import app.scanova.core.data.model.MarkupTool
import app.scanova.core.data.model.PagePoint
import app.scanova.core.data.signature.Signature
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.scan.R
import app.scanova.feature.scan.ui.drawMarkup

/**
 * The signature or text being placed, on the page: drag it anywhere with one
 * finger, pinch or drag its corner to resize. Fills the page it lies on.
 */
@Composable
internal fun PlacingOverlay(
    placing: Placing,
    onMove: (dx: Float, dy: Float) -> Unit,
    onScale: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val pageWidth = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val pageHeight = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val aspect = pageWidth / pageHeight
        val current by rememberUpdatedState(placing)
        val move by rememberUpdatedState(onMove)
        val scale by rememberUpdatedState(onScale)
        val frame = MaterialTheme.colorScheme.primary
        val description = stringResource(
            if (placing.content is PlacedContent.Signed) R.string.feature_scan_place_signature_description else R.string.feature_scan_place_text_description,
        )
        val actions = listOf(
            stringResource(R.string.feature_scan_place_move_up) to { move(0f, -STEP) },
            stringResource(R.string.feature_scan_place_move_down) to { move(0f, STEP) },
            stringResource(R.string.feature_scan_place_move_left) to { move(-STEP, 0f) },
            stringResource(R.string.feature_scan_place_move_right) to { move(STEP, 0f) },
            stringResource(R.string.feature_scan_place_larger) to { scale(LARGER) },
            stringResource(R.string.feature_scan_place_smaller) to { scale(1f / LARGER) },
        )
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = description
                    customActions = actions.map { (label, action) ->
                        CustomAccessibilityAction(label) {
                            action()
                            true
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom != 1f) scale(zoom)
                        if (pan != Offset.Zero) move(pan.x / size.width, pan.y / size.height)
                    }
                },
        ) {
            drawMarkup(placing.toMarkup(aspect))
            val padding = FRAME_PADDING.toPx()
            drawRect(
                color = frame,
                topLeft = Offset(placing.left * size.width - padding, placing.top * size.height - padding),
                size = Size(placing.width * size.width + 2 * padding, placing.height(aspect) * size.height + 2 * padding),
                style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
            )
        }
        val handleX = with(density) { ((placing.left + placing.width) * pageWidth).toDp() + FRAME_PADDING - MinTouchTarget / 2 }
        val handleY = with(density) { ((placing.top + placing.height(aspect)) * pageHeight).toDp() + FRAME_PADDING - MinTouchTarget / 2 }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset(handleX, handleY)
                .size(MinTouchTarget)
                .pointerInput(pageWidth) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        // The box grows around its middle: the corner follows the finger at half the width each way.
                        val width = current.width * pageWidth
                        scale(((width + drag.x + drag.y) / width).coerceIn(MIN_STEP_SCALE, MAX_STEP_SCALE))
                    }
                },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(HANDLE_SIZE)
                    .background(frame, CircleShape),
            ) {
                Icon(
                    Icons.Rounded.OpenInFull,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/** Below the page while something is being placed: its colour, changing it, and placing it for good. */
@Composable
internal fun PlacingBar(
    placing: Placing,
    onColor: (Long) -> Unit,
    onChange: () -> Unit,
    onCancel: () -> Unit,
    onPlace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val signed = placing.content is PlacedContent.Signed
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = Modifier.weight(1f).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                MarkupPalette.colors(MarkupTool.PEN).forEachIndexed { index, color ->
                    ColorSwatch(
                        color = Color(color.toInt()),
                        name = stringResource(MarkupPalette.colorNames(MarkupTool.PEN)[index]),
                        selected = placing.color == color,
                        enabled = true,
                        onClick = { onColor(color) },
                    )
                }
            }
            QuietButton(
                text = stringResource(if (signed) R.string.feature_scan_place_new_signature else R.string.feature_scan_place_edit_text),
                onClick = onChange,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            SecondaryButton(
                text = stringResource(R.string.feature_scan_place_cancel),
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            PrimaryButton(
                text = stringResource(if (signed) R.string.feature_scan_place_signature else R.string.feature_scan_place_text),
                onClick = onPlace,
                icon = Icons.Rounded.Check,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** Drag a rectangle over what should be hidden. */
@Composable
internal fun BlackoutInput(onCovered: (PagePoint, PagePoint) -> Unit, modifier: Modifier = Modifier) {
    var from by remember { mutableStateOf<PagePoint?>(null) }
    var to by remember { mutableStateOf<PagePoint?>(null) }
    val covered by rememberUpdatedState(onCovered)
    val description = stringResource(R.string.feature_scan_blackout_area_description)
    Canvas(
        modifier = modifier
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        from = pagePoint(start, size)
                        to = from
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        to = pagePoint(change.position, size)
                    },
                    onDragEnd = {
                        val first = from
                        val last = to
                        if (first != null && last != null) covered(first, last)
                        from = null
                        to = null
                    },
                    onDragCancel = {
                        from = null
                        to = null
                    },
                )
            },
    ) {
        val first = from
        val last = to
        if (first != null && last != null) {
            drawMarkup(listOf(MarkupStroke(MarkupTool.BLACKOUT, MarkupPalette.BLACKOUT, 0f, listOf(first, last))))
        }
    }
}

/** White paper to sign on, and whether to keep the signature for next time. */
@Composable
internal fun SignaturePadDialog(keepInitially: Boolean, onUse: (Signature, keep: Boolean) -> Unit, onDismiss: () -> Unit) {
    val strokes = remember { mutableStateListOf<List<PagePoint>>() }
    val current = remember { mutableStateListOf<PagePoint>() }
    var keep by rememberSaveable { mutableStateOf(keepInitially) }
    val padDescription = stringResource(R.string.feature_scan_signature_pad_description)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .padding(Spacing.lg)
                .widthIn(max = MAX_PAD_WIDTH),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.feature_scan_signature_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    QuietButton(
                        text = stringResource(R.string.feature_scan_signature_clear),
                        onClick = { strokes.clear() },
                        enabled = strokes.isNotEmpty(),
                    )
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(PAD_ASPECT)
                        .clip(MaterialTheme.shapes.medium)
                        // Paper stays white in dark mode, as on the page.
                        .background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                        .semantics { contentDescription = padDescription }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    current.clear()
                                    current += PagePoint(start.x / size.width, start.y / size.height)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    // Fingers are sampled more often than they are drawn: keep every sample, for a smooth line.
                                    change.historical.forEach { current += PagePoint(it.position.x / size.width, it.position.y / size.height) }
                                    current += PagePoint(change.position.x / size.width, change.position.y / size.height)
                                },
                                onDragEnd = {
                                    strokes += current.toList()
                                    current.clear()
                                },
                                onDragCancel = { current.clear() },
                            )
                        },
                ) {
                    val line = size.height * 0.76f
                    drawLine(
                        color = Color(PAD_LINE),
                        start = Offset(size.width * 0.08f, line),
                        end = Offset(size.width * 0.92f, line),
                        strokeWidth = 1.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    val ink = MarkupPalette.colors(MarkupTool.PEN).first()
                    val drawn = if (current.isEmpty()) strokes else strokes + listOf(current.toList())
                    drawMarkup(drawn.map { MarkupStroke(MarkupTool.PEN, ink, PAD_INK, it) })
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = keep, role = Role.Switch, onValueChange = { keep = it })
                        .heightIn(min = MinTouchTarget),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.feature_scan_signature_keep), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.feature_scan_signature_keep_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = keep, onCheckedChange = null)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Spacer(Modifier.weight(1f))
                    QuietButton(text = stringResource(R.string.feature_scan_place_cancel), onClick = onDismiss)
                    PrimaryButton(
                        text = stringResource(R.string.feature_scan_signature_use),
                        enabled = strokes.isNotEmpty(),
                        onClick = {
                            // Back to equal units each way before it is trimmed.
                            val shape = strokes.map { stroke -> stroke.map { PagePoint(it.x * PAD_ASPECT, it.y) } }
                            Signature.fromStrokes(shape)?.let { onUse(it, keep) }
                        },
                    )
                }
            }
        }
    }
}

/** Asks for the text to put on the page. */
@Composable
internal fun WriteTextDialog(initial: String, onText: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feature_scan_text_title)) },
        text = {
            ScanovaTextField(
                value = text,
                onValueChange = { text = it.take(MAX_TEXT_LENGTH) },
                label = stringResource(R.string.feature_scan_text_label),
                singleLine = false,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_scan_text_use),
                onClick = { onText(text) },
                enabled = text.isNotBlank(),
            )
        },
        dismissButton = { QuietButton(text = stringResource(R.string.feature_scan_place_cancel), onClick = onDismiss) },
    )
}

/** One accessibility step, as a share of the page. */
private const val STEP = 0.05f
private const val LARGER = 1.2f
private const val MIN_STEP_SCALE = 0.7f
private const val MAX_STEP_SCALE = 1.4f
private const val MAX_TEXT_LENGTH = 300
private const val PAD_ASPECT = 2f

/** Pen width on the pad, as a share of its width. */
private const val PAD_INK = 0.009f
private const val PAD_LINE = 0xFFB8BCC4
private val FRAME_PADDING = 6.dp
private val HANDLE_SIZE = 26.dp
private val MAX_PAD_WIDTH = 560.dp
