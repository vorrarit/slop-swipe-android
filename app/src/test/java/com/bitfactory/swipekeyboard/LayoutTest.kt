package com.bitfactory.swipekeyboard

import com.bitfactory.swipekeyboard.decoder.KedmaneeLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutTest {
    @Test fun thaiRowsAreCentredOnTheSameAxis() {
        val axis = KedmaneeLayout.width / 2
        for (row in 0 until KedmaneeLayout.rowCount) {
            val xs = KedmaneeLayout.keys.filter { it.row == row }.map { it.x }
            assertEquals("row $row", axis, (xs.min() - 0.5f + xs.max() + 0.5f) / 2, 1e-4f)
        }
    }
}
