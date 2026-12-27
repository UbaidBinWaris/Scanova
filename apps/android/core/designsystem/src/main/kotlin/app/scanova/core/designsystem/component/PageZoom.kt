package app.scanova.core.designsystem.component

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.toSize
import app.scanova.core.designsystem.theme.Motion
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Where a zoomed page is: [scale] times its normal size, its centre moved by
 * [offset] from the centre of the screen area. All positions are measured from
 * that centre, in pixels.
 */
data class PageTransform(val scale: Float = 1f, val offset: Offset = Offset.Zero) {

    val isZoomed: Boolean get() = scale > ZOOMED_FROM

    /** Zooms by [factor] so that the spot under [focus] stays under it, and moves by [pan]. */
    fun transformedBy(factor: Float, focus: Offset, pan: Offset, page: Size, viewport: Size): PageTransform {
        val newScale = (scale * factor).coerceIn(1f, MAX_ZOOM)
        val applied = newScale / scale
        return PageTransform(newScale, focus - (focus - offset) * applied + pan).within(page, viewport)
    }

    fun movedTo(target: Offset, page: Size, viewport: Size): PageTransform = copy(offset = target).within(page, viewport)

    /** Brings a spot of the page, given as fractions of its size, as near to the middle as the edges allow. */
    fun centeredOn(x: Float, y: Float, page: Size, viewport: Size): PageTransform =
        movedTo(Offset((0.5f - x) * page.width, (0.5f - y) * page.height) * scale, page, viewport)

    /** Whether the page can still move sideways when the finger moves by [dx]; if not, the swipe turns the page. */
    fun canMoveSideways(dx: Float, page: Size, viewport: Size): Boolean {
        val limit = limit(page.width, viewport.width)
        return if (dx > 0) offset.x < limit - EDGE_TOLERANCE else offset.x > -limit + EDGE_TOLERANCE
    }

    /** Never leaves a gap at an edge the page could cover; a page smaller than the area stays centred. */
    private fun within(page: Size, viewport: Size): PageTransform {
        val x = limit(page.width, viewport.width)
        val y = limit(page.height, viewport.height)
        return copy(offset = Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y)))
    }

    private fun limit(page: Float, viewport: Float): Float = ((page * scale - viewport) / 2f).coerceAtLeast(0f)

    companion object {
        const val MAX_ZOOM = 6f
        const val DOUBLE_TAP_ZOOM = 2.5f

        /** Below this a pinch that was let go early counts as "not zoomed". */
        private const val ZOOMED_FROM = 1.02f
        private const val EDGE_TOLERANCE = 1f
    }
}

/** The zoom of one page on screen, and the gestures that change it. */
@Stable
class PageZoom {
    var transform by mutableStateOf(PageTransform())
        private set

    /** The size of the page at normal zoom, and of the area it is shown in. */
    var page: Size = Size.Zero
    var viewport: Size = Size.Zero

    private var motion: Job? = null

    val isZoomed: Boolean get() = transform.isZoomed

    fun stop() {
        motion?.cancel()
    }

    fun change(factor: Float, focus: Offset, pan: Offset) {
        transform = transform.transformedBy(factor, focus, pan, page, viewport)
    }

    /** Zooms in on [focus], or back out when already zoomed in. */
    fun toggle(focus: Offset, scope: CoroutineScope) {
        val target = if (isZoomed) {
            PageTransform()
        } else {
            PageTransform().transformedBy(PageTransform.DOUBLE_TAP_ZOOM, focus, Offset.Zero, page, viewport)
        }
        animateTo(target, scope)
    }

    /** While zoomed in: moves to a spot of the page, given as fractions of its size. */
    fun show(x: Float, y: Float, scope: CoroutineScope) {
        if (isZoomed) animateTo(transform.centeredOn(x, y, page, viewport), scope)
    }

    /** Moves to a spot of the page, given as fractions of its size, zoomed in to at least [scale]. */
    fun zoomTo(x: Float, y: Float, scale: Float, scope: CoroutineScope) {
        val wanted = transform.scale.coerceAtLeast(scale).coerceAtMost(PageTransform.MAX_ZOOM)
        animateTo(PageTransform(wanted).centeredOn(x, y, page, viewport), scope)
    }

    /** Back to the whole page. */
    fun showAll(scope: CoroutineScope) = animateTo(PageTransform(), scope)

