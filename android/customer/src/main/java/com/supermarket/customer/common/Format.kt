package com.supermarket.customer.common

import android.icu.text.NumberFormat
import android.icu.util.Currency
import com.supermarket.core.api.DeliveryTime
import com.supermarket.core.api.DeliveryType
import com.supermarket.core.api.FoodType
import com.supermarket.core.api.OrderStatus
import com.supermarket.core.api.PaymentMethod
import com.supermarket.core.api.Variant
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToLong

private val India = Locale.Builder().setLanguage("en").setRegion("IN").build()

/** ₹1,29,900 or ₹49.50. Paise appear only when there are any. Java's own formatter does not know lakhs. */
fun rupees(amount: Double): String {
    val digits = if (amount == floor(amount)) 0 else 2
    return NumberFormat.getCurrencyInstance(India).apply {
        currency = Currency.getInstance("INR")
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(amount)
}

/** 2026-12-30 becomes 30 December 2026. */
fun longDate(isoDate: String): String = LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern("d MMMM yyyy", India))

/** +919876543210 becomes +91 98765 43210. */
fun phoneNumber(e164: String): String = e164.replace(Regex("""^\+91(\d{5})(\d{5})$"""), "+91 $1 $2")

/** 40.0 becomes 40, and 1.25 stays 1.25. */
fun quantity(value: Double): String = if (value == floor(value)) value.toLong().toString() else value.toString()

/** Price per kilo or litre, so that sizes can be compared. Null when it cannot be compared, or it is the price itself. */
fun unitPrice(variant: Variant): String? {
    val (divide, label) = when (variant.unit) {
        "KG" -> 1.0 to "kg"
        "GRAM" -> 1000.0 to "kg"
        "LITRE" -> 1.0 to "litre"
        "ML" -> 1000.0 to "litre"
        else -> return null
    }
    if (variant.unitQuantity == divide) return null
    return "${rupees((variant.sellingPrice * divide / variant.unitQuantity).roundToLong().toDouble())} per $label"
}

val FoodType.label: String
    get() = when (this) {
        FoodType.VEGAN -> "Vegan"
        FoodType.VEG -> "Vegetarian"
        FoodType.EGG -> "Contains egg"
        FoodType.NON_VEG -> "Non-vegetarian"
    }

/** Today, Tomorrow or Sat, 27 Dec. */
fun dayName(isoDate: String, today: LocalDate = LocalDate.now()): String = when (val date = LocalDate.parse(isoDate)) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    else -> date.format(DateTimeFormatter.ofPattern("EEE, d MMM", India))
}

/** 09:00:00 and 11:30:00 become 9 am to 11:30 am. */
fun timeRange(startsAt: String, endsAt: String): String = "${clock(LocalTime.parse(startsAt))} to ${clock(LocalTime.parse(endsAt))}"

private fun clock(time: LocalTime): String {
    val minutes = if (time.minute == 0) "" else ":%02d".format(India, time.minute)
    return "${(time.hour + 11) % 12 + 1}$minutes ${if (time.hour < 12) "am" else "pm"}"
}

/** An instant such as 2026-12-25T05:00:00Z, on this phone's clock: 25 Dec, 10:30 am. */
fun dateTime(instant: String, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.parse(instant).atZone(zone).run { "${format(DateTimeFormatter.ofPattern("d MMM", India))}, ${clock(toLocalTime())}" }

fun timeOfDay(instant: String): String = clock(Instant.parse(instant).atZone(ZoneId.systemDefault()).toLocalTime())

val DeliveryTime.label: String
    get() {
        val (day, from, to) = Triple(date, startsAt, endsAt)
        return if (type == DeliveryType.EXPRESS || day == null || from == null || to == null) "Express" else "${dayName(day)}, ${timeRange(from, to)}"
    }

val OrderStatus.label: String
    get() = when (this) {
        OrderStatus.ORDER_PLACED -> "Order placed"
        OrderStatus.ORDER_CONFIRMED -> "Confirmed by the store"
        OrderStatus.PICKING_IN_PROGRESS -> "Being picked"
        OrderStatus.PACKED -> "Packed"
        OrderStatus.READY_FOR_DISPATCH -> "Ready to leave the store"
        OrderStatus.DELIVERY_ASSIGNED -> "Delivery partner assigned"
        OrderStatus.PICKED_UP -> "With the delivery partner"
        OrderStatus.OUT_FOR_DELIVERY -> "Out for delivery"
        OrderStatus.ARRIVING_SOON -> "Arriving soon"
        OrderStatus.DELIVERED -> "Delivered"
        OrderStatus.DELIVERY_FAILED -> "Could not be delivered"
        OrderStatus.RETURNED -> "Returned to the store"
        OrderStatus.CANCELLED -> "Cancelled"
    }

val PaymentMethod.label: String
    get() = when (this) {
        PaymentMethod.COD -> "Cash on delivery"
        PaymentMethod.CASH -> "Cash"
        PaymentMethod.UPI -> "UPI"
        PaymentMethod.CARD -> "Card"
    }
