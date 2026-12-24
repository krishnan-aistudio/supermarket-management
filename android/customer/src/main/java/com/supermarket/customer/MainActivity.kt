package com.supermarket.customer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.supermarket.core.design.SupermarketTheme
import com.supermarket.customer.common.LocalClient

class MainActivity : ComponentActivity() {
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
}
