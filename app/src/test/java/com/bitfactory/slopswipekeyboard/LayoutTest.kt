package com.bitfactory.slopswipekeyboard

import com.bitfactory.slopswipekeyboard.decoder.KedmaneeLayout
import com.bitfactory.slopswipekeyboard.decoder.QwertyLayout
import com.bitfactory.slopswipekeyboard.decoder.SwipeLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutTest {
    /** width = right edge + left edge (symmetric margins), so rows are drawn centred. */
    private fun checkWidth(l: SwipeLayout) {
        val xs = l.keys.map { it.x }
        assertEquals(l.id, l.width, xs.max() + xs.min(), 1e-4f)
    }
    @Test fun declaredWidthsMatchKeyPositions() { checkWidth(KedmaneeLayout); checkWidth(QwertyLayout) }

    @Test fun thaiRowsAreCentredOnTheSameAxis() {
        val axis = KedmaneeLayout.width / 2
        for (row in 0 until KedmaneeLayout.rowCount) {
            val xs = KedmaneeLayout.keys.filter { it.row == row }.map { it.x }
            assertEquals("row $row", axis, (xs.min() - 0.5f + xs.max() + 0.5f) / 2, 1e-4f)
        }
    }
}
