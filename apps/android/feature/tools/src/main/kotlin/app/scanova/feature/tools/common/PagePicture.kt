package app.scanova.feature.tools.common

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.component.PageZoom
import app.scanova.core.designsystem.component.pageZoomGestures
import app.scanova.feature.tools.R

/** The picture a value was read from: loading, there, or not to be had. */
private sealed interface PictureState {
    data object Loading : PictureState

    data class Shown(val bitmap: Bitmap) : PictureState

    data object Missing : PictureState
}

/**
 * A page to compare with what was read on it: fitted into the space there is,
 * pinch or double tap to zoom. [key] names the page; another one starts
 * unzoomed.
 */
@Composable
internal fun PagePicture(key: String, description: String, load: suspend () -> Bitmap?, modifier: Modifier = Modifier) {
    val picture by produceState<PictureState>(PictureState.Loading, key) {
        value = PictureState.Loading
        value = load()?.let(PictureState::Shown) ?: PictureState.Missing
    }
    val zoom = remember(key) { PageZoom() }
    BoxWithConstraints(
        modifier = modifier
            .clipToBounds()
            .pageZoomGestures(zoom) {},
        contentAlignment = Alignment.Center,
    ) {
        when (val shown = picture) {
            PictureState.Loading -> CircularProgressIndicator()
            PictureState.Missing -> Text(
                text = stringResource(R.string.feature_tools_page_missing),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            is PictureState.Shown -> {
                // Nothing to draw in what a keyboard leaves of a small window.
                if (maxHeight < 4.dp || maxWidth < 4.dp) return@BoxWithConstraints
                val ratio = (shown.bitmap.width.toFloat() / shown.bitmap.height).coerceIn(MIN_RATIO, MAX_RATIO)
                val pageWidth = if (ratio >= maxWidth / maxHeight) maxWidth else maxHeight * ratio
                with(LocalDensity.current) {
                    zoom.viewport = Size(maxWidth.toPx(), maxHeight.toPx())
                    zoom.page = Size(pageWidth.toPx(), pageWidth.toPx() / ratio)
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
                        .shadow(2.dp, MaterialTheme.shapes.extraSmall)
                        .background(Color.White),
                ) {
                    Image(
                        bitmap = remember(shown.bitmap) { shown.bitmap.asImageBitmap() },
                        contentDescription = description,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

/** Receipts are long and thin; beyond this a page would be a line. */
private const val MIN_RATIO = 0.1f
private const val MAX_RATIO = 10f
