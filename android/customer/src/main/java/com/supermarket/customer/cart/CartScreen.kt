package com.supermarket.customer.cart

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.R
import com.supermarket.core.api.Cart
import com.supermarket.core.api.CartLine
import com.supermarket.core.api.LineProblem
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.Notice
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.ShopField
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.Skeleton
import com.supermarket.core.design.shopColors
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.Picture
import com.supermarket.customer.common.quantity
import com.supermarket.customer.common.rupees

@Composable
fun CartScreen(onProduct: (String) -> Unit, onShop: () -> Unit, onCheckout: () -> Unit) {
    val access = LocalCartAccess.current
    val basket = access.basket
    val state by basket.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(basket) {
        basket.reload()
        onStopOrDispose {}
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (!state.signedIn) {
            return@Column Notice("Your cart", "Sign in to fill your cart and order.", action = "Sign in or join", onAction = access.signIn)
        }
        when (val load = state.cart) {
            Load.Busy -> Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) { repeat(3) { Skeleton(Modifier.fillMaxWidth().height(88.dp)) } }
            is Load.Failed -> Notice("Your cart did not load", load.error.message, action = "Try again", onAction = basket::reload)
            is Load.Ready ->
                if (load.value.items.isEmpty()) Notice("Your cart is empty", "What you add stays here until you order.", action = "Start shopping", onAction = onShop)
                else Filled(load.value, state, basket, onProduct, onCheckout)
        }
    }
}

@Composable
private fun Filled(cart: Cart, state: BasketState, basket: BasketViewModel, onProduct: (String) -> Unit, onCheckout: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item { Text("Cart", Modifier.padding(bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium) }
        items(cart.items, { it.variantId }) { line ->
            LineRow(line, state.quantity(line.variantId), { basket.change(line.variantId, it) }) { onProduct(line.slug) }
        }
        item { CouponBox(cart, basket) }
        item {
            Totals(cart, "Total", Modifier.padding(top = 20.dp))
            if (cart.mrpTotal > cart.itemsTotal) {
                Text("You save ${rupees(cart.mrpTotal - cart.itemsTotal)} on MRP", color = MaterialTheme.shopColors.inStock, style = MaterialTheme.typography.titleSmall)
            }
            val delivery = cart.delivery
            if (delivery != null && delivery.shortOfMinimum > 0) {
                Hint("Add ${rupees(delivery.shortOfMinimum)} more to order. The smallest order is ${rupees(delivery.minOrderValue)}.")
            } else {
                delivery?.shortOfFree?.let { Hint("Add ${rupees(it)} more for free delivery.") }
            }
            ActionButton("Go to checkout", onCheckout, Modifier.fillMaxWidth().padding(top = 16.dp), enabled = cart.canCheckout && state.wanted.isEmpty())
        }
    }
}

@Composable
fun Hint(text: String) = Text(
    text,
    Modifier.padding(top = 14.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small)
        .padding(horizontal = 16.dp, vertical = 12.dp),
)

@Composable
private fun LineRow(line: CartLine, count: Double, onChange: (Double) -> Unit, onOpen: () -> Unit) {
    val limits = Limits(line)
    val label = "${line.name}, ${line.variantName}"
    Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(14.dp)) {
        Picture(line.image?.thumbnailUrl, null, Modifier.size(76.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onOpen))
        Column(Modifier.weight(1f)) {
            Row {
                Column(Modifier.weight(1f)) {
                    Text(line.name, style = MaterialTheme.typography.titleSmall)
                    Text("${line.variantName}, ${rupees(line.unitPrice)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                IconButton({ onChange(0.0) }) { ShopIcon(R.drawable.ic_x, "Take $label out of the cart", Modifier.size(20.dp)) }
            }
            if (line.problem == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Stepper(label, count, limits, onChange, Modifier.width(136.dp))
                    Text(rupees(line.lineTotal), Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
                }
            } else {
                Text(line.trouble(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
                if (line.problem == LineProblem.NOT_ENOUGH_STOCK || line.problem == LineProblem.OVER_LIMIT) {
                    PlainButton("Change to ${quantity(limits.most)}", { onChange(limits.most) })
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

private fun CartLine.trouble(): String = when (problem) {
    LineProblem.NOT_ENOUGH_STOCK -> "Only ${quantity(availableStock)} left"
    LineProblem.OVER_LIMIT -> "You can order up to ${quantity(maxPerOrder ?: 0.0)}"
    LineProblem.OUT_OF_STOCK -> "Out of stock. Remove it to order the rest."
    else -> "No longer sold. Remove it to order the rest."
}

@Composable
private fun CouponBox(cart: Cart, basket: BasketViewModel) {
    val form by basket.coupon.state.collectAsStateWithLifecycle()
    var code by rememberSaveable { mutableStateOf("") }
    val used = cart.coupon
    Column(Modifier.padding(top = 16.dp)) {
        if (used != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(used.code, style = MaterialTheme.typography.titleMedium)
                    val bad = used.problem != null
                    (used.problem ?: used.description)?.let {
                        Text(it, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                PlainButton("Remove coupon", { code = ""; basket.removeCoupon() }, enabled = !form.busy)
            }
        } else {
            val apply = { if (code.isNotBlank()) basket.applyCoupon(code) }
            ShopField(
                "Coupon code", code, { code = it; basket.coupon.reset() },
                error = form.error?.message,
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                actions = KeyboardActions(onDone = { apply() }),
                maxLength = 30,
            )
            if (code.isNotBlank()) ActionButton("Apply coupon", apply, busy = form.busy, quiet = true)
        }
    }
}
