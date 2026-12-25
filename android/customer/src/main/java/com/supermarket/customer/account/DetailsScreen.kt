package com.supermarket.customer.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.api.User
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.ShopField
import com.supermarket.core.design.shopColors
import com.supermarket.customer.common.shopViewModel
import com.supermarket.customer.signin.CODE_LENGTH
import com.supermarket.customer.signin.CodeField
import com.supermarket.customer.signin.MIN_PASSWORD
import com.supermarket.customer.signin.PasswordField

@Composable
fun DetailsScreen(onBack: () -> Unit, onSetPassword: () -> Unit) {
    val model = shopViewModel { AccountViewModel(it) }
    val user by model.user.collectAsStateWithLifecycle()
    // Setting a password ends every session, so this screen can find itself without a customer.
    LaunchedEffect(user == null) { if (user == null) onBack() }
    val current = user ?: return

    Column(Modifier.fillMaxSize()) {
        BackBar("My details", onBack)
        Column(
            Modifier.imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            NameForm(current, model)
            Section("Email")
            EmailForm(current, model)
            Section("Password")
            if (current.hasPassword) {
                PasswordForm(model)
            } else {
                Text("You sign in with a code. You can also set a password, and then sign in with your email too.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                ActionButton("Set a password", onSetPassword, quiet = true)
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
fun SaveRow(text: String, onSave: () -> Unit, busy: Boolean, saved: Boolean, enabled: Boolean = true) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        ActionButton(text, onSave, busy = busy, enabled = enabled)
        Text(if (saved) "Saved" else "", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, MaterialTheme.shopColors.inStock, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun NameForm(user: User, model: AccountViewModel) {
    val form by model.name.state.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf(user.fullName.orEmpty()) }
    ShopField("Full name", name, { name = it; model.name.reset() }, error = form.field("fullName"), keyboard = KeyboardOptions(KeyboardCapitalization.Words), maxLength = 120)
    ErrorNote(form.note("fullName"))
    SaveRow("Save name", { model.rename(name) }, form.busy, form.saved, name.isNotBlank())
}

@Composable
private fun EmailForm(user: User, model: AccountViewModel) {
    val form by model.email.state.collectAsStateWithLifecycle()
    val check by model.emailCheck.collectAsStateWithLifecycle()
    var address by rememberSaveable { mutableStateOf(user.email.orEmpty()) }
    var code by rememberSaveable { mutableStateOf("") }
    val waiting = check
    if (waiting != null) {
        Text("We sent a code to ${waiting.email}.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        CodeField(code, { code = it }) { model.verifyEmail(code) }
        ErrorNote(form.note())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("Verify email", { model.verifyEmail(code) }, busy = form.busy, enabled = code.length == CODE_LENGTH)
            PlainButton("Cancel", { code = ""; model.cancelEmail() })
        }
        return
    }
    val hint = when {
        user.email == null -> null
        user.emailVerified -> "Verified. You can sign in with it once you have a password."
        else -> "Not verified yet."
    }
    ShopField("Email address", address, { address = it }, error = form.field("email"), hint = hint, keyboard = KeyboardOptions(keyboardType = KeyboardType.Email), maxLength = 254)
    ErrorNote(form.note("email"))
    val text = if (user.email == null) "Add email" else if (user.emailVerified) "Change email" else "Send verification code"
    ActionButton(text, { code = ""; model.changeEmail(address) }, busy = form.busy, enabled = address.isNotBlank())
}

@Composable
private fun PasswordForm(model: AccountViewModel) {
    val form by model.password.state.collectAsStateWithLifecycle()
    // Not saved, so that a password never ends up in the app's saved state.
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    LaunchedEffect(form.saved) {
        if (form.saved) {
            old = ""
            new = ""
        }
    }
    PasswordField("Current password", old, { old = it }, ContentType.Password)
    PasswordField("New password", new, { new = it }, ContentType.NewPassword, "At least $MIN_PASSWORD characters.", form.field("newPassword"))
    ErrorNote(form.note("newPassword"))
    SaveRow("Change password", { model.changePassword(old, new) }, form.busy, form.saved, old.isNotEmpty() && new.length >= MIN_PASSWORD)
}
