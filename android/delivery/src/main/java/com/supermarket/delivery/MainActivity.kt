package com.supermarket.delivery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.design.SupermarketTheme
import com.supermarket.core.ui.LocalClient
import com.supermarket.delivery.signin.SignInScreen
import com.supermarket.delivery.work.WorkScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val client = (application as DeliveryApp).client
        setContent {
            CompositionLocalProvider(LocalClient provides client) {
                SupermarketTheme { DeliveryScreens() }
            }
        }
    }
}

@Composable
fun DeliveryScreens() {
    val session by LocalClient.current.session.state.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize()) {
        val user = session?.user
        if (user == null) SignInScreen() else WorkScreen(user.id)
    }
}
