package app.scanova.feature.tools.form

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.scanova.core.data.forms.FormArea
import app.scanova.core.data.forms.FormField
import app.scanova.core.data.forms.FormFieldKind
import app.scanova.core.data.forms.FormFields
import app.scanova.core.designsystem.component.PageZoom
import app.scanova.core.designsystem.component.pageZoomGestures
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R

/**
 * The form's pages, one at a time, with every field marked; swipe for the
 * next, pinch to zoom. A tap on or near a field starts filling it in, and the
 * page moves so that it can be read while typing.
 */
@Composable
internal fun FormPages(
    form: OpenForm,
    loadPage: suspend (index: Int, width: Int) -> Bitmap?,
    onField: (FormField) -> Unit,
    onCloseField: () -> Unit,
) {
    val count = form.aspectRatios.size
    val active = form.activeField
    val pagerState = rememberPagerState(initialPage = active?.page ?: 0) { count }
    LaunchedEffect(active?.page, active?.index) {
        if (active != null && pagerState.currentPage != active.page) pagerState.animateScrollToPage(active.page)
    }
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).clipToBounds()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Spacing.lg),
            pageSpacing = Spacing.lg,
            key = { it },
        ) { index ->
            FormPage(
                index = index,
                form = form,
                onScreen = pagerState.settledPage == index,
                loadPage = loadPage,
                onField = onField,
                onCloseField = onCloseField,
                bottomClearance = if (count > 1) IndicatorClearance else Spacing.lg,
            )
        }
        if (count > 1) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = Spacing.sm)
                    // Every page says itself which one it is.
                    .clearAndSetSemantics {},
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            ) {
                Text(
                    text = stringResource(R.string.feature_tools_form_page_short, pagerState.currentPage + 1, count),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                )
            }
        }
    }
}

@Composable
private fun FormPage(
    index: Int,
    form: OpenForm,
    onScreen: Boolean,
    loadPage: suspend (index: Int, width: Int) -> Bitmap?,
    onField: (FormField) -> Unit,
    onCloseField: () -> Unit,
    bottomClearance: Dp,
) {
    val zoom = remember { PageZoom() }
    val scope = rememberCoroutineScope()
    val fields = remember(form.fields, index) { form.fields.filter { it.page == index } }
    val active = form.activeField?.takeIf { it.page == index }
    val reach = with(LocalDensity.current) { TapReach.toPx() }

    // The gestures outlive a recomposition: they always see the fields as they are now.
    val onTap by rememberUpdatedState { position: Offset ->
        val spot = zoom.onPage(position)
        val scale = zoom.transform.scale
        val page = Size(zoom.page.width * scale, zoom.page.height * scale)
        val field = FormFields.at(fields, spot.x * page.width, spot.y * page.height, page.width, page.height, reach)
        if (field != null) onField(field) else onCloseField()
    }
    LaunchedEffect(onScreen) { if (!onScreen) zoom.reset() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = Spacing.lg, bottom = bottomClearance)
            // No double tap: two boxes ticked quickly one after the other would zoom instead.
            .pageZoomGestures(zoom, doubleTap = false) { onTap(it) },
        contentAlignment = Alignment.Center,
    ) {
        // No room is left between a keyboard and the bar above it.
        if (maxHeight < Spacing.xs || maxWidth < Spacing.xs) return@BoxWithConstraints
        val ratio = form.aspectRatios[index].coerceIn(MIN_RATIO, MAX_RATIO)
        val pageWidth = if (ratio >= maxWidth / maxHeight) maxWidth else maxHeight * ratio
        val density = LocalDensity.current
        with(density) {
            zoom.viewport = Size(maxWidth.toPx(), maxHeight.toPx())
            zoom.page = Size(pageWidth.toPx(), pageWidth.toPx() / ratio)
        }
        // Again when the keyboard has taken its room: the field must stay in sight.
        LaunchedEffect(active?.index, zoom.viewport) {
            if (active == null) return@LaunchedEffect
            val readable = with(density) { (if (active.isBox) ReadableBox else ReadableHeight).toPx() }
            val scale = zoomToRead(active.area, zoom.page, zoom.viewport, readable)
            val x = if (active.isBox) active.area.centerX else centerWithLabel(active.area, scale, zoom.page, zoom.viewport)
            zoom.zoomTo(x, active.area.centerY, scale, this)
        }
        LaunchedEffect(form.active == null) { if (form.active == null && zoom.isZoomed) zoom.showAll(scope) }

        // Sharp when zoomed in too, without loading another picture for it.
        val widthPx = with(density) { maxWidth.roundToPx() } * SHARPNESS
        var bitmap by remember { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(form.versions[index], widthPx) {
            // The page as it was stays until the new one is there.
            loadPage(index, widthPx)?.let { bitmap = it }
        }
        Box(
            modifier = Modifier
                .width(pageWidth)
                .aspectRatio(ratio)
                .graphicsLayer {
                    scaleX = zoom.transform.scale
                    scaleY = zoom.transform.scale
                    translationX = zoom.transform.offset.x
                    translationY = zoom.transform.offset.y
                }
                .shadow(PaperElevation, MaterialTheme.shapes.extraSmall)
                .background(Color.White),
        ) {
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = stringResource(R.string.feature_tools_form_page_description, index + 1, form.aspectRatios.size),
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            for (field in fields) {
                FieldMark(field, position = form.fields.indexOf(field) + 1, active = active != null && field.isSameAs(active), pageWidth, pageWidth / ratio) { onField(field) }
            }
        }
    }
}

