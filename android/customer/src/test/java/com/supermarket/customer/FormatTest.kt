package com.supermarket.customer

import com.supermarket.customer.common.longDate
import com.supermarket.customer.common.phoneNumber
import com.supermarket.customer.common.quantity
import com.supermarket.customer.common.rupees
import com.supermarket.customer.common.unitPrice
import com.supermarket.customer.common.dateTime
import com.supermarket.customer.common.dayName
import com.supermarket.customer.common.timeRange
import java.time.LocalDate
import java.time.ZoneId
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

    @Test
    fun `delivery times read naturally`() {
        assertEquals("9 am to 11:30 am", timeRange("09:00:00", "11:30:00"))
        assertEquals("12 pm to 12:15 am", timeRange("12:00:00", "00:15:00"))
        val today = LocalDate.of(2026, 12, 25)
        assertEquals("Today", dayName("2026-12-25", today))
        assertEquals("Tomorrow", dayName("2026-12-26", today))
        assertEquals("Sun, 27 Dec", dayName("2026-12-27", today))
        assertEquals("25 Dec, 10:30 am", dateTime("2026-12-25T05:00:00Z", ZoneId.of("Asia/Kolkata")))
    }
}
