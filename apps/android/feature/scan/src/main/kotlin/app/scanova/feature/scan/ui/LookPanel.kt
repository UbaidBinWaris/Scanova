package app.scanova.feature.scan.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.theme.Motion
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.core.designsystem.theme.isLargeText
import app.scanova.feature.scan.R
import app.scanova.feature.scan.filter.FilterCatalogue
import app.scanova.feature.scan.filter.PageFilter
import app.scanova.feature.scan.filter.ServerCleanup
import app.scanova.feature.scan.render.PageLook
import kotlin.math.roundToInt

/** What the look panel shows: the filter row or the adjustment sliders. */
internal enum class LookMode { FILTERS, ADJUST }

/**
 * Everything about a page's look, for the review and the editor: the row of live
 * filter previews, and behind "Adjust" the strength / brightness / contrast sliders
 * in its place.
 *
 * Slider moves call [onLookChange] continuously (the page view composes them
 * live); [onLookChangeFinished] is called when the finger lifts, which is when
 * the page is rendered again.
 *
 * [cleanupAvailable]: this account can clean pages on its server, so the
 * filter row offers Server clean-up ([ServerCleanup.isOffered]).
 */
@Composable
internal fun LookPanel(
    look: PageLook,
    thumbnails: Map<String, Bitmap>,
    mode: LookMode,
    enabled: Boolean,
    cleanupAvailable: Boolean,
    onModeChange: (LookMode) -> Unit,
    onFilterSelected: (String) -> Unit,
    onLookChange: (PageLook) -> Unit,
    onLookChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = mode,
        transitionSpec = { fadeIn(Motion.enter()) togetherWith fadeOut(Motion.exit()) },
        modifier = modifier.fillMaxWidth(),
        label = "lookMode",
    ) { shown ->
        Column {
            when (shown) {
                LookMode.FILTERS -> {
                    FilterStrip(
                        selectedId = look.filterId,
                        thumbnails = thumbnails,
                        enabled = enabled,
                        cleanupAvailable = cleanupAvailable,
                        onSelect = onFilterSelected,
                        modifier = Modifier.padding(top = Spacing.sm),
                    )
                    QuietButton(
                        text = stringResource(R.string.feature_scan_look_adjust),
                        onClick = { onModeChange(LookMode.ADJUST) },
                        enabled = enabled,
                        modifier = Modifier.padding(horizontal = Spacing.sm),
                    )
                }
                LookMode.ADJUST -> {
                    AdjustSliders(
                        look = look,
                        enabled = enabled,
                        onChange = onLookChange,
                        onChangeFinished = onLookChangeFinished,
                        modifier = Modifier.padding(horizontal = Spacing.lg),
                    )
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.sm), horizontalArrangement = Arrangement.SpaceBetween) {
                        QuietButton(text = stringResource(R.string.feature_scan_look_back), onClick = { onModeChange(LookMode.FILTERS) })
                        if (look.hasAdjustments) {
                            QuietButton(
                                text = stringResource(R.string.feature_scan_adjust_reset),
                                onClick = {
                                    onLookChange(look.withoutAdjustments())
                                    onLookChangeFinished()
                                },
                                enabled = enabled,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Every filter offered as a small live preview of the page itself. The chosen
 * one is framed and marked. Server clean-up is offered while [cleanupAvailable],
 * or when it is the page's filter already.
 */
@Composable
internal fun FilterStrip(
    selectedId: String,
    thumbnails: Map<String, Bitmap>,
    enabled: Boolean,
    cleanupAvailable: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val filters = remember(cleanupAvailable, selectedId) { ServerCleanup.offeredFilters(cleanupAvailable, selectedId) }
    val listState = rememberLazyListState()
    // A page with a filter that sits off-screen (another page selected, say) brings it into view.
    LaunchedEffect(selectedId) {
        val index = filters.indexOfFirst { it.id == selectedId }
        if (index >= 0 && !listState.isFullyVisible(index)) listState.animateScrollToItem((index - 1).coerceAtLeast(0))
    }
    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        contentPadding = PaddingValues(horizontal = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        items(filters, key = { it.id }) { filter ->
            FilterItem(
                filter = filter,
                thumbnail = thumbnails[filter.id],
                selected = filter.id == selectedId,
                enabled = enabled,
                onClick = { onSelect(filter.id) },
            )
        }
    }
}

@Composable
private fun FilterItem(filter: PageFilter, thumbnail: Bitmap?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val image = remember(thumbnail) { thumbnail?.asImageBitmap() }
    val label = stringResource(filter.label)
    val accent = MaterialTheme.colorScheme.primary
    val border by animateColorAsState(if (selected) accent else Color.Transparent, Motion.quick(), label = "filterBorder")
    val scale by animateFloatAsState(if (selected) 1f else UNSELECTED_SCALE, Motion.bouncy(), label = "filterScale")
    val badge by animateFloatAsState(if (selected) 1f else 0f, Motion.quick(), label = "filterBadge")
    val textColor by animateColorAsState(
        if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        Motion.quick(),
        label = "filterText",
    )
    val shape = MaterialTheme.shapes.small
    Column(
        modifier = Modifier
            .width(ITEM_WIDTH * LocalDensity.current.fontScale.coerceIn(1f, LABEL_MAX_GROWTH))
            .clip(MaterialTheme.shapes.medium)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Box(
            modifier = Modifier
                .size(THUMB_WIDTH, THUMB_HEIGHT)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(SELECTED_BORDER, border, shape),
        ) {
            if (image != null) {
                Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(Spacing.xs)
                    .size(BADGE_SIZE)
                    .graphicsLayer {
                        alpha = badge
                        scaleX = badge
                        scaleY = badge
                    }
                    .background(accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(BADGE_ICON))
            }
        }
        // Longer names (e.g. "Server clean-up") wrap rather than lose words; two lines still fit the panel's height.
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) textColor else textColor.copy(alpha = DISABLED_ALPHA),
            maxLines = LABEL_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { },
        )
    }
}

/** Filter strength, brightness and contrast, with their values in words a screen reader can say. */
@Composable
internal fun AdjustSliders(
    look: PageLook,
    enabled: Boolean,
    onChange: (PageLook) -> Unit,
    onChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasFilter = look.filterId != FilterCatalogue.original.id
    Column(modifier = modifier.fillMaxWidth()) {
        AdjustRow(
            label = stringResource(R.string.feature_scan_adjust_strength),
            value = look.strength,
            range = 0f..1f,
            valueText = stringResource(R.string.feature_scan_percent, (look.strength * 100).roundToInt()),
            enabled = enabled && hasFilter,
            onChange = { onChange(look.copy(strength = it)) },
            onChangeFinished = onChangeFinished,
        )
        AdjustRow(
            label = stringResource(R.string.feature_scan_adjust_brightness),
            value = look.brightness,
            range = -1f..1f,
            valueText = stringResource(R.string.feature_scan_signed_number, (look.brightness * 100).roundToInt()),
            enabled = enabled,
            onChange = { onChange(look.copy(brightness = it)) },
            onChangeFinished = onChangeFinished,
        )
        AdjustRow(
            label = stringResource(R.string.feature_scan_adjust_contrast),
            value = look.contrast,
            range = -1f..1f,
            valueText = stringResource(R.string.feature_scan_signed_number, (look.contrast * 100).roundToInt()),
            enabled = enabled,
            onChange = { onChange(look.copy(contrast = it)) },
            onChangeFinished = onChangeFinished,
        )
    }
}

@Composable
private fun AdjustRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
) {
    val name: @Composable (Modifier) -> Unit = {
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, modifier = it)
    }
    val slider: @Composable (Modifier) -> Unit = {
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled,
            onValueChangeFinished = onChangeFinished,
            modifier = it.semantics {
                contentDescription = label
                stateDescription = valueText
            },
        )
    }
    val amount: @Composable (Modifier) -> Unit = {
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = it.clearAndSetSemantics { },
        )
    }
    if (isLargeText()) {
        // Large letters need the whole width; the slider goes below them.
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                name(Modifier.weight(1f))
                amount(Modifier)
            }
            slider(Modifier.fillMaxWidth())
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            name(Modifier.width(LABEL_WIDTH))
            slider(Modifier.weight(1f))
            amount(Modifier.width(VALUE_WIDTH))
        }
    }
}

internal fun LazyListState.isFullyVisible(index: Int): Boolean = layoutInfo.visibleItemsInfo.any { item ->
    item.index == index &&
        item.offset >= layoutInfo.viewportStartOffset &&
        item.offset + item.size <= layoutInfo.viewportEndOffset
}

private val ITEM_WIDTH = 76.dp
private val THUMB_WIDTH = 64.dp
private val THUMB_HEIGHT = 80.dp
private val SELECTED_BORDER = 2.dp
private val BADGE_SIZE = 18.dp
private val BADGE_ICON = 12.dp
private val LABEL_WIDTH = 88.dp
private val VALUE_WIDTH = 44.dp
private const val UNSELECTED_SCALE = 0.94f
private const val DISABLED_ALPHA = 0.38f
private const val LABEL_MAX_LINES = 2

/** With larger text the names get wider than the pictures, up to this. */
private const val LABEL_MAX_GROWTH = 1.75f