/**
 * A field's tint on the paper, and the field itself for a screen reader. The fingers are the
 * page's business: fields are often smaller than a fingertip.
 */
@Composable
private fun FieldMark(field: FormField, position: Int, active: Boolean, pageWidth: Dp, pageHeight: Dp, onField: () -> Unit) {
    val name = field.label ?: stringResource(R.string.feature_tools_form_field_number, position)
    val content = when {
        field.kind == FormFieldKind.SIGNATURE -> stringResource(R.string.feature_tools_form_field_signature)
        field.kind == FormFieldKind.CHECK_BOX || field.kind == FormFieldKind.RADIO ->
            stringResource(if (field.checked) R.string.feature_tools_form_field_ticked else R.string.feature_tools_form_field_not_ticked)
        else -> field.value.ifEmpty { stringResource(R.string.feature_tools_form_field_empty) }
    }
    val area = field.area
    Box(
        modifier = Modifier
            .offset(pageWidth * area.left, pageHeight * area.top)
            .size(pageWidth * area.width, pageHeight * area.height)
            .drawBehind {
                drawRect(FieldColor.copy(alpha = if (active) ACTIVE_TINT else FIELD_TINT))
                if (active) {
                    // Around the field, not over the text in it.
                    val line = FieldOutline.toPx()
                    drawRect(
                        FieldColor,
                        topLeft = Offset(-line / 2, -line / 2),
                        size = Size(size.width + line, size.height + line),
                        style = Stroke(line),
                    )
                }
            }
            .semantics {
                contentDescription = name
                stateDescription = content
                selected = active
                role = field.semanticRole()
                onClick {
                    onField()
                    true
                }
            },
    )
}

private fun FormField.semanticRole() = when (kind) {
    FormFieldKind.CHECK_BOX -> Role.Checkbox
    FormFieldKind.RADIO -> Role.RadioButton
    FormFieldKind.DROP_DOWN, FormFieldKind.LIST -> Role.DropdownList
    FormFieldKind.TEXT, FormFieldKind.SIGNATURE -> Role.Button
}

/** How far to zoom in so that [area] is [readable] pixels high, as long as all of it still fits the screen's width. */
internal fun zoomToRead(area: FormArea, page: Size, viewport: Size, readable: Float): Float {
    val height = (area.height * page.height).coerceAtLeast(1f)
    val width = (area.width * page.width).coerceAtLeast(1f)
    return minOf(readable / height, viewport.width / width, MAX_FIELD_ZOOM).coerceAtLeast(1f)
}

/**
 * Where to centre a field to type in. What it is for usually stands to its left, so the field goes as
 * far to the right as the screen allows.
 */
internal fun centerWithLabel(area: FormArea, scale: Float, page: Size, viewport: Size): Float {
    val halfScreen = viewport.width / (page.width * scale).coerceAtLeast(1f) / 2
    return (area.right + EDGE_MARGIN - halfScreen).coerceAtMost(area.centerX)
}

private val FormField.isBox: Boolean get() = kind == FormFieldKind.CHECK_BOX || kind == FormFieldKind.RADIO

private const val MIN_RATIO = 0.2f
private const val MAX_RATIO = 5f
private const val SHARPNESS = 2
private const val MAX_FIELD_ZOOM = 3f

/** Left free to the right of a field, as a fraction of the page's width. */
private const val EDGE_MARGIN = 0.03f

/** The same in both schemes, because the paper is. */
private val FieldColor = Color(0xFF0A7D57)
private const val FIELD_TINT = 0.12f
private const val ACTIVE_TINT = 0.18f
private val FieldOutline = 1.5.dp
private val PaperElevation = 2.dp

/** How high a field is on the screen while it is filled in. */
private val ReadableHeight = 28.dp
private val ReadableBox = 20.dp

/** How far from a field a tap still means it. */
private val TapReach = 24.dp
private val IndicatorClearance = Spacing.xxl + Spacing.sm
