package com.supermarket.customer.cart

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.Cart
import com.supermarket.core.api.CartLine
import com.supermarket.core.api.CouponRequest
import com.supermarket.core.api.QuantityRequest
import com.supermarket.core.api.Variant
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.Submission
import com.supermarket.customer.common.load
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class BasketState(
    val signedIn: Boolean = false,
    val cart: Load<Cart> = Load.Busy,
    /** What was tapped and is still on its way to the server, by variant. */
    val wanted: Map<String, Double> = emptyMap(),
) {
    fun quantity(variantId: String): Double = wanted[variantId] ?: cart.ready?.items?.find { it.variantId == variantId }?.quantity ?: 0.0
}

/** The cart, shared by every screen. */
class BasketViewModel(private val client: ApiClient) : ViewModel() {
    private val current = MutableStateFlow(BasketState())
    val state: StateFlow<BasketState> = current.asStateFlow()
    val coupon = Submission(viewModelScope)

    private val said = Channel<String>(Channel.CONFLATED)
    /** Short messages for the bottom of the screen. */
    val messages: Flow<String> = said.receiveAsFlow()

    private val queue = Mutex()
    /** The usual address, so that the cart can show what delivery costs. */
    private var homeId: String? = null
    private val userId: String? get() = client.session.state.value?.user?.id

    init {
        viewModelScope.launch {
            client.session.state.map { it?.user?.id }.distinctUntilChanged().collect { id ->
                homeId = null
                current.value = BasketState(signedIn = id != null)
                if (id != null) reload()
            }
        }
    }

    fun reload() {
        if (userId == null) return
        viewModelScope.launch {
            homeId = load { client.shop.addresses() }.ready?.find { it.isDefault }?.id
            show { client.shop.cart(homeId) }
        }
    }

    /** Shows the new quantity at once. Taps that a later one has overtaken are not sent. */
    fun change(variantId: String, quantity: Double) {
        current.update { it.copy(wanted = it.wanted + (variantId to quantity)) }
        viewModelScope.launch {
            queue.withLock {
                if (current.value.wanted[variantId] != quantity) return@launch
                show(done = { if (it.wanted[variantId] == quantity) it.copy(wanted = it.wanted - variantId) else it }) {
                    delivered(client.shop.setQuantity(variantId, QuantityRequest(quantity)))
                }
            }
        }
    }

    fun applyCoupon(code: String) = coupon.send { put(delivered(client.shop.applyCoupon(CouponRequest(code.trim())))) }
    fun removeCoupon() = coupon.send { put(delivered(client.shop.removeCoupon())) }

    fun say(message: String) {
        said.trySend(message)
    }

    /** The same cart with the delivery fee, or without it when that cannot be had. */
    private suspend fun delivered(cart: Cart): Cart = homeId?.let { load { client.shop.cart(it) }.ready } ?: cart

    private fun put(cart: Cart) = current.update { it.copy(cart = Load.Ready(cart)) }

    private suspend fun show(done: (BasketState) -> BasketState = { it }, fetch: suspend () -> Cart) {
        val user = userId
        val next = load(fetch)
        // Someone else may have signed in meanwhile.
        if (userId != user) return
        if (next is Load.Failed && current.value.cart is Load.Ready) say(next.error.message)
        current.update { done(if (next is Load.Ready || it.cart !is Load.Ready) it.copy(cart = next) else it) }
    }
}

/** How any product can be put in the cart. */
class CartAccess(val basket: BasketViewModel, val signIn: () -> Unit)

val LocalCartAccess = staticCompositionLocalOf<CartAccess> { error("No cart") }

/** What limits how many can be ordered. */
data class Limits(val most: Double, val step: Double) {
    constructor(variant: Variant) : this(minOf(variant.availableStock, variant.maxPerOrder ?: Double.MAX_VALUE), step(variant.soldByWeight))
    constructor(line: CartLine) : this(minOf(line.availableStock, line.maxPerOrder ?: Double.MAX_VALUE), step(line.soldByWeight))

    private companion object {
        /** Loose goods go in halves, such as half a kilo. */
        fun step(byWeight: Boolean) = if (byWeight) 0.5 else 1.0
    }
}
