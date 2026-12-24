package ru.mazda3bl.diagnostic

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ClusterLayoutTest {
    @Test fun clearancesAcrossScreenSizes() {
        for (width in 240..1200) {
            val w = width.toFloat()
            val h = 390f
            with(ClusterLayout(w,h)) {
                assertTrue(left - mainR * 1.10f > 0)
                assertTrue(left + mainR * 1.10f < (w - displayWidth) / 2)
                assertTrue(mainY - mainR * 1.10f > h * 0.035f)
                assertTrue(hypot(left-tempX,mainY-miniY) > 1.10f * (mainR+miniR))
                assertTrue(miniY + 1.55f * miniR < h * 0.965f)
                assertTrue(tempX + miniR * 1.10f < w / 2)
            }
        }
    }
}
