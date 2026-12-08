package com.madooroy.gregario.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PowerBarTest {
    @Test fun `zones are equal sections and above 150 percent pins right`() {
        assertEquals(0f, powerBarPosition(-5.0), 1e-6f)
        assertEquals(0f, powerBarPosition(0.0), 1e-6f)
        assertEquals(1f / 6, powerBarPosition(55.0), 1e-6f)      // Z1 is one sixth, not 55/150 of the bar
        assertEquals(2f / 6, powerBarPosition(75.0), 1e-6f)
        assertEquals(0.2f, powerBarPosition(59.0), 1e-6f)        // early in Z2
        assertEquals(5f / 6, powerBarPosition(120.0), 1e-6f)
        assertEquals(1f, powerBarPosition(150.0), 1e-6f)
        assertEquals(1f, powerBarPosition(400.0), 1e-6f)         // a sprint (Z7) sits at the right end
    }
}
