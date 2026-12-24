package com.supermarket.customer.common

import android.icu.text.NumberFormat
import android.icu.util.Currency
import com.supermarket.core.api.FoodType
import com.supermarket.core.api.Variant
import java.time.LocalDate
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
