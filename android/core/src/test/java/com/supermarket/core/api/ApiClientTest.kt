package com.supermarket.core.api

import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class ApiClientTest {
    private class Memory(var secret: String? = null) : SecretStore {
        override fun read() = secret
        override fun write(secret: String?) { this.secret = secret }
    }

    private val server = MockWebServer()
    private val store = Memory()
    private val refreshes = AtomicInteger()
    private lateinit var client: ApiClient
    private var answer: (RecordedRequest) -> MockResponse = { reply(404) }

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath.endsWith("/auth/refresh")) refreshes.incrementAndGet()
                return answer(request)
            }
        }
        server.start()
        client = ApiClient(server.url("/").toString(), store)
    }

    @After
    fun stop() = server.close()

    private fun reply(status: Int, body: String = "{}") = MockResponse.Builder().code(status).body(body).build()

    private fun tokens(n: Int, livesFor: Long = 600) = Tokens(
        accessToken = "access-$n",
        accessTokenExpiresAt = Instant.now().plusSeconds(livesFor).toString(),
        refreshToken = "refresh-$n",
        user = User("u1", "+919876543210"),
    )

    private fun json(tokens: Tokens) = reply(200, apiJson.encodeToString(tokens))
    private val RecordedRequest.isRefresh get() = url.encodedPath.endsWith("/auth/refresh")
    private val RecordedRequest.token get() = headers["Authorization"]
    private fun failure(call: suspend ShopApi.() -> Unit): ApiError =
        assertThrows(ApiError::class.java) { runBlocking { client.shop.call() } }

    @Test
    fun `renews an expiring token once, however many requests are waiting`() = runBlocking {
        client.session.signIn(tokens(1, livesFor = 1))
        answer = { if (it.isRefresh) json(tokens(2)) else if (it.token == "Bearer access-2") reply(200, "[]") else reply(500) }
        List(5) { async { client.shop.addresses() } }.awaitAll()
        assertEquals(1, refreshes.get())
    }

    @Test
    fun `tries again with a new token when the server refuses the old one`() = runBlocking {
        client.session.signIn(tokens(1))
        answer = { if (it.isRefresh) json(tokens(2)) else if (it.token == "Bearer access-2") reply(200, "[]") else reply(401) }
        assertEquals(emptyList<Address>(), client.shop.addresses())
    }

    @Test
    fun `signs out when the session has ended`() {
        client.session.signIn(tokens(1))
        answer = { reply(401, """{"code":"SESSION_ENDED","detail":"Sign in again."}""") }
        assertEquals("Sign in again.", failure { addresses() }.message)
        assertNull(client.session.state.value)
        assertNull(store.secret)
    }

    @Test
    fun `stays signed in when the server has a problem`() {
        client.session.signIn(tokens(1, livesFor = 1))
        answer = { reply(503, "<html>") }
        assertEquals(503, failure { addresses() }.status)
        assertEquals("refresh-1", client.session.state.value?.refreshToken)
    }

    @Test
    fun `does not come back to life when signed out during a renewal`() {
        client.session.signIn(tokens(1, livesFor = 1))
        answer = { if (it.isRefresh) json(tokens(2)).also { client.session.clear() } else reply(401) }
        failure { addresses() }
        assertNull(client.session.state.value)
    }

    @Test
    fun `remembers who is signed in`() {
        client.session.signIn(tokens(1))
        assertEquals("access-1", ApiClient(server.url("/").toString(), store).session.state.value?.accessToken)
    }

    @Test
    fun `explains which fields are wrong`() {
        answer = { reply(400, """{"code":"VALIDATION_FAILED","detail":"Check the form.","errors":[{"field":"phone","message":"must not be blank"}]}""") }
        assertEquals(mapOf("phone" to "Must not be blank"), failure { requestCode(PhoneRequest("")) }.fields)
    }

    @Test
    fun `says so when there is no connection`() {
        server.close()
        assertEquals(ApiError.OFFLINE, failure { store() }.code)
    }

    @Test
    fun `leaves out empty filters and repeats lists`() = runBlocking {
        answer = { reply(200, """{"items":[],"page":0,"size":24,"totalItems":0,"totalPages":0}""") }
        client.shop.products(q = "milk", brands = listOf("a", "b"), foodTypes = listOf(FoodType.VEG))
        assertEquals("q=milk&brand=a&brand=b&foodType=VEG&page=0&size=24", server.takeRequest().url.query)
    }

    @Test
    fun `reads a kind of banner it does not know as one without a link`() {
        val banner = apiJson.decodeFromString<Banner>("""{"id":"1","title":"New","image":{"url":"a","thumbnailUrl":"b"},"linkType":"VIDEO"}""")
        assertEquals(BannerLink.NONE, banner.linkType)
    }

    @Test
    fun `finds pictures relative to the API`() {
        assertEquals(server.url("/media/a.jpg").toString(), client.absolute("/media/a.jpg"))
        assertEquals("https://cdn.test/a.jpg", client.absolute("https://cdn.test/a.jpg"))
    }
}
