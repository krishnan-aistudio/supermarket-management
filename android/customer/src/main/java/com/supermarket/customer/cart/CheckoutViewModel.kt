package com.supermarket.customer.cart

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.Address
import com.supermarket.core.api.ApiError
import com.supermarket.core.api.Cart
import com.supermarket.core.api.CheckoutOptions
import com.supermarket.core.api.DeliveryType
import com.supermarket.core.api.Order
import com.supermarket.core.api.PaymentMethod
import com.supermarket.core.api.PlaceOrderRequest
import com.supermarket.core.api.ShopApi
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.Submission
import com.supermarket.customer.common.load
import com.supermarket.customer.common.rupees
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChosenSlot(val id: String, val date: String)

/** What the chosen address allows, and what the cart costs there. */
data class Quote(val options: CheckoutOptions, val cart: Cart)

data class CheckoutState(
    val addresses: Load<List<Address>> = Load.Busy,
    val addressId: String? = null,
    val quote: Load<Quote> = Load.Busy,
    val express: Boolean = false,
    val slot: ChosenSlot? = null,
    val method: PaymentMethod? = null,
) {
    val address: Address? get() = addresses.ready?.find { it.id == addressId }

    /** What still has to be done before ordering, or null. */
    val missing: String?
        get() {
            val (options, cart) = quote.ready ?: return if (addresses.ready?.isEmpty() == true) "Add an address to continue." else ""
            val delivery = cart.delivery
            return when {
                !options.delivers || delivery == null -> "Choose an address that we deliver to."
                delivery.shortOfMinimum > 0 -> "The smallest order here is ${rupees(delivery.minOrderValue)}. Add ${rupees(delivery.shortOfMinimum)} more."
                !cart.canCheckout -> "Something in your cart has changed. Go back to look at it."
                !express && slot == null -> "Choose a delivery time."
                method == null -> "Choose how to pay."
                else -> null
            }
        }
}

class CheckoutViewModel(private val shop: ShopApi, private val saved: SavedStateHandle) : ViewModel() {
    private val current = MutableStateFlow(CheckoutState())
    val state: StateFlow<CheckoutState> = current.asStateFlow()
    val order = Submission(viewModelScope)
    private val done = MutableStateFlow<Order?>(null)
    val placed: StateFlow<Order?> = done.asStateFlow()

    /** Names this checkout, so that sending the order twice cannot place it twice. */
    private val key: String get() = saved[KEY] ?: UUID.randomUUID().toString().also { saved[KEY] = it }
    private var quoting: Job? = null

    /** Also after a visit to the address form. An address made there is what the customer wants. */
    fun reload() {
        if (done.value != null) return
        viewModelScope.launch {
            val before = current.value.addresses.ready
            val next = load { shop.addresses() }
            if (next is Load.Failed && before != null) return@launch
            current.update { it.copy(addresses = next) }
            val addresses = next.ready ?: return@launch
            val new = before?.let { old -> addresses.find { a -> old.none { it.id == a.id } } }
            val chosen = new ?: current.value.address ?: addresses.find { it.isDefault } ?: addresses.firstOrNull()
            if (chosen != null) chooseAddress(chosen.id)
        }
    }

    fun chooseAddress(id: String) {
        // Times belong to an address.
        if (id != current.value.addressId) current.update { it.copy(addressId = id, slot = null, express = false, quote = Load.Busy) }
        quote()
    }

    fun chooseExpress(express: Boolean) {
        if (express == current.value.express) return
        current.update { it.copy(express = express) }
        quote()
    }

    fun chooseSlot(slot: ChosenSlot) = current.update { it.copy(slot = slot) }
    fun chooseMethod(method: PaymentMethod) = current.update { it.copy(method = method) }

    fun quote() {
        val address = current.value.addressId ?: return
        val type = if (current.value.express) DeliveryType.EXPRESS else DeliveryType.STANDARD
        quoting?.cancel()
        quoting = viewModelScope.launch {
            val next = load {
                val options = async { shop.checkoutOptions(address) }
                Quote(options.await(), shop.cart(address, type))
            }
            current.update {
                val method = if (next.ready?.options?.onlinePayment == false) PaymentMethod.COD else it.method
                it.copy(quote = next, method = method)
            }
        }
    }

    fun place() {
        val now = current.value
        val total = now.quote.ready?.cart?.total ?: return
        val method = now.method ?: return
        val slot = now.slot.takeUnless { now.express }
        val request = PlaceOrderRequest(
            now.addressId ?: return, if (now.express) DeliveryType.EXPRESS else DeliveryType.STANDARD, slot?.id, slot?.date, method, total,
        )
        order.send {
            try {
                // A price that is still being worked out is not one the customer has agreed to.
                quoting?.join()
                done.value = shop.placeOrder(key, request)
            } catch (e: ApiError) {
                if (e.code == "SLOT_FULL" || e.code == "SLOT_CLOSED") current.update { it.copy(slot = null) }
                if (e.status == 409) quote()
                throw e
            }
        }
    }

    private companion object {
        const val KEY = "key"
    }
}
