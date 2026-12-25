package com.supermarket.delivery

import android.Manifest
import android.app.Application
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.supermarket.core.api.OrderStatus
import com.supermarket.core.design.SupermarketTheme
import com.supermarket.core.ui.LocalClient
import com.supermarket.delivery.api.AssignmentStatus
import com.supermarket.delivery.api.PartnerApi
import com.supermarket.delivery.api.PastDelivery
import com.supermarket.delivery.api.WorkDay
import com.supermarket.delivery.location.LocationSharing
import com.supermarket.delivery.location.tell
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A partner's day, with the real screens, view models and API client. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class WorkTest {
    private val store = FakeStore()
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(store).around(compose)

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun open(signedIn: Boolean = true) {
        if (signedIn) store.client.session.signIn(tokens)
        compose.setContent {
            CompositionLocalProvider(LocalClient provides store.client) { SupermarketTheme(dark = false) { DeliveryScreens() } }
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
    private fun until(patience: Long = 5_000, condition: () -> Boolean) = compose.waitUntil(patience) { compose.waitForIdle(); condition() }

    private fun locatable() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = app.getSystemService(LocationManager::class.java)
        shadowOf(manager).setLocationEnabled(true)
        manager.allProviders.forEach { shadowOf(manager).setProviderEnabled(it, true) }
        manager.allProviders.forEach { shadowOf(manager).simulateLocation(at(it)) }
    }

    private fun at(provider: String) = Location(provider).apply {
        latitude = 9.98
        longitude = 76.28
        accuracy = 6f
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    private fun accepted(status: OrderStatus) {
        runBlocking { store.client.session.signIn(tokens); store.client.service(PartnerApi::class.java).accept("a1") }
        store.partner = store.partner.copy(onDuty = true)
        store.assignment = store.assignment!!.copy(orderStatus = status)
    }

    /** The last thing asked of the service that shares the location: true to start, false to stop. */
    private fun sharing(): Boolean? {
        var last: Boolean? = null
        generateSequence { shadowOf(app).nextStartedService }.forEach { if (it.isSharing) last = true }
        generateSequence { shadowOf(app).nextStoppedService }.forEach { if (it.isSharing && last == null) last = false }
        return last
    }
    private val Intent.isSharing get() = component?.className == LocationSharing::class.java.name

    @Test
    fun `a partner signs in with a code`() {
        open(signedIn = false)
        see("Mobile number")
        compose.onNode(hasSetTextAction()).performTextInput("9876500001")
        tap("Send code")
        see("Enter your code")
        compose.onNode(hasSetTextAction()).performTextInput("123456")
        see("Rahul Das")
        see("You are offline")
    }

    @Test
    fun `someone who is not a partner is told so and can use another number`() {
        store.answers["GET /api/v1/delivery/me"] = { store.problem(403, "NOT_A_PARTNER", "Not a partner.") }
        open()
        see("This number does not deliver for us")
        tap("Use another number")
        see("Mobile number")
        assertNull(store.client.session.state.value)
    }

    @Test
    fun `going online needs location to be on, and tells where the partner starts`() {
        locatable()
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        manager.setLocationEnabled(false)
        open()
        tap("Go online")
        see("Turn on location on this phone first.")
        assertTrue(store.bodies("PUT /api/v1/delivery/duty").isEmpty())

        locatable()
        tap("Go online")
        see("You are online")
        val sent = store.bodies("PUT /api/v1/delivery/duty").single()
        assertTrue(sent, "\"onDuty\":true" in sent && "\"latitude\":9.98" in sent)
    }

    @Test
    fun `an offer is accepted, delivered with the customer's code, and the location shared only in between`() {
        locatable()
        store.partner = store.partner.copy(onDuty = true)
        store.assignment = offer
        open()
        see("Kaloor, 682031")
        see("Collect ₹90 in cash")
        see("You earn ₹35")
        // Whom to deliver to is nobody's business before that.
        compose.onNodeWithText("Asha Menon").assertDoesNotExist()
        assertTrue(sharing() != true)

        scrollAndTap("Accept")
        see("Collect from Test Store")
        until { sharing() == true }
        tap("I have the order")
        see("Asha Menon")
        see("Ring twice")
        tap("Start delivery")
        tap("Directions")
        val directions = shadowOf(compose.activity).nextStartedActivity.dataString!!
        assertTrue(directions, directions.startsWith("https://www.google.com/maps/dir/") && "destination=9.99%2C76.29" in directions)
        tap("Almost there")
        until { store.assignment?.orderStatus == OrderStatus.ARRIVING_SOON }
        tap("Hand over the order")

        see("Ask the customer for the delivery code.")
        compose.onNode(hasSetTextAction()).performTextInput("1111")
        compose.onNodeWithText("Finish delivery").assertIsNotEnabled()
        tap("I have received ₹90 in cash")
        compose.onNodeWithText("Finish delivery").assertIsEnabled()
        tap("Finish delivery")
        see("That is not the right code.")
        compose.onNode(hasSetTextAction()).performTextReplacement("4821")
        tap("Finish delivery")
        see("New deliveries appear here.")
        until { sharing() == false }
        assertTrue(store.bodies("POST /api/v1/delivery/assignments/a1/status").last().let { "\"code\":\"4821\"" in it && "\"cashCollected\":true" in it })
    }

    @Test
    fun `an offer can be declined, or be gone already`() {
        store.partner = store.partner.copy(onDuty = true)
        store.assignment = offer
        store.answers["POST /api/v1/delivery/assignments/a1/accept"] = {
            store.assignment = null
            store.problem(409, "OFFER_GONE", "This delivery is no longer available.")
        }
        open()
        scrollAndTap("Accept")
        see("This delivery is no longer available.")
        see("New deliveries appear here.")

        store.assignment = offer
        // The app asks for new offers every five seconds.
        until(patience = 20_000) { runCatching { compose.onNodeWithText("Decline").assertExists() }.isSuccess }
        scrollAndTap("Decline")
        see("New deliveries appear here.")
        assertNull(store.assignment)
    }

    @Test
    fun `a delivery that fails is reported with a reason`() {
        accepted(OrderStatus.OUT_FOR_DELIVERY)
        open()
        tap("Asha Menon")
        tap("I cannot deliver it")
        tap("The customer refused the order")
        tap("Report it")
        see("New deliveries appear here.")
        val sent = store.bodies("POST /api/v1/delivery/assignments/a1/status").single()
        assertTrue(sent, "\"status\":\"DELIVERY_FAILED\"" in sent && "\"reason\":\"The customer refused the order\"" in sent)
    }

    @Test
    fun `after too many wrong codes only the store can help`() {
        accepted(OrderStatus.ARRIVING_SOON)
        store.assignment = store.assignment!!.copy(codeLocked = true)
        open()
        tap("Asha Menon")
        tap("Hand over the order")
        see("There were too many wrong codes.")
        compose.onNodeWithText("Finish delivery").assertDoesNotExist()
        tap("Call the store")
        assertEquals("tel:+914842000000", shadowOf(compose.activity).nextStartedActivity.dataString)
    }

    @Test
    fun `location that was taken away can be allowed again during a delivery`() {
        accepted(OrderStatus.OUT_FOR_DELIVERY)
        open()
        see("Location is not allowed any more")
        assertTrue(sharing() != true)
        locatable()
        tap("Allow location")
        until { sharing() == true }
        compose.onNodeWithText("Allow location").assertDoesNotExist()
        assertTrue(store.bodies("PUT /api/v1/delivery/duty").isEmpty())
    }

    @Test
    fun `nobody goes offline with an order on board`() {
        accepted(OrderStatus.PICKED_UP)
        store.answers["PUT /api/v1/delivery/duty"] = { store.problem(409, "GOODS_ON_BOARD", "There is an order on the way.") }
        open()
        tap("Go offline")
        see("There is an order on the way.")
        press("Sign out")
        see("There is an order on the way.")
        assertTrue(store.client.session.state.value != null)
    }

    @Test
    fun `the day shows what was earned and the cash to bring back`() {
        store.answers["GET /api/v1/delivery/day"] = {
            store.ok(
                WorkDay(
                    LocalDate.now().toString(), 1, 1, 35.0, 90.0,
                    listOf(
                        PastDelivery("a1", "SM-1001", "Kaloor", AssignmentStatus.COMPLETED, "2026-12-25T10:00:00Z", earning = 35.0, cashCollected = 90.0),
                        PastDelivery("a2", "SM-1002", "Edappally", AssignmentStatus.FAILED, "2026-12-25T11:00:00Z", "Nobody is at home", cashCollected = 0.0),
                    ),
                ),
            )
        }
        open()
        press("Finished deliveries")
        see("Bring ₹90 in cash to the store.")
        see("SM-1001, Kaloor")
        see("Not delivered: Nobody is at home")
    }

    @Test
    fun `sending positions ends when the server says so, and survives a lost connection`() {
        store.client.session.signIn(tokens)
        val api = store.client.service(PartnerApi::class.java)
        fun tell() = runBlocking { api.tell(at("gps")) }
        assertFalse("nothing to deliver", tell())
        store.assignment = offer.copy(status = AssignmentStatus.ACCEPTED)
        assertTrue(tell())
        assertTrue(store.bodies("POST /api/v1/delivery/location").last().let { "\"latitude\":9.98" in it && "\"accuracyMetres\":6.0" in it })
        store.answers["POST /api/v1/delivery/location"] = { store.problem(503, "UNAVAILABLE", "Later.") }
        assertTrue(tell())
        store.answers["POST /api/v1/delivery/location"] = { store.problem(409, "OFF_DUTY", "Off duty.") }
        assertFalse(tell())
    }
}
