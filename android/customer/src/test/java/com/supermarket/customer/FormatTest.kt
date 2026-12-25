package com.supermarket.customer

import com.supermarket.customer.common.longDate
import com.supermarket.customer.common.phoneNumber
import com.supermarket.customer.common.quantity
import com.supermarket.customer.common.rupees
import com.supermarket.customer.common.unitPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Android's number formats need Android's classes.
@RunWith(RobolectricTestRunner::class)
class FormatTest {
    @Test
    fun `writes money the Indian way, with paise only when there are any`() {
        assertEquals("₹1,29,900", rupees(129900.0))
        assertEquals("₹49.50", rupees(49.5))
    }

    @Test
    fun `writes dates, phone numbers and quantities`() {
        assertEquals("30 December 2026", longDate("2026-12-30"))
        assertEquals("+91 98765 43210", phoneNumber("+919876543210"))
        assertEquals("40", quantity(40.0))
        assertEquals("1.25", quantity(1.25))
    }

    @Test
    fun `compares sizes by litre and kilo, and only when that says something new`() {
        assertEquals("₹60 per litre", unitPrice(variant()))
        assertNull(unitPrice(variant().copy(unit = "LITRE", unitQuantity = 1.0)))
        assertNull(unitPrice(variant().copy(unit = "PIECE", unitQuantity = 6.0)))
    }
}
