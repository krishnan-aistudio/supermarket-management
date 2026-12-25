package com.supermarket.customer

import androidx.lifecycle.SavedStateHandle
import com.supermarket.customer.products.DietFilter
import com.supermarket.customer.products.ProductFilters
import com.supermarket.customer.products.ProductsState
import com.supermarket.customer.products.ProductsViewModel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProductsViewModelTest {
    @get:Rule val shop = FakeShop()

    @Before fun useThisThread() = Dispatchers.setMain(Dispatchers.Unconfined)
    @After fun reset() = Dispatchers.resetMain()

    private fun ProductsViewModel.waitUntil(ready: (ProductsState) -> Boolean) = runBlocking { withTimeout(5_000) { state.first(ready) } }
    private fun ProductsState.names() = products?.map { it.name }

    @Test
    fun `adds pages, and shows a product that moved between them once`() {
        shop.answers["GET /api/v1/products"] = {
            if (it.url.queryParameter("page") == "0") shop.ok(page(card("Rice"), card("Milk"), pages = 2))
            else shop.ok(page(card("Milk"), card("Salt"), page = 1, pages = 2))
        }
        val model = ProductsViewModel(shop.client.shop, SavedStateHandle())
        model.waitUntil { it.names() == listOf("Rice", "Milk") }
        model.loadMore()
        val end = model.waitUntil { it.names() == listOf("Rice", "Milk", "Salt") }
        assertEquals(false, end.hasMore)
    }

    @Test
    fun `a slow reply for old filters does not replace the new list`() {
        shop.answers["GET /api/v1/products"] = {
            if (it.url.queryParameter("inStock") == "true") shop.ok(page(card("New")))
            else shop.ok(page(card("Old"))).newBuilder().headersDelay(400, TimeUnit.MILLISECONDS).build()
        }
        val model = ProductsViewModel(shop.client.shop, SavedStateHandle())
        model.filter(ProductFilters(inStock = true))
        model.waitUntil { !it.busy }
        Thread.sleep(600)
        assertEquals(listOf("New"), model.state.value.names())
    }

    @Test
    fun `sends filters, and keeps them when Android restarts the app`() {
        val saved = SavedStateHandle()
        ProductsViewModel(shop.client.shop, saved, category = "dairy").filter(ProductFilters(diet = DietFilter.VEGETARIAN, maxPrice = 99))
        val model = ProductsViewModel(shop.client.shop, saved, category = "dairy")
        model.waitUntil { !it.busy }
        val sent = shop.named("GET /api/v1/products").last().url
        assertEquals("dairy", sent.queryParameter("category"))
        assertEquals("99", sent.queryParameter("maxPrice"))
        assertEquals(listOf("VEGAN", "VEG"), sent.queryParameterValues("foodType"))
    }

    @Test
    fun `keeps the list when the next page fails, and can try again`() {
        shop.answers["GET /api/v1/products"] = {
            if (it.url.queryParameter("page") == "0") shop.ok(page(card("Rice"), pages = 2)) else shop.problem(503, "UNAVAILABLE", "Try later.")
        }
        val model = ProductsViewModel(shop.client.shop, SavedStateHandle())
        model.waitUntil { it.products != null }
        model.loadMore()
        val state = model.waitUntil { it.error != null }
        assertEquals(listOf("Rice"), state.names())
        shop.answer("GET /api/v1/products", page(card("Salt"), page = 1, pages = 2))
        model.loadMore()
        assertNotNull(model.waitUntil { it.names() == listOf("Rice", "Salt") && it.error == null })
    }
}
