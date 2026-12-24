package com.supermarket.customer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.supermarket.core.api.Address
import com.supermarket.core.design.SupermarketTheme
import com.supermarket.customer.common.LocalClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Uses the real screens, view models and API client. Only the server is made up. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ShoppingTest {
    private val shop = FakeShop()
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(shop).around(compose)

    private fun open() = compose.setContent {
        CompositionLocalProvider(LocalClient provides shop.client) { SupermarketTheme(dark = false) { CustomerNavigation() } }
    }

    private fun see(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)
    private fun tap(text: String) { see(text); compose.onNodeWithText(text).performClick() }
    private fun type(label: String, text: String) {
        val field = hasSetTextAction() and hasText(label)
        compose.waitUntilAtLeastOneExists(field, 5_000)
        compose.onNode(field).performTextInput(text)
    }

    @Test
    fun `a visitor opens a product and chooses a size`() {
        shop.answer("GET /api/v1/products/orange", milk)
        open()
        tap("Orange")
        see("In stock, 40 available")
        see("₹60 per litre")
        tap("1 L")
        see("MLK-1L")
        compose.onNodeWithText("In stock, 40 available").assertDoesNotExist()
        assertTrue(shop.named("GET /api/v1/home/personal").isEmpty())
    }

    @Test
    fun `a new customer signs up with a code and a name, and gets a personal home`() {
        shop.answer("POST /api/v1/auth/request-otp", challenge)
        shop.answer("POST /api/v1/auth/verify-otp", tokensFor(asha.copy(fullName = null), newAccount = true))
        shop.answer("PATCH /api/v1/users/me", asha)
        open()
        tap("Account")
        tap("Sign in or join")
        type("Mobile number", "9876543210")
        tap("Send code")
        type("6-digit code", "123456")
        type("Full name", "Asha Menon")
        tap("Start shopping")
        see("Hello, Asha")
        tap("Home")
        see("Buy again")
        see("Basmati rice")
    }

    @Test
    fun `says why a code was refused`() {
        shop.answer("POST /api/v1/auth/request-otp", challenge)
        shop.answers["POST /api/v1/auth/verify-otp"] = { shop.problem(400, "OTP_INVALID", "That code is not right.") }
        open()
        tap("Account")
        tap("Sign in or join")
        compose.onNodeWithText("Send code").assertIsNotEnabled()
        type("Mobile number", "9876543210")
        tap("Send code")
        type("6-digit code", "000000")
        see("That code is not right.")
        assertNull(shop.client.session.state.value)
    }

    @Test
    fun `search suggests products and lists the results`() {
        open()
        tap("Search for milk, tomatoes, soap…")
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), 5_000)
        compose.onNode(hasSetTextAction()).performTextInput("but")
        see("Butter")
        assertEquals("but", shop.named("GET /api/v1/products").last().url.queryParameter("q"))
    }

    @Test
    fun `when the shop cannot load, it says so and tries again`() {
        val works = shop.answers.getValue("GET /api/v1/home")
        shop.answers["GET /api/v1/home"] = { shop.problem(503, "UNAVAILABLE", "The store is resting.") }
        open()
        see("The store is resting.")
        shop.answers["GET /api/v1/home"] = works
        tap("Try again")
        see("Orange")
    }

    @Test
    fun `a customer adds an address`() {
        shop.client.session.signIn(tokensFor(asha))
        val home = Address("a1", "Home", "Asha Menon", "+919876543210", "12 Lake View", city = "Kochi", state = "Kerala", pincode = "682031", isDefault = true)
        var saved = emptyList<Address>()
        shop.answers["GET /api/v1/customers/me/addresses"] = { shop.ok(saved) }
        shop.answers["POST /api/v1/customers/me/addresses"] = { saved = listOf(home); shop.ok(home) }
        open()
        tap("Account")
        tap("Addresses")
        tap("Add address")
        type("Name this address, such as Home", "Home")
        type("Flat, house and street", "12 Lake View")
        type("PIN code", "682031")
        type("City", "Kochi")
        compose.onNodeWithText("State").performScrollTo().performClick()
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Goa"))).performScrollToNode(hasText("Kerala"))
        compose.onNodeWithText("Kerala").performClick()
        compose.onNodeWithText("Save address").performScrollTo().performClick()
        see("12 Lake View, Kochi, Kerala 682031")
        val sent = shop.named("POST /api/v1/customers/me/addresses").single().body!!.utf8()
        assertTrue(sent, "\"recipientName\":\"Asha Menon\"" in sent && "landmark" !in sent)
    }

    @Test
    fun `signing out works without the server and hides personal rows`() {
        shop.client.session.signIn(tokensFor(asha))
        shop.answers["POST /api/v1/auth/logout"] = { shop.problem(503, "UNAVAILABLE", "Try later.") }
        open()
        see("Buy again")
        tap("Account")
        tap("Sign out")
        see("Sign in or join")
        assertNull(shop.client.session.state.value)
        tap("Home")
        see("Orange")
        compose.onNodeWithText("Buy again").assertDoesNotExist()
    }
}
