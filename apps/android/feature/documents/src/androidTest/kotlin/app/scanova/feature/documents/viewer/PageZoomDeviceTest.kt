package app.scanova.feature.documents.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.scanova.core.designsystem.component.PageTransform
import app.scanova.core.designsystem.component.PageZoom
import app.scanova.core.designsystem.component.pageZoomGestures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The fingers on a page inside a pager: who gets the gesture, the page or the pager. */
@RunWith(AndroidJUnit4::class)
class PageZoomDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    private val zooms = List(2) { PageZoom() }
    private val pager = PagerState(pageCount = { 2 })
    private var taps = 0

    private fun show() = compose.setContent {
        HorizontalPager(pager, Modifier.fillMaxSize().testTag("pages")) { index ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (index == 0) Color.White else Color.LightGray)
                    .onSizeChanged {
                        zooms[index].viewport = it.toSize()
                        zooms[index].page = Size(it.width.toFloat(), it.width * 1.4f)
                    }
                    .pageZoomGestures(zooms[index], onTap = { taps += 1 }),
            )
        }
    }

    private fun touch(block: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("pages").performTouchInput(block)
        compose.waitForIdle()
    }

    private fun TouchInjectionScope.spread(from: Float, to: Float) = pinch(
        start0 = center - Offset(from, 0f),
        end0 = center - Offset(to, 0f),
        start1 = center + Offset(from, 0f),
        end1 = center + Offset(to, 0f),
    )

    @Test
    fun twoFingersZoomInAndBackOut() {
        show()
        touch { spread(100f, 300f) }
        assertTrue("zoomed to ${zooms[0].transform.scale}", zooms[0].transform.scale > 2f)
        touch { spread(300f, 40f) }
        assertEquals(PageTransform(), zooms[0].transform)
        assertEquals("the pager stayed out of it", 0, pager.currentPage)
        assertEquals("a pinch is not a tap", 0, taps)
    }

    @Test
    fun oneFingerTurnsThePageOnlyWhenThePageCannotMove() {
        show()
        touch { doubleClick(center) }
        assertEquals(PageTransform.DOUBLE_TAP_ZOOM, zooms[0].transform.scale, 0.01f)
        touch { swipeLeft() }
        assertEquals("a zoomed page moves first", 0, pager.currentPage)
        assertTrue(zooms[0].transform.offset.x < 0f)
        touch { swipeLeft() }
        assertEquals("at its edge the next page comes", 1, pager.currentPage)
    }

    @Test
    fun atNormalSizeASwipeTurnsThePage() {
        show()
        touch { swipeLeft() }
        assertEquals(1, pager.currentPage)
        assertFalse(zooms[0].isZoomed)
        touch { click(center) }
        compose.waitUntil(timeoutMillis = 2_000) { taps == 1 }
    }
}
