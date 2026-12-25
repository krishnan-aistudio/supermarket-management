package com.supermarket.customer.products

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import com.supermarket.core.R
import com.supermarket.core.api.Brand
import com.supermarket.core.api.Category
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.CheckRow
import com.supermarket.core.design.Notice
import com.supermarket.core.design.ShopField
import com.supermarket.core.design.ShopIcon
import com.supermarket.customer.common.ProductTile
import com.supermarket.customer.common.TileSkeleton
import com.supermarket.customer.common.shopViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductsScreen(
    title: String,
    category: String? = null,
    q: String? = null,
    brand: String? = null,
    offersOnly: Boolean = false,
    onBack: (() -> Unit)? = null,
    onSearch: () -> Unit,
    onProduct: (String) -> Unit,
) {
    val model = shopViewModel { client ->
        val start = ProductFilters(
            onOffer = offersOnly,
            sort = if (offersOnly) Sort.DISCOUNT else Sort.RELEVANCE,
            brands = setOfNotNull(brand),
        )
        ProductsViewModel(client.shop, createSavedStateHandle(), q, category, start)
    }
    val state by model.state.collectAsStateWithLifecycle()
    val chosen by model.category.collectAsStateWithLifecycle()
    var filtering by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(title, Modifier.semantics { heading() }, maxLines = 1, style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { if (onBack != null) IconButton(onBack) { ShopIcon(R.drawable.ic_arrow_left, "Back") } },
            actions = { IconButton(onSearch) { ShopIcon(R.drawable.ic_search, "Search") } },
        )
        state.parent?.takeIf { it.children.isNotEmpty() }?.let { InsideCategory(it, chosen, model::choose) }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.products == null) "" else products(state.total),
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SortMenu(state.filters.sort) { model.filter(state.filters.copy(sort = it)) }
            TextButton({ filtering = true }) {
                ShopIcon(R.drawable.ic_sliders_horizontal, modifier = Modifier.padding(end = 6.dp).size(18.dp))
                Text(if (state.filters.count > 0) "Filters (${state.filters.count})" else "Filters")
            }
        }
        ProductGrid(state, model, onProduct)
    }
    if (filtering) {
        FilterSheet(state.filters, state.brands, state.total.takeUnless { state.busy }, model::filter, model::clearFilters) { filtering = false }
    }
}

private fun products(count: Long) = if (count == 1L) "1 product" else "$count products"

@Composable
private fun ProductGrid(state: ProductsState, model: ProductsViewModel, onProduct: (String) -> Unit) {
    val products = state.products
    val error = state.error
    if (products == null && error != null) return Notice("Products did not load", error.message, action = "Try again", onAction = model::reload)
    if (products?.isEmpty() == true && !state.busy) {
        val filtered = state.filters.count > 0
        return Notice(
            "Nothing matches",
            if (filtered) "Try removing a filter." else "Check the spelling, or try a simpler word such as “rice”.",
            action = if (filtered) "Clear filters" else null,
            onAction = model::clearFilters,
        )
    }

    val grid = rememberLazyGridState()
    // Asks for the next page a few rows before the end.
    LaunchedEffect(grid, products?.size) {
        snapshotFlow { grid.layoutInfo.run { totalItemsCount > 0 && (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 6 } }
            .collect { nearEnd -> if (nearEnd) model.loadMore() }
    }
    LaunchedEffect(state.filters) { grid.scrollToItem(0) }
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp),
        Modifier.fillMaxSize().alpha(if (state.busy && products != null) 0.5f else 1f),
        grid,
        PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (products == null) return@LazyVerticalGrid items(8) { TileSkeleton() }
        items(products, { it.id }) { ProductTile(it, onProduct) }
        when {
            error != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                Notice("The rest did not load", error.message, action = "Try again", onAction = if (state.hasMore) model::loadMore else model::reload)
            }
            state.hasMore -> items(2) { TileSkeleton() }
        }
    }
}

@Composable
private fun InsideCategory(parent: Category, chosen: String?, onChoose: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        (listOf(parent.copy(name = "All")) + parent.children).forEach { category ->
            FilterChip(category.slug == chosen, { onChoose(category.slug) }, { Text(category.name) })
        }
    }
}

@Composable
private fun SortMenu(sort: Sort, onSort: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) { Text(sort.label) }
        DropdownMenu(open, { open = false }) {
            Sort.entries.forEach { choice ->
                DropdownMenuItem(
                    { Text(choice.label) },
                    onClick = { open = false; onSort(choice) },
                    trailingIcon = { if (choice == sort) ShopIcon(R.drawable.ic_check, "Chosen", Modifier.size(18.dp)) },
                )
            }
        }
    }
}

/** Each choice works at once, so the button at the bottom can say how many products are left. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(filters: ProductFilters, brands: List<Brand>, total: Long?, onFilter: (ProductFilters) -> Unit, onClear: () -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            CheckRow("In stock", filters.inStock, { onFilter(filters.copy(inStock = it)) })
            CheckRow("On offer", filters.onOffer, { onFilter(filters.copy(onOffer = it)) })
            GroupTitle("Diet")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DietFilter.entries.forEach { diet ->
                    val on = filters.diet == diet
                    FilterChip(on, { onFilter(filters.copy(diet = if (on) null else diet)) }, { Text(diet.label) })
                }
            }
            GroupTitle("Price")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PriceField("Lowest, ₹", filters.minPrice, Modifier.weight(1f)) { onFilter(filters.copy(minPrice = it)) }
                PriceField("Highest, ₹", filters.maxPrice, Modifier.weight(1f)) { onFilter(filters.copy(maxPrice = it)) }
            }
            if (brands.isNotEmpty()) {
                GroupTitle("Brand")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    brands.forEach { brand ->
                        val on = brand.slug in filters.brands
                        FilterChip(on, { onFilter(filters.copy(brands = if (on) filters.brands - brand.slug else filters.brands + brand.slug)) }, { Text(brand.name) })
                    }
                }
            }
        }
        Row(Modifier.navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            ActionButton("Clear", onClear, Modifier.weight(1f), quiet = true, enabled = filters.count > 0)
            ActionButton(if (total == null) "Show products" else "Show ${products(total)}", onClose, Modifier.weight(1.4f))
        }
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(text, Modifier.padding(top = 16.dp, bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun PriceField(label: String, value: Int?, modifier: Modifier, onChange: (Int?) -> Unit) {
    ShopField(
        label,
        value?.toString().orEmpty(),
        { text -> onChange(text.filter(Char::isDigit).toIntOrNull()) },
        modifier,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
        maxLength = 6,
    )
}
