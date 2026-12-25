package com.supermarket.customer

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.supermarket.core.api.Address
import com.supermarket.core.api.Cart
import com.supermarket.core.api.CartCoupon
import com.supermarket.core.api.CartDelivery
import com.supermarket.core.api.CartLine
import com.supermarket.core.api.CheckoutOptions
import com.supermarket.core.api.Courier
import com.supermarket.core.api.DeliveryDay
import com.supermarket.core.api.DeliverySlot
import com.supermarket.core.api.DeliveryTime
import com.supermarket.core.api.DeliveryType
import com.supermarket.core.api.GeoPoint
import com.supermarket.core.api.Issue
import com.supermarket.core.api.IssueStatus
import com.supermarket.core.api.IssueType
import com.supermarket.core.api.ItemPreview
import com.supermarket.core.api.LineProblem
import com.supermarket.core.api.Order
import com.supermarket.core.api.OrderAddress
import com.supermarket.core.api.OrderLine
import com.supermarket.core.api.OrderStatus
import com.supermarket.core.api.OrderSummary
import com.supermarket.core.api.Page
import com.supermarket.core.api.PaymentMethod
import com.supermarket.core.api.PaymentProof
import com.supermarket.core.api.PaymentSession
import com.supermarket.core.api.PaymentStatus
import com.supermarket.core.api.PersonalHome
import com.supermarket.core.api.ReorderResult
import com.supermarket.core.api.TimelineEntry
import com.supermarket.core.api.Tracking
import com.supermarket.core.api.VehicleType
import com.supermarket.core.api.apiJson
import com.supermarket.core.design.SupermarketTheme
import com.supermarket.core.ui.LocalClient
import com.supermarket.customer.orders.RazorpayPage
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import mockwebserver3.MockResponse
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** From the cart to the invoice, with the real screens, view models and API client. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class OrderingTest {
    private val shop = FakeShop()
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(shop).around(compose)

    /** What the made-up server has in the cart. */
    private var count = 0.0
    private var order = placed

    @Before
    fun fill() {
        shop.answer("GET /api/v1/customers/me/addresses", listOf(home))
        shop.answers["GET /api/v1/cart"] = { shop.ok(cartOf(count)) }
        shop.answers["PUT /api/v1/cart/items/MLK-500"] = {
            count = Regex("[\\d.]+").find(it.body!!.utf8())!!.value.toDouble()
            shop.ok(cartOf(count))
        }
        shop.answer("GET /api/v1/checkout/options", options)
        shop.answers["GET /api/v1/orders/o1"] = { shop.ok(order) }
        shop.answer("GET /api/v1/orders/my-orders", Page(listOf(summary), 0, 1, 1))
    }

    private fun open(signedIn: Boolean = true) {
        if (signedIn) shop.client.session.signIn(tokensFor(asha))
        compose.setContent {
            CompositionLocalProvider(LocalClient provides shop.client) { SupermarketTheme(dark = false) { CustomerNavigation() } }
        }
    }

    private fun see(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)
    private fun tap(text: String) { see(text); compose.onNodeWithText(text).performClick() }
    private fun scrollAndTap(text: String) { see(text); compose.onNodeWithText(text).performScrollTo().performClick() }
    private fun press(description: String) {
        compose.waitUntilAtLeastOneExists(hasContentDescription(description), 5_000)
        compose.onNodeWithContentDescription(description).performClick()
    }
    /** Lets the app work while it waits. */
    private fun until(condition: () -> Boolean) = compose.waitUntil(5_000) { compose.waitForIdle(); condition() }
    private fun sent(name: String) = shop.named(name).last().body!!.utf8()

    private fun openCheckout() {
        count = 2.0
        open()
        tap("Cart")
        scrollInCart("Go to checkout")
        until { runCatching { compose.onNodeWithText("Go to checkout").assertIsEnabled() }.isSuccess }
        tap("Go to checkout")
    }

    private fun scrollInCart(text: String) {
        compose.waitUntilAtLeastOneExists(hasScrollToNodeAction(), 5_000)
        see("Full cream milk")
        until { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text)) }.isSuccess }
    }

    private fun openOrder() {
        open()
        tap("Account")
        tap("Orders")
        see("SM-1001")
        compose.onNodeWithText("SM-1001", substring = true).performClick()
        see("Placed ")
    }

    @Test
    fun `a visitor who adds something is asked to sign in`() {
        open(signedIn = false)
        press("Add Orange, 500 ml to cart")
        see("Mobile number")
        assertTrue(shop.named("PUT /api/v1/cart/items/MLK-500").isEmpty())
    }

    @Test
    fun `products are added, counted and taken out in the cart`() {
        shop.answer("GET /api/v1/home/personal", PersonalHome(emptyList(), emptyList(), emptyList()))
        shop.answer("GET /api/v1/products/orange", milk)
        open()
        tap("Orange")
        press("Add Full cream milk, 500 ml to cart")
        press("One more Full cream milk, 500 ml")
        compose.waitUntilAtLeastOneExists(hasContentDescription("2 in cart"), 5_000)
        until { count == 2.0 }
        press("Back")
        tap("Cart")
        see("Free")
        press("Take Full cream milk, 500 ml out of the cart")
        see("Your cart is empty")
        assertEquals(0.0, count, 0.0)
    }

    @Test
    fun `a line with a problem says so and blocks the checkout`() {
        val line = cartOf(5.0).items.single().copy(availableStock = 3.0, problem = LineProblem.NOT_ENOUGH_STOCK)
        shop.answers["GET /api/v1/cart"] = {
            shop.ok(if (count == 3.0) cartOf(3.0) else cartOf(5.0).copy(items = listOf(line), canCheckout = false))
        }
        open()
        tap("Cart")
        see("Only 3 left")
        scrollInCart("Go to checkout")
        compose.onNodeWithText("Go to checkout").assertIsNotEnabled()
        tap("Change to 3")
        compose.waitUntilAtLeastOneExists(hasContentDescription("3 in cart"), 5_000)
    }

    @Test
    fun `a wrong coupon is explained, and a good one takes money off`() {
        count = 2.0
        shop.answers["POST /api/v1/cart/coupon"] = { shop.problem(400, "COUPON_UNKNOWN", "There is no such coupon.") }
        open()
        tap("Cart")
        scrollInCart("Coupon code")
        compose.onNode(hasSetTextAction()).performTextInput("NILA10")
        tap("Apply coupon")
        see("There is no such coupon.")
        val cheaper = cartOf(2.0).copy(coupon = CartCoupon("NILA10", "10% off", 6.0), discount = 6.0, total = 54.0)
        shop.answer("POST /api/v1/cart/coupon", cheaper)
        shop.answer("GET /api/v1/cart", cheaper)
        tap("Apply coupon")
        scrollInCart("Coupon NILA10")
        see("₹54")
    }

    @Test
    fun `an order paid in cash is placed once, also when the first answer is lost`() {
        openCheckout()
        see("Choose a delivery time.")
        compose.onNodeWithText("Place order").assertIsNotEnabled()
        scrollAndTap("4 pm to 6 pm")
        scrollAndTap("Cash on delivery")
        shop.answers["POST /api/v1/orders"] = { shop.problem(503, "UNAVAILABLE", "Try again in a moment.") }
        tap("Place order")
        see("Try again in a moment.")
        shop.answers["POST /api/v1/orders"] = { shop.ok(order) }
        tap("Place order")
        see("Thank you. We have your order.")
        val tries = shop.named("POST /api/v1/orders")
        assertEquals(2, tries.size)
        assertEquals(1, tries.map { it.headers["Idempotency-Key"] }.distinct().size)
        val body = tries.last().body!!.utf8()
        assertTrue(body, "\"slotId\":\"s2\"" in body && "\"paymentMethod\":\"COD\"" in body && "\"expectedTotal\":60.0" in body)
    }

    @Test
    fun `a slot that filled up meanwhile must be chosen again`() {
        openCheckout()
        scrollAndTap("4 pm to 6 pm")
        scrollAndTap("Cash on delivery")
        shop.answers["POST /api/v1/orders"] = { shop.problem(409, "SLOT_FULL", "This delivery time is now full.") }
        tap("Place order")
        see("This delivery time is now full.")
        see("Choose a delivery time.")
    }

    @Test
    fun `an address outside the area cannot be ordered to`() {
        shop.answer("GET /api/v1/checkout/options", CheckoutOptions(delivers = false, onlinePayment = true))
        openCheckout()
        see("We do not deliver to 682031 yet.")
        compose.onNodeWithText("Place order").assertIsNotEnabled()
    }

    @Test
    fun `a UPI payment that fails can be tried again`() {
        order = placed.copy(paymentMethod = PaymentMethod.UPI, payBefore = Instant.now().plusSeconds(900).toString())
        shop.answers["POST /api/v1/orders"] = { shop.ok(order) }
        shop.answer("POST /api/v1/orders/o1/payment", PaymentSession("SIMULATOR", "none", "sim_1", 6000, "INR", PaymentMethod.UPI))
        shop.answers["POST /api/v1/payments/simulator/sim_1"] = { shop.problem(409, "PAYMENT_DECLINED", "The bank said no.") }
        shop.answers["POST /api/v1/orders/o1/payment/confirm"] = {
            order = order.copy(payBefore = null, paymentStatus = PaymentStatus.PAID)
            shop.ok(order)
        }
        openCheckout()
        scrollAndTap("4 pm to 6 pm")
        scrollAndTap("UPI")
        tap("Pay ₹60")
        see("Pretend payment")
        tap("Payment fails")
        see("The bank said no.")
        shop.answer("POST /api/v1/payments/simulator/sim_1", PaymentProof("pay_1", "signed"))
        tap("Payment works")
        see("UPI, paid")
        assertTrue("\"signature\":\"signed\"" in sent("POST /api/v1/orders/o1/payment/confirm"))
    }

    @Test
    fun `an order can be cancelled with a reason`() {
        shop.answers["POST /api/v1/orders/o1/cancel"] = {
            order = placed.copy(status = OrderStatus.CANCELLED, canCancel = false, cancellationReason = "I ordered by mistake")
            shop.ok(order)
        }
        openOrder()
        tap("Cancel order")
        tap("Yes, cancel it")
        see("Reason: I ordered by mistake")
        compose.onNodeWithText("Cancel order").assertDoesNotExist()
    }

    @Test
    fun `a damaged product is reported`() {
        order = delivered
        shop.answers["POST /api/v1/orders/o1/issues"] = {
            order = delivered.copy(issues = listOf(Issue("i1", "Full cream milk", IssueType.DAMAGED, 2.0, IssueStatus.OPEN)))
            shop.ok(order)
        }
        openOrder()
        tap("Report a problem")
        scrollAndTap("Damaged")
        tap("Send report")
        see("Full cream milk: damaged (2)")
        val body = sent("POST /api/v1/orders/o1/issues")
        assertTrue(body, "name=\"report\"" in body && "{\"problems\":[{\"itemId\":\"i\",\"type\":\"DAMAGED\",\"quantity\":2.0}]}" in body)
    }

    @Test
    fun `ordering again fills the cart and names what is gone`() {
        shop.answers["POST /api/v1/orders/o1/reorder"] = { count = 2.0; shop.ok(ReorderResult(listOf("Brown bread"))) }
        openOrder()
        tap("Order again")
        see("Not available now: Brown bread")
        compose.waitUntilAtLeastOneExists(hasContentDescription("2 in cart"), 5_000)
    }

    @Test
    fun `the invoice is fetched and handed to a PDF app`() {
        order = delivered
        shop.answers["GET /api/v1/orders/o1/invoice"] = { MockResponse.Builder().body("%PDF-1.7").build() }
        openOrder()
        tap("Invoice")
        lateinit var intent: Intent
        until { shadowOf(compose.activity).nextStartedActivity?.also { intent = it } != null }
        assertEquals("application/pdf", intent.type)
        val text = compose.activity.contentResolver.openInputStream(intent.data!!)!!.use { it.readBytes().decodeToString() }
        assertEquals("%PDF-1.7", text)
    }

    @Test
    fun `an order on its way shows the partner, the way left and the delivery code`() {
        order = placed.copy(status = OrderStatus.OUT_FOR_DELIVERY, canCancel = false)
        var tracking = Tracking(
            "o1", OrderStatus.OUT_FOR_DELIVERY, "Test Store", GeoPoint(9.97, 76.27), GeoPoint(9.99, 76.29),
            Courier("Rahul Das", "+919876500001", vehicleType = VehicleType.SCOOTER, registrationNumber = "KL07AB1234"),
            GeoPoint(9.98, 76.28), "2026-12-25T10:00:00Z", distanceKm = 2.4, estimatedArrivalAt = "2026-12-25T10:30:00Z", deliveryCode = "4821",
        )
        shop.answers["GET /api/v1/delivery/o1/tracking"] = { shop.ok(tracking) }
        val hello = CompletableDeferred<String>()
        lateinit var server: WebSocket
        shop.answers["GET /api/v1/live/tracking"] = {
            MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    server = webSocket
                    hello.complete(text)
                }
            }).build()
        }
        openOrder()
        see("2.4 km to go")
        see("4821")
        see("Scooter, KL07AB1234")
        compose.onNodeWithText("Call").performScrollTo().performClick()
        assertEquals("tel:+919876500001", shadowOf(compose.activity).nextStartedActivity.dataString)

        until { hello.isCompleted }
        assertEquals("""{"token":"access","orderId":"o1"}""", hello.getCompleted())
        server.send(apiJson.encodeToString(tracking.copy(distanceKm = 0.8)))
        see("0.8 km to go")

        order = delivered
        tracking = Tracking("o1", OrderStatus.DELIVERED, "Test Store", GeoPoint(9.97, 76.27))
        server.send(apiJson.encodeToString(tracking))
        until { compose.onAllNodesWithText("4821").fetchSemanticsNodes().isEmpty() }
        see("Report a problem")
    }

    @Test
    fun `Razorpay gets what it needs`() {
        val waiting = placed.copy(payBefore = Instant.now().plusSeconds(600).toString())
        val options = RazorpayPage.options(PaymentSession("RAZORPAY", "rzp_test", "order_1", 6000, "INR", PaymentMethod.UPI), waiting, asha, "Test Store")
        assertEquals("order_1", options.getString("order_id"))
        assertEquals(6000, options.getInt("amount"))
        assertEquals("upi", options.getJSONObject("prefill").getString("method"))
        assertEquals("+919876543210", options.getJSONObject("prefill").getString("contact"))
        assertTrue(options.getInt("timeout") in 580..600)
    }

    private companion object {
        val home = Address("a1", "Home", "Asha Menon", "+919876543210", "12 Lake View", city = "Kochi", state = "Kerala", pincode = "682031", isDefault = true)

        val options = CheckoutOptions(
            delivers = true, standardFee = 30.0, freeDeliveryThreshold = 499.0, expressFee = 60.0, onlinePayment = true,
            slots = listOf(
                DeliveryDay("2030-01-05", listOf(DeliverySlot("s1", "09:00:00", "11:30:00", true), DeliverySlot("s2", "16:00:00", "18:00:00", false))),
            ),
        )

        fun cartOf(count: Double): Cart {
            val total = 30 * count
            val line = CartLine("MLK-500", "milk", "Full cream milk", "500 ml", quantity = count, availableStock = 40.0, unitPrice = 30.0, lineTotal = total)
            return Cart(
                if (count > 0) listOf(line) else emptyList(), 36 * count, total,
                discount = 0.0, delivery = CartDelivery(0.0, 0.0, 0.0), taxTotal = 0.0, total = total, canCheckout = count > 0,
            )
        }

        val placed = Order(
            "o1", "SM-1001", "2026-12-25T05:00:00Z", OrderStatus.ORDER_PLACED, PaymentMethod.COD, PaymentStatus.PENDING,
            delivery = DeliveryTime(DeliveryType.STANDARD, "2030-01-05", "16:00:00", "18:00:00"),
            address = OrderAddress("Asha Menon", "12 Lake View", city = "Kochi", state = "Kerala", pincode = "682031"),
            items = listOf(OrderLine("i", "milk", "Full cream milk", "500 ml", quantity = 2.0, unitPrice = 30.0, discount = 0.0, lineTotal = 60.0)),
            itemsTotal = 60.0, discount = 0.0, deliveryFee = 0.0, taxTotal = 0.0, total = 60.0,
            timeline = listOf(TimelineEntry(OrderStatus.ORDER_PLACED, "2026-12-25T05:00:00Z")),
            canCancel = true, canReportIssue = false,
        )
        val delivered = placed.copy(
            status = OrderStatus.DELIVERED, paymentStatus = PaymentStatus.PAID, invoiceNumber = "INV2627-000001", canCancel = false, canReportIssue = true,
        )
        val summary = OrderSummary("o1", "SM-1001", "2026-12-25T05:00:00Z", OrderStatus.ORDER_PLACED, false, 60.0, 1, listOf(ItemPreview("Full cream milk")))
    }
}
