package app.scanova.core.data.signature

import app.scanova.core.data.model.PagePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureTest {

    private val drawn = listOf(
        listOf(PagePoint(100f, 200f), PagePoint(300f, 240f), PagePoint(500f, 300f)),
        listOf(PagePoint(200f, 260f), PagePoint(260f, 250f)),
    )

    @Test
    fun `a signature is trimmed to what was drawn`() {
        val signature = Signature.fromStrokes(drawn)!!

        assertEquals(4f, signature.aspect, 1e-4f)
        assertEquals(PagePoint(0f, 0f), signature.strokes[0].first())
        assertEquals(PagePoint(1f, 1f), signature.strokes[0].last())
        assertEquals(PagePoint(0.25f, 0.6f), signature.strokes[1].first())
    }

    @Test
    fun `a flat line gets a box it lies in the middle of`() {
        val signature = Signature.fromStrokes(listOf(listOf(PagePoint(0f, 50f), PagePoint(400f, 50f))))!!

        assertEquals(20f, signature.aspect, 1e-3f)
        assertTrue(signature.strokes[0].all { it.y == 0.5f })
    }

    @Test
    fun `nothing, a tap and a point on the spot are not signatures`() {
        assertNull(Signature.fromStrokes(emptyList()))
        assertNull(Signature.fromStrokes(listOf(listOf(PagePoint(5f, 5f)))))
        assertNull(Signature.fromStrokes(listOf(listOf(PagePoint(5f, 5f), PagePoint(5f, 5f)))))
    }

    @Test
    fun `a stored signature comes back`() {
        val signature = Signature.fromStrokes(drawn)!!
        val read = Signature.decodeOrNull(signature.encode())!!

        assertEquals(signature.aspect, read.aspect, 0f)
        signature.strokes.flatten().zip(read.strokes.flatten()).forEach { (before, after) ->
            assertEquals(before.x, after.x, 1e-4f)
            assertEquals(before.y, after.y, 1e-4f)
        }
        assertEquals(signature.strokes.map { it.size }, read.strokes.map { it.size })
    }

    @Test
    fun `an unreadable signature is no signature`() {
        for (text in listOf(null, "", "2.5", "x;1,2", "2.5;1", "0;1,2 3,4", "NaN;1,2 3,4")) assertNull(text, Signature.decodeOrNull(text))
    }
}
