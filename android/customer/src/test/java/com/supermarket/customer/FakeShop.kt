package com.supermarket.customer

import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.CategoryRef
import com.supermarket.core.api.Challenge
import com.supermarket.core.api.FoodType
import com.supermarket.core.api.Home
import com.supermarket.core.api.Page
import com.supermarket.core.api.PersonalHome
import com.supermarket.core.api.Product
import com.supermarket.core.api.ProductCard
import com.supermarket.core.api.SecretStore
import com.supermarket.core.api.Store
import com.supermarket.core.api.Tokens
import com.supermarket.core.api.User
import com.supermarket.core.api.Variant
import com.supermarket.core.api.apiJson
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.rules.ExternalResource

/** Stands in for the backend. Answers are named like "GET /api/v1/home"; anything unnamed answers 404. */
class FakeShop : ExternalResource() {
    private val server = MockWebServer()
    val answers = mutableMapOf<String, (RecordedRequest) -> MockResponse>()
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    lateinit var client: ApiClient
        private set

    override fun before() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return answers["${request.method} ${request.url.encodedPath}"]?.invoke(request) ?: problem(404, "NOT_FOUND", "Not found.")
            }
        }
        server.start()
        client = ApiClient(server.url("/").toString(), object : SecretStore {
            private var secret: String? = null
            override fun read() = secret
            override fun write(secret: String?) { this.secret = secret }
        })
        answer("GET /api/v1/store", Store("Test Store", "1 Main Road", "Kochi", "682031", 9.97, 76.27))
        answer("GET /api/v1/home", Home(emptyList(), emptyList(), listOf(card("Orange")), listOf(card("Bread"))))
        answer("GET /api/v1/home/personal", PersonalHome(listOf(card("Basmati rice")), emptyList(), emptyList()))
        answer("GET /api/v1/products", page(card("Butter")))
    }

    override fun after() = server.close()

    inline fun <reified T> answer(name: String, body: T) {
        answers[name] = { ok(body) }
    }

    inline fun <reified T> ok(body: T): MockResponse = MockResponse.Builder().body(apiJson.encodeToString(body)).build()

    fun problem(status: Int, code: String, detail: String): MockResponse =
        MockResponse.Builder().code(status).body("""{"code":"$code","detail":"$detail"}""").build()

    fun named(name: String) = requests.filter { "${it.method} ${it.url.encodedPath}" == name }
}

val asha = User("u1", "+919876543210", "Asha Menon")
val challenge = Challenge("ch1", 30)

fun tokensFor(user: User, newAccount: Boolean = false) =
    Tokens("access", Instant.now().plusSeconds(900).toString(), "refresh", newAccount, user)

fun variant(sku: String = "MLK-500", name: String = "500 ml", stock: Double = 40.0) =
    Variant(sku, sku, name, "ML", 500.0, 36.0, 30.0, 16, stock)

fun card(name: String, id: String = name) = ProductCard(id, name.lowercase(), name, FoodType.VEG, null, true, listOf(variant()))

fun page(vararg items: ProductCard, page: Int = 0, pages: Int = 1) = Page(items.toList(), page, items.size.toLong() * pages, pages)

val milk = Product(
    id = "p1", slug = "milk", name = "Full cream milk", category = CategoryRef("Dairy", "dairy"), foodType = FoodType.VEG, gstRate = 0.0,
    variants = listOf(variant(), variant("MLK-1L", "1 L", stock = 0.0)),
)
