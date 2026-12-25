package com.supermarket.delivery.signin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.Challenge
import com.supermarket.core.api.CodeRequest
import com.supermarket.core.api.PhoneRequest
import com.supermarket.core.api.apiJson
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.PlainButton
import com.supermarket.core.ui.CODE_LENGTH
import com.supermarket.core.ui.CodeField
import com.supermarket.core.ui.PhoneField
import com.supermarket.core.ui.Submission
import com.supermarket.core.ui.countdown
import com.supermarket.core.ui.shopViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable data class SentCode(val challenge: Challenge, val phone: String)

class SignInViewModel(private val client: ApiClient, private val saved: SavedStateHandle) : ViewModel() {
    // Saved, because people leave the app to read the text message, and Android may stop it meanwhile.
    private val current = MutableStateFlow(saved.get<String>(SENT)?.let { apiJson.decodeFromString<SentCode>(it) })
    /** Null until a code is on its way. */
    val sent: StateFlow<SentCode?> = current.asStateFlow()
    val form = Submission(viewModelScope)

    fun sendCode(phone: String) = form.send { show(SentCode(client.shop.requestCode(PhoneRequest(phone)), phone)) }

    fun checkCode(code: String) {
        val challenge = current.value?.challenge ?: return
        form.send {
            val tokens = client.shop.verifyCode(CodeRequest(challenge.challengeId, code))
            show(null)
            client.session.signIn(tokens)
        }
    }

    fun changeNumber() {
        form.reset()
        show(null)
    }

    private fun show(code: SentCode?) {
        saved[SENT] = code?.let { apiJson.encodeToString(it) }
        current.value = code
    }

    private companion object {
        const val SENT = "sent"
    }
}

@Composable
fun SignInScreen() {
    val model = shopViewModel { SignInViewModel(it, createSavedStateHandle()) }
    val sent by model.sent.collectAsStateWithLifecycle()
    val form by model.form.state.collectAsStateWithLifecycle()
    var phone by rememberSaveable { mutableStateOf("") }
    val large = Modifier.fillMaxWidth().heightIn(min = 60.dp)

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 40.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        val code = sent
        if (code == null) {
            Title("Supermarket Delivery", "Sign in with the mobile number that the store registered for you.")
            val send = { if (phone.isNotBlank()) model.sendCode(phone) }
            PhoneField(phone, { phone = it }, form.field("phone"), send)
            ErrorNote(form.note("phone"))
            ActionButton("Send code", send, large, form.busy, phone.isNotBlank())
        } else {
            var digits by rememberSaveable(code.challenge.challengeId) { mutableStateOf("") }
            val wait = countdown(code.challenge.resendAfterSeconds, code.challenge.challengeId)
            Title("Enter your code", "Sent to ${code.phone}.")
            // The last digit sends it, so nobody has to reach for the button.
            CodeField(digits, { digits = it; if (it.length == CODE_LENGTH) model.checkCode(it) }) {}
            ErrorNote(form.note())
            ActionButton("Sign in", { model.checkCode(digits) }, large, form.busy, digits.length == CODE_LENGTH)
            PlainButton(if (wait > 0) "Send a new code in ${wait}s" else "Send a new code", { model.sendCode(code.phone) }, Modifier.fillMaxWidth(), wait == 0L && !form.busy)
            PlainButton("Change number", model::changeNumber, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Title(title: String, intro: String) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Text(intro, Modifier.padding(top = 4.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
