package com.supermarket.customer.account

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.R
import com.supermarket.core.design.Notice
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.ShopIcon
import com.supermarket.customer.common.phoneNumber
import com.supermarket.customer.common.shopViewModel

@Composable
fun AccountScreen(onSignIn: () -> Unit, onOrders: () -> Unit, onDetails: () -> Unit, onAddresses: () -> Unit, onPreferences: () -> Unit) {
    val model = shopViewModel { AccountViewModel(it) }
    val user by model.user.collectAsStateWithLifecycle()
    val signingOut by model.signingOut.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val current = user ?: return@Column Notice(
            "Your account",
            "Sign in to save your addresses, set your family's food preferences and see what you bought before.",
            action = "Sign in or join",
            onAction = onSignIn,
        )
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            Text(
                current.fullName?.let { "Hello, ${it.substringBefore(' ')}" } ?: "My account",
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(phoneNumber(current.phone), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MenuRow(R.drawable.ic_package, "Orders", "Follow, repeat or cancel them", onOrders)
        MenuRow(R.drawable.ic_user, "My details", "Name, email and password", onDetails)
        MenuRow(R.drawable.ic_map_pin, "Addresses", "Where your orders go", onAddresses)
        MenuRow(R.drawable.ic_sliders_horizontal, "Food preferences", "Diet, allergies and substitutes", onPreferences)
        PlainButton("Sign out", model::signOut, Modifier.padding(start = 4.dp, top = 12.dp), enabled = !signingOut.busy)
    }
}

@Composable
private fun MenuRow(@DrawableRes icon: Int, title: String, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 16.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        ShopIcon(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        ShopIcon(R.drawable.ic_chevron_right, modifier = Modifier.size(20.dp))
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}
