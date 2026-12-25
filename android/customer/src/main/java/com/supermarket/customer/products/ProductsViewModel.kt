package com.supermarket.customer.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.ApiError
import com.supermarket.core.api.Brand
import com.supermarket.core.api.Category
import com.supermarket.core.api.ProductCard
import com.supermarket.core.api.ShopApi
import com.supermarket.core.api.apiJson
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.load
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProductsState(
    val filters: ProductFilters,
    /** Null until the first page is here. */
    val products: List<ProductCard>? = null,
    val total: Long = 0,
    val hasMore: Boolean = false,
    /** Loading the first page, for new filters. */
    val busy: Boolean = true,
    val error: ApiError? = null,
    val brands: List<Brand> = emptyList(),
    /** The category that holds the others to choose from: this one, or the one above it. */
    val parent: Category? = null,
)

/** A category, a search, a brand or all offers: the same list with a different [start]. */
class ProductsViewModel(
    private val shop: ShopApi,
    private val saved: SavedStateHandle,
    private val q: String? = null,
    category: String? = null,
    private val start: ProductFilters = ProductFilters(),
) : ViewModel() {
    private val current = MutableStateFlow(ProductsState(saved.get<String>(FILTERS)?.let { apiJson.decodeFromString(it) } ?: start))
    val state: StateFlow<ProductsState> = current.asStateFlow()

    /** The chosen category. Moving to one inside it keeps the filters. */
    private val chosen = MutableStateFlow(saved.get<String>(CATEGORY) ?: category)
    val category: StateFlow<String?> = chosen.asStateFlow()

    private var request: Job? = null
    private var fetching = false
    private var nextPage = 0

    init {
        reload()
        loadChoices()
    }

    fun filter(filters: ProductFilters) {
        if (filters == current.value.filters) return
        saved[FILTERS] = apiJson.encodeToString(filters)
        current.update { it.copy(filters = filters) }
        reload()
    }

    fun clearFilters() = filter(start.copy(sort = current.value.filters.sort))

    fun choose(category: String) {
        if (category == chosen.value) return
        saved[CATEGORY] = category
        chosen.value = category
        // Another category has other brands.
        val filters = current.value.filters.copy(brands = emptySet())
        saved[FILTERS] = apiJson.encodeToString(filters)
        current.update { it.copy(filters = filters, brands = emptyList()) }
        reload()
        loadChoices()
    }

    fun reload() {
        nextPage = 0
        current.update { it.copy(busy = true, error = null) }
        fetch()
    }

    fun loadMore() {
        val now = current.value
        if (now.hasMore && !now.busy && !fetching) fetch()
    }

    private fun fetch() {
        val page = nextPage
        val filters = current.value.filters
        // A reply for older filters must not replace the newer list.
        request?.cancel()
        fetching = true
        request = viewModelScope.launch {
            val result = load {
                shop.products(
                    q = q,
                    category = chosen.value,
                    brands = filters.brands.toList(),
                    minPrice = filters.minPrice,
                    maxPrice = filters.maxPrice,
                    inStock = true.takeIf { filters.inStock },
                    onOffer = true.takeIf { filters.onOffer },
                    foodTypes = filters.diet?.foodTypes.orEmpty(),
                    sort = filters.sort.name.takeIf { filters.sort != Sort.RELEVANCE },
                    page = page,
                )
            }
            // Before the new state shows, because whoever sees it may ask for more at once.
            fetching = false
            when (result) {
                is Load.Ready -> {
                    nextPage = page + 1
                    current.update { state ->
                        val before = if (page == 0) emptyList() else state.products.orEmpty()
                        state.copy(
                            // Stock changes between two pages can move a product, and the list needs each one once.
                            products = (before + result.value.items).distinctBy { it.id },
                            total = result.value.totalItems,
                            hasMore = nextPage < result.value.totalPages,
                            busy = false,
                            error = null,
                        )
                    }
                }
                is Load.Failed -> current.update { it.copy(busy = false, error = result.error) }
                Load.Busy -> Unit
            }
        }
    }

    /** Without these the list still works, so a failure is not worth an error. */
    private fun loadChoices() {
        val slug = chosen.value
        viewModelScope.launch {
            load { shop.brands(slug) }.ready?.let { brands -> if (chosen.value == slug) current.update { it.copy(brands = brands) } }
        }
        if (slug != null && current.value.parent == null) {
            viewModelScope.launch {
                val all = load { shop.categories() }.ready.orEmpty()
                current.update { it.copy(parent = all.find { c -> c.slug == slug || c.children.any { child -> child.slug == slug } }) }
            }
        }
    }

    private companion object {
        const val FILTERS = "filters"
        const val CATEGORY = "category"
    }
}
