package com.supermarket.customer.cart

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import com.supermarket.core.api.CheckoutOptions
import com.supermarket.core.api.Order
import com.supermarket.core.api.PaymentMethod
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.ChoiceRow
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.Notice
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.Skeleton
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.dayName
import com.supermarket.customer.common.rupees
import com.supermarket.customer.common.shopViewModel
import com.supermarket.customer.common.timeRange

@Composable
fun CheckoutScreen(onBack: () -> Unit, onAddAddress: () -> Unit, onPlaced: (Order) -> Unit) {
    val model = shopViewModel { CheckoutViewModel(it.shop, createSavedStateHandle()) }
    val basket = LocalCartAccess.current.basket
    val state by model.state.collectAsStateWithLifecycle()
    val order by model.order.state.collectAsStateWithLifecycle()
    val placed by model.placed.collectAsStateWithLifecycle()
    LifecycleStartEffect(model) {
        model.reload()
        onStopOrDispose {}
    }
    LaunchedEffect(placed) {
        placed?.let {
            basket.reload()
            onPlaced(it)
        }
    }

    Column(Modifier.fillMaxSize()) {
        BackBar("Checkout", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            when (val addresses = state.addresses) {
                Load.Busy -> repeat(3) { Skeleton(Modifier.fillMaxWidth().height(90.dp)) }
                is Load.Failed -> Notice("Your addresses did not load", addresses.error.message, action = "Try again", onAction = model::reload)
                is Load.Ready -> {
                    Heading("Deliver to")
                    addresses.value.forEach { a ->
                        ChoiceRow(a.label, a.id == state.addressId, { model.chooseAddress(a.id) }, note = listOfNotNull(a.line1, a.line2, a.city, a.pincode).joinToString())
                    }
                    PlainButton("Add address", onAddAddress)
                    if (addresses.value.isNotEmpty()) QuotePart(state, model)
                }
            }
        }
        val total = state.quote.ready?.cart?.total
        Column(Modifier.padding(16.dp).navigationBarsPadding(), Arrangement.spacedBy(10.dp)) {
            ErrorNote(order.error?.message)
            val online = state.method == PaymentMethod.UPI || state.method == PaymentMethod.CARD
            state.missing?.takeIf { it.isNotEmpty() }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            ActionButton(
                if (online && total != null) "Pay ${rupees(total)}" else "Place order",
                model::place,
                Modifier.fillMaxWidth(),
                busy = order.busy,
                enabled = state.missing == null && placed == null,
            )
        }
    }
}

@Composable
private fun QuotePart(state: CheckoutState, model: CheckoutViewModel) {
    val (options, cart) = when (val quote = state.quote) {
        Load.Busy -> return Skeleton(Modifier.fillMaxWidth().height(220.dp))
        is Load.Failed -> return Notice("Delivery times did not load", quote.error.message, action = "Try again", onAction = model::quote)
        is Load.Ready -> quote.value
    }
    if (!options.delivers) return ErrorNote("We do not deliver to ${state.address?.pincode} yet. Choose another address.")
    When(options, state, model)
    Heading("Pay with")
    if (options.onlinePayment) {
        ChoiceRow("UPI", state.method == PaymentMethod.UPI, { model.chooseMethod(PaymentMethod.UPI) })
        ChoiceRow("Credit or debit card", state.method == PaymentMethod.CARD, { model.chooseMethod(PaymentMethod.CARD) })
    }
    ChoiceRow("Cash on delivery", state.method == PaymentMethod.COD, { model.chooseMethod(PaymentMethod.COD) }, note = "Pay when your order arrives")
    Totals(cart, "To pay", Modifier.padding(top = 20.dp, bottom = 12.dp))
}

@Composable
private fun When(options: CheckoutOptions, state: CheckoutState, model: CheckoutViewModel) {
    var openDay by rememberSaveable(state.addressId) { mutableStateOf<String?>(null) }
    Heading("When")
    options.expressFee?.let { fee ->
        ChoiceRow("Express", state.express, { model.chooseExpress(true) }, note = "As soon as we can, ${if (fee > 0) rupees(fee) else "free"}")
        val standard = options.standardFee ?: 0.0
        val note = if (standard > 0) listOfNotNull(rupees(standard), options.freeDeliveryThreshold?.let { "free from ${rupees(it)}" }).joinToString() else "Free"
        ChoiceRow("Choose a time", !state.express, { model.chooseExpress(false) }, note = note)
    }
    if (state.express) return
    val day = options.slots.find { it.date == (openDay ?: state.slot?.date) } ?: options.slots.firstOrNull()
        ?: return Text("All delivery times for the coming days are taken. Please try again tomorrow.")
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        options.slots.forEach { FilterChip(it == day, { openDay = it.date }, { Text(dayName(it.date)) }) }
    }
    day.slots.forEach { slot ->
        val choice = ChosenSlot(slot.id, day.date)
        ChoiceRow(timeRange(slot.startsAt, slot.endsAt), state.slot == choice, { model.chooseSlot(choice) }, note = if (slot.full) "Full" else null, enabled = !slot.full)
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(top = 14.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
