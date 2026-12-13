package com.minimart.pos.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CartRecoveryTest {
    private val hour = 3_600_000L

    @Test fun `a fresh cart with items is rescued`() = assertTrue(CartRecovery.shouldRecover(0, 3, 2 * hour))
    @Test fun `an empty cart is not`() = assertFalse(CartRecovery.shouldRecover(0, 0, hour))
    @Test fun `a day old cart is dropped`() {
        assertTrue(CartRecovery.shouldRecover(0, 1, 24 * hour))
        assertFalse(CartRecovery.shouldRecover(0, 1, 24 * hour + 1))
    }
    @Test fun `a draft from the future is not trusted`() = assertFalse(CartRecovery.shouldRecover(10 * hour, 1, hour))
}
