package com.supermarket.customer.orders

import android.app.Activity
import com.razorpay.Checkout
import com.supermarket.core.api.Order
import com.supermarket.core.api.PaymentProof
import com.supermarket.core.api.PaymentSession
import com.supermarket.core.api.User
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject

/**
 * Razorpay's own payment page. It answers to the activity that is there when it closes, which may not be the one that opened
 * it, so the open payment is kept here.
 */
object RazorpayPage {
    private class Open(val providerOrderId: String, val answer: CompletableDeferred<PaymentProof?> = CompletableDeferred())

    private var open: Open? = null

    /** Shows the page and waits for it. Null when it closed without a payment. */
    suspend fun show(activity: Activity, session: PaymentSession, order: Order, user: User?, store: String): PaymentProof? {
        // After a rotation the page is still there.
        val waiting = open?.takeIf { it.providerOrderId == session.providerOrderId && it.answer.isActive } ?: Open(session.providerOrderId).also {
            open = it
            Checkout().apply { setKeyID(session.key) }.open(activity, options(session, order, user, store))
        }
        return waiting.answer.await()
    }

    /** Called by the activity. */
    fun closed(proof: PaymentProof?) {
        open?.answer?.complete(proof)
        open = null
    }

    fun options(session: PaymentSession, order: Order, user: User?, store: String): JSONObject = JSONObject()
        .put("order_id", session.providerOrderId)
        .put("amount", session.amount)
        .put("currency", session.currency)
        .put("name", store)
        .put("description", "Order ${order.orderNumber}")
        .put("theme", JSONObject().put("color", "#7a1f4b"))
        .put("prefill", JSONObject().put("method", session.method.name.lowercase()).put("contact", user?.phone).put("email", user?.email))
        .apply {
            val left = order.payBefore?.let { Duration.between(Instant.now(), Instant.parse(it)).seconds } ?: return@apply
            put("timeout", left.coerceAtLeast(30))
        }
}