    /** Where on the page (fractions of its size; outside 0..1 beside it) a position measured from the area's centre is. */
    fun onPage(position: Offset): Offset {
        val moved = (position - transform.offset) / transform.scale
        return Offset(moved.x / page.width + 0.5f, moved.y / page.height + 0.5f)
    }

    fun reset() {
        stop()
        transform = PageTransform()
    }

    private fun animateTo(target: PageTransform, scope: CoroutineScope) {
        stop()
        val start = transform
        motion = scope.launch {
            animate(0f, 1f, animationSpec = Motion.enter()) { progress, _ ->
                transform = PageTransform(
                    scale = start.scale + (target.scale - start.scale) * progress,
                    offset = start.offset + (target.offset - start.offset) * progress,
                )
            }
        }
    }

    /** Lets the page glide on after a drag, until it slows down or reaches its edge. */
    fun glide(velocity: Offset, scope: CoroutineScope) {
        stop()
        motion = scope.launch {
            AnimationState(Offset.VectorConverter, transform.offset, velocity).animateDecay(exponentialDecay(GLIDE_FRICTION)) {
                val moved = transform.movedTo(value, page, viewport)
                // Pressed against the edge: nothing more to see in that direction.
                if (moved == transform && value != moved.offset) cancelAnimation() else transform = moved
            }
        }
    }

    private companion object {
        const val GLIDE_FRICTION = 2f
    }
}

/**
 * Pinch to zoom, drag to move around, double tap to zoom in and out, and
 * [onTap] for a single tap, told where, measured from the area's centre.
 * Without [doubleTap] a tap counts at once instead of after a short wait for
 * a second one. At normal zoom a one-finger drag is left alone, so
 * the pager turns the page; so it does when a drag starts at the page's edge.
 */
fun Modifier.pageZoomGestures(zoom: PageZoom, doubleTap: Boolean = true, onTap: (position: Offset) -> Unit): Modifier = this
    .pointerInput(zoom, doubleTap) {
        coroutineScope {
            val scope = this
            val toggle = { position: Offset -> zoom.toggle(position - size.toSize().center, scope) }
            detectTapGestures(
                onDoubleTap = toggle.takeIf { doubleTap },
                onTap = { position -> onTap(position - size.toSize().center) },
            )
        }
    }
    .pointerInput(zoom) { detectZoom(zoom) }

private suspend fun PointerInputScope.detectZoom(zoom: PageZoom) = coroutineScope {
    val scope = this
    awaitEachGesture {
        val center = size.toSize().center
        val velocity = VelocityTracker()
        var travelled = Offset.Zero
        // Undecided until the finger has moved far enough to say what it wants.
        var ours: Boolean? = null
        awaitFirstDown(requireUnconsumed = false)
        zoom.stop()
        do {
            val event = awaitPointerEvent()
            // The pager has taken the swipe.
            if (ours != true && event.changes.any { it.isConsumed }) return@awaitEachGesture
            val pan = event.calculatePan()
            val fingers = event.changes.count { it.pressed }
            if (fingers > 1) {
                ours = true
                velocity.resetTracking()
            } else if (ours == null) {
                travelled += pan
                if (travelled.getDistance() > viewConfiguration.touchSlop) {
                    val sideways = abs(travelled.x) > abs(travelled.y)
                    ours = zoom.isZoomed &&
                        (!sideways || zoom.transform.canMoveSideways(travelled.x, zoom.page, zoom.viewport))
                }
            }
            if (ours == false) return@awaitEachGesture
            if (ours == true) {
                val focus = event.calculateCentroid(useCurrent = false)
                if (focus.isSpecified()) zoom.change(event.calculateZoom(), focus - center, pan)
                if (fingers == 1) event.changes.first { it.pressed }.let { velocity.addPosition(it.uptimeMillis, it.position) }
                event.changes.filter { it.positionChanged() }.forEach(PointerInputChange::consume)
            }
        } while (event.changes.any { it.pressed })
        when {
            ours != true -> Unit
            zoom.isZoomed -> velocity.calculateVelocity().let { zoom.glide(Offset(it.x, it.y), scope) }
            else -> zoom.reset()
        }
    }
}

private fun Offset.isSpecified(): Boolean = this != Offset.Unspecified
