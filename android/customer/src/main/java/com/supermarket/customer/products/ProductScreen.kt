package com.supermarket.customer.products

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.Brand
import com.supermarket.core.api.Picture as PictureInfo
import com.supermarket.core.api.Product
import com.supermarket.core.api.ProductCard
import com.supermarket.core.api.ShopApi
import com.supermarket.core.api.Variant
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.Notice
import com.supermarket.core.design.Skeleton
import com.supermarket.core.design.shopColors
import com.supermarket.customer.cart.CartButton
import com.supermarket.customer.common.FoodMark
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.OfferTag
import com.supermarket.customer.common.Picture
import com.supermarket.customer.common.Price
import com.supermarket.customer.common.ProductRail
import com.supermarket.customer.common.label
import com.supermarket.customer.common.load
import com.supermarket.customer.common.longDate
import com.supermarket.customer.common.quantity
import com.supermarket.customer.common.rupees
import com.supermarket.customer.common.shopViewModel
import com.supermarket.customer.common.unitPrice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProductState(val product: Load<Product> = Load.Busy, val sku: String? = null, val similar: List<ProductCard> = emptyList()) {
    val variant: Variant? get() = product.ready?.variants?.run { find { it.sku == sku } ?: firstOrNull() }

    /** A picture of the chosen size comes first. */
    val pictures: List<PictureInfo> get() = product.ready?.images.orEmpty().sortedByDescending { it.variantId != null && it.variantId == variant?.id }
}

class ProductViewModel(private val slug: String, private val shop: ShopApi, private val saved: SavedStateHandle) : ViewModel() {
    private val current = MutableStateFlow(ProductState(sku = saved[SKU]))
    val state: StateFlow<ProductState> = current.asStateFlow()

    init { reload() }

    fun reload() {
        current.update { it.copy(product = Load.Busy) }
        viewModelScope.launch {
            val product = load { shop.product(slug) }
            current.update { it.copy(product = product) }
        }
        viewModelScope.launch {
            val similar = load { shop.similar(slug) }.ready ?: return@launch
            current.update { it.copy(similar = similar) }
        }
    }

    fun choose(variant: Variant) {
        saved[SKU] = variant.sku
        current.update { it.copy(sku = variant.sku) }
    }

    private companion object {
        const val SKU = "sku"
    }
}

@Composable
fun ProductScreen(slug: String, onBack: () -> Unit, onProduct: (String) -> Unit, onBrand: (Brand) -> Unit) {
    val model = shopViewModel { ProductViewModel(slug, it.shop, createSavedStateHandle()) }
    val state by model.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        BackBar(state.product.ready?.category?.name.orEmpty(), onBack)
        when (val load = state.product) {
            Load.Busy -> Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) {
                Skeleton(Modifier.fillMaxWidth().aspectRatio(1f), MaterialTheme.shapes.large)
                Skeleton(Modifier.width(220.dp).height(32.dp))
                Skeleton(Modifier.width(120.dp).height(28.dp))
            }
            is Load.Failed ->
                if (load.error.status == 404) Notice("This product is no longer sold", "Look for something similar in the shop.", action = "Go back", onAction = onBack)
                else Notice("This product did not load", load.error.message, action = "Try again", onAction = model::reload)
            is Load.Ready -> Details(load.value, state, model::choose, onProduct, onBrand)
        }
    }
}

@Composable
private fun Details(product: Product, state: ProductState, onChoose: (Variant) -> Unit, onProduct: (String) -> Unit, onBrand: (Brand) -> Unit) {
    val variant = state.variant ?: return
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        item { Pictures(state.pictures, variant.id) }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                product.brand?.let {
                    Text(it.name, Modifier.clickable { onBrand(it) }.padding(vertical = 4.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                }
                Text(product.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                product.foodType?.let {
                    Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        FoodMark(it, 16.dp)
                        Text(it.label, Modifier.clearAndSetSemantics {}, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Price(variant.sellingPrice, variant.mrp, MaterialTheme.typography.headlineLarge)
                    if (variant.discountPercent > 0) OfferTag(variant.discountPercent)
                }
                Text(
                    listOfNotNull(unitPrice(variant), "Includes all taxes").joinToString(". "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Stock(variant)
                if (product.variants.size > 1) Sizes(product.variants, variant, onChoose)
                CartButton(product.name, variant, Modifier.padding(top = 20.dp).widthIn(max = 420.dp), large = true)
                product.description?.let { Text(it, Modifier.padding(top = 22.dp), style = MaterialTheme.typography.bodyLarge) }
                Facts(product, variant)
            }
        }
        item { ProductRail("More from ${product.category.name.lowercase()}", state.similar, onProduct, Modifier.padding(top = 20.dp)) }
    }
}

@Composable
private fun Pictures(pictures: List<PictureInfo>, variantId: String) {
    val pager = rememberPagerState { pictures.size.coerceAtLeast(1) }
    LaunchedEffect(variantId) { pager.scrollToPage(0) }
    Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.widthIn(max = 520.dp).clip(MaterialTheme.shapes.large)) { page ->
            val picture = pictures.getOrNull(page)
            Picture(picture?.url, picture?.altText, Modifier.fillMaxWidth().aspectRatio(1f))
        }
        Row(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(6.dp)) {
            if (pictures.size > 1) pictures.indices.forEach { page ->
                val colour = if (page == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(Modifier.size(8.dp).background(colour, CircleShape))
            }
        }
    }
}

@Composable
private fun Stock(variant: Variant) {
    val left = variant.availableStock
    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (left <= 0) {
            Text("Out of stock", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
        } else {
            Text(
                if (left <= 10) "Only ${quantity(left)} left" else "In stock, ${quantity(left)} available",
                color = MaterialTheme.shopColors.inStock,
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Sizes(variants: List<Variant>, chosen: Variant, onChoose: (Variant) -> Unit) {
    Text("Choose a size", Modifier.padding(top = 22.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        variants.forEach { variant ->
            val on = variant == chosen
            val line = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Column(
                Modifier.widthIn(min = 116.dp).clip(MaterialTheme.shapes.medium)
                    .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background)
                    .border(2.dp, line, MaterialTheme.shapes.medium)
                    .selectable(on, role = Role.RadioButton) { onChoose(variant) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(variant.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (variant.availableStock > 0) rupees(variant.sellingPrice) else "Out of stock",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Facts(product: Product, variant: Variant) {
    val gst = if (product.gstRate > 0) "${quantity(product.gstRate)}%, included in the price" else "Exempt"
    val facts = listOfNotNull(
        "Pack size" to variant.name,
        variant.earliestExpiry?.let { "Best before" to "${longDate(it)} or later" },
        variant.maxPerOrder?.let { "Limit" to "${quantity(it)} per order" },
        "GST" to gst,
        "Item code" to variant.sku,
        variant.barcode?.let { "Barcode" to it },
    )
    Column(Modifier.padding(top = 20.dp)) {
        facts.forEach { (name, value) ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.semantics(mergeDescendants = true) {}.padding(vertical = 10.dp)) {
                Text(name, Modifier.width(112.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, Modifier.weight(1f))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
