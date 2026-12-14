package de.nyxnord.kraftlog.ui.weight

import org.junit.Assert.assertEquals
import org.junit.Test

class NearestPointIndexTest {
    // Plot area spans x = 40..140 (width 150, left 40, right 10); 5 points at 40, 65, 90, 115, 140.
    private fun idx(x: Float, count: Int = 5) = nearestPointIndex(x, 150f, 40f, 10f, count)

    @Test fun exactPoints() {
        assertEquals(0, idx(40f))
        assertEquals(2, idx(90f))
        assertEquals(4, idx(140f))
    }

    @Test fun roundsToNearest() {
        assertEquals(1, idx(70f))
        assertEquals(2, idx(80f))
    }

    @Test fun clampsOutsidePlotArea() {
        assertEquals(0, idx(0f))
        assertEquals(4, idx(149f))
    }

    @Test fun edgeCounts() {
        assertEquals(-1, idx(50f, count = 0))
        assertEquals(0, idx(120f, count = 1))
    }
}
