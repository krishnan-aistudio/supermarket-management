package com.supermarket.customer.signin

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.Challenge
import com.supermarket.core.api.CodeRequest
import com.supermarket.core.api.LoginRequest
import com.supermarket.core.api.NameRequest
import com.supermarket.core.api.PhoneRequest
import com.supermarket.core.api.ResetPasswordRequest
import com.supermarket.core.api.Tokens
import com.supermarket.core.api.apiJson
import com.supermarket.customer.common.Submission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** Sign-in and sign-up are one flow: a number we do not know becomes a new account once its code is entered. */
@Serializable
sealed interface Step {
    @Serializable data object Phone : Step
    /** [phone] is null after a password, when the server does not say where the code went. */
    @Serializable data class Code(val challenge: Challenge, val phone: String?) : Step
    @Serializable data class Password(val justChanged: Boolean = false) : Step
    @Serializable data object Forgot : Step
    @Serializable data class NewPassword(val challenge: Challenge, val phone: String) : Step
    @Serializable data object Name : Step
    @Serializable data object Done : Step
}

class SignInViewModel(private val client: ApiClient, private val saved: SavedStateHandle, setPassword: Boolean) : ViewModel() {
    // Saved, because people leave the app to read the text message, and Android may stop it meanwhile.
    private val current = MutableStateFlow(
        saved.get<String>(STEP)?.let { apiJson.decodeFromString<Step>(it) } ?: if (setPassword) Step.Forgot else Step.Phone,
    )
    val step: StateFlow<Step> = current.asStateFlow()
    val form = Submission(viewModelScope)

    fun go(step: Step) {
        form.reset()
        show(step)
    }

    fun sendCode(phone: String) = form.send { show(Step.Code(client.shop.requestCode(PhoneRequest(phone)), phone)) }

    fun checkCode(code: String) {
        val step = current.value as? Step.Code ?: return
        form.send { signedIn(client.shop.verifyCode(CodeRequest(step.challenge.challengeId, code))) }
    }

    fun login(identifier: String, password: String) = form.send {
        val reply = client.shop.login(LoginRequest(identifier, password))
        reply.tokens?.let(::signedIn)
        reply.challenge?.let { show(Step.Code(it, phone = null)) }
    }

    fun forgot(phone: String) = form.send { show(Step.NewPassword(client.shop.forgotPassword(PhoneRequest(phone)), phone)) }

    fun setPassword(code: String, password: String) {
        val step = current.value as? Step.NewPassword ?: return
        form.send {
            client.shop.resetPassword(ResetPasswordRequest(step.challenge.challengeId, code, password))
            // The server has ended every session, this one included.
            client.session.clear()
            show(Step.Password(justChanged = true))
        }
    }

    fun saveName(name: String) = form.send {
        client.session.updateUser(client.shop.rename(NameRequest(name)))
        show(Step.Done)
    }

    private fun signedIn(tokens: Tokens) {
        client.session.signIn(tokens)
        show(if (tokens.newAccount && tokens.user.fullName == null) Step.Name else Step.Done)
    }

    private fun show(step: Step) {
        saved[STEP] = apiJson.encodeToString(step)
        current.value = step
    }

    private companion object {
        const val STEP = "step"
    }
}
