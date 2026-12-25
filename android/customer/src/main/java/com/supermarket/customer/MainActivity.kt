package com.supermarket.customer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import com.supermarket.core.api.PaymentProof
import com.supermarket.core.design.SupermarketTheme
import com.supermarket.customer.common.LocalClient
import com.supermarket.customer.orders.RazorpayPage

class MainActivity : ComponentActivity(), PaymentResultWithDataListener {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val client = (application as CustomerApp).client
        setContent {
            CompositionLocalProvider(LocalClient provides client) {
                SupermarketTheme { CustomerNavigation() }
            }
        }
    }

    // Razorpay calls these on the activity that is behind its page.

    override fun onPaymentSuccess(paymentId: String?, data: PaymentData?) {
        val signature = data?.signature
        RazorpayPage.closed(if (paymentId != null && signature != null) PaymentProof(paymentId, signature) else null)
    }

    /** Also when the customer closes the page. It has told them why by then, and the order can still be paid. */
    override fun onPaymentError(code: Int, message: String?, data: PaymentData?) = RazorpayPage.closed(null)
}
