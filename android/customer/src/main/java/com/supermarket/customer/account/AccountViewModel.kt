package com.supermarket.customer.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.Challenge
import com.supermarket.core.api.ChangePasswordRequest
import com.supermarket.core.api.CodeRequest
import com.supermarket.core.api.EmailRequest
import com.supermarket.core.api.NameRequest
import com.supermarket.core.api.User
import com.supermarket.customer.common.Submission
import com.supermarket.customer.common.load
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class EmailCheck(val email: String, val challenge: Challenge)

class AccountViewModel(private val client: ApiClient) : ViewModel() {
    val user: StateFlow<User?> = client.session.state.map { it?.user }
        .stateIn(viewModelScope, SharingStarted.Eagerly, client.session.state.value?.user)

    val signingOut = Submission(viewModelScope)
    val name = Submission(viewModelScope)
    val email = Submission(viewModelScope)
    val password = Submission(viewModelScope)

    private val checking = MutableStateFlow<EmailCheck?>(null)
    /** The email address that waits for its code. */
    val emailCheck: StateFlow<EmailCheck?> = checking.asStateFlow()

    fun signOut() = signingOut.send {
        // Without a connection the server cannot be told, but this phone must still forget the session.
        load { client.shop.logout() }
        client.session.clear()
    }

    fun rename(fullName: String) = name.send { client.session.updateUser(client.shop.rename(NameRequest(fullName))) }

    fun changeEmail(address: String) = email.send { checking.value = EmailCheck(address, client.shop.changeEmail(EmailRequest(address))) }

    fun verifyEmail(code: String) {
        val check = checking.value ?: return
        email.send {
            client.session.updateUser(client.shop.verifyEmail(CodeRequest(check.challenge.challengeId, code)))
            checking.value = null
        }
    }

    fun cancelEmail() {
        checking.value = null
        email.reset()
    }

    fun changePassword(old: String, new: String) = password.send { client.shop.changePassword(ChangePasswordRequest(old, new)) }
}
