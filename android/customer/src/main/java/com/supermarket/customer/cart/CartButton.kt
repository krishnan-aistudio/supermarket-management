package com.supermarket.customer.cart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.R
import com.supermarket.core.api.Variant
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.shopColors
import com.supermarket.customer.common.quantity

/** "Add" for a product that is not in the cart, and a stepper for one that is. */
@Composable
fun CartButton(name: String, variant: Variant, modifier: Modifier = Modifier, large: Boolean = false) {
    val access = LocalCartAccess.current
    val state by access.basket.state.collectAsStateWithLifecycle()
    val limits = Limits(variant)
    val count = state.quantity(variant.id)
    if (count > 0) return Stepper("$name, ${variant.name}", count, limits, { access.basket.change(variant.id, it) }, modifier.fillMaxWidth())
    val sold = variant.availableStock > 0
    ActionButton(
        if (!sold) "Out of stock" else if (large) "Add to cart" else "Add",
        onClick = { if (state.signedIn) access.basket.change(variant.id, minOf(1.0, limits.most)) else access.signIn() },
        modifier = modifier.fillMaxWidth().semantics { contentDescription = if (sold) "Add $name, ${variant.name} to cart" else "$name is out of stock" },
        enabled = sold,
        quiet = !large,
    )
}

@Composable
fun Stepper(label: String, count: Double, limits: Limits, onChange: (Double) -> Unit, modifier: Modifier = Modifier) {
    val colors = IconButtonDefaults.iconButtonColors(
        contentColor = MaterialTheme.shopColors.onAction,
        disabledContentColor = MaterialTheme.shopColors.onAction.copy(alpha = 0.4f),
    )
    Row(modifier.background(MaterialTheme.shopColors.action, MaterialTheme.shapes.small), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton({ onChange((count - limits.step).coerceAtLeast(0.0)) }, colors = colors) {
            ShopIcon(R.drawable.ic_minus, if (count > limits.step) "One less $label" else "Remove $label", Modifier.size(20.dp))
        }
        Text(
            quantity(count),
            Modifier.widthIn(min = 28.dp).semantics { contentDescription = "${quantity(count)} in cart" },
            MaterialTheme.shopColors.onAction,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
        )
        IconButton({ onChange(count + limits.step) }, enabled = count + limits.step <= limits.most, colors = colors) {
            ShopIcon(R.drawable.ic_plus, "One more $label", Modifier.size(20.dp))
        }
    }
}
