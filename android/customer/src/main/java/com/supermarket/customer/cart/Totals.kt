package com.supermarket.customer.cart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.supermarket.core.api.Cart
import com.supermarket.core.api.Order
import com.supermarket.core.design.shopColors
import com.supermarket.customer.common.rupees

@Composable
fun Totals(cart: Cart, totalLabel: String, modifier: Modifier = Modifier) {
    Totals(cart.itemsTotal, cart.coupon?.code, cart.discount, cart.delivery?.fee, cart.taxTotal, cart.total, totalLabel, modifier)
}

@Composable
fun Totals(order: Order, modifier: Modifier = Modifier) {
    Totals(order.itemsTotal, order.couponCode, order.discount, order.deliveryFee, order.taxTotal, order.total, "Total", modifier)
}

@Composable
private fun Totals(
    items: Double, coupon: String?, discount: Double, delivery: Double?, tax: Double, total: Double, totalLabel: String, modifier: Modifier,
) {
    val good = MaterialTheme.shopColors.inStock
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Line("Products", rupees(items))
        if (discount > 0) Line(if (coupon == null) "Discount" else "Coupon $coupon", "-${rupees(discount)}", good)
        when {
            delivery == null -> Line("Delivery", "Depends on the address", MaterialTheme.colorScheme.onSurfaceVariant)
            delivery > 0 -> Line("Delivery", rupees(delivery))
            else -> Line("Delivery", "Free", good)
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Line(totalLabel, rupees(total), style = MaterialTheme.typography.titleLarge)
        if (tax > 0) Text("Includes ${rupees(tax)} GST", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Line(name: String, value: String, colour: Color = Color.Unspecified, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween) {
        Text(name, style = style)
        Text(value, color = colour, style = style)
    }
}
