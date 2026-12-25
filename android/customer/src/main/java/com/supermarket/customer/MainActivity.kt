package com.supermarket.customer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import com.supermarket.core.api.PaymentProof
import com.supermarket.core.design.SupermarketTheme
import com.supermarket.core.ui.LocalClient
import com.supermarket.customer.orders.RazorpayPage

class MainActivity : ComponentActivity(), PaymentResultWithDataListener {
    /** The order that a push message is about, until it is on the screen. */
    private var messageOrder by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) messageOrder = intent.getStringExtra("orderId")
        val client = (application as CustomerApp).client
        setContent {
            CompositionLocalProvider(LocalClient provides client) {
                SupermarketTheme { CustomerNavigation(messageOrder) { messageOrder = null } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        messageOrder = intent.getStringExtra("orderId")
    }

    // Razorpay calls these on the activity that is behind its page.

    override fun onPaymentSuccess(paymentId: String?, data: PaymentData?) {
        val signature = data?.signature
        RazorpayPage.closed(if (paymentId != null && signature != null) PaymentProof(paymentId, signature) else null)
    }

    /** Also when the customer closes the page. It has told them why by then, and the order can still be paid. */
    override fun onPaymentError(code: Int, message: String?, data: PaymentData?) = RazorpayPage.closed(null)
}
