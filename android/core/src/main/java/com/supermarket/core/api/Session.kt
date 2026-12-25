package com.supermarket.core.api

import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

@Serializable
data class SessionState(val accessToken: String, val accessTokenExpiresAt: Long, val refreshToken: String, val user: User)

/** Keeps one text safe between starts of the app. */
interface SecretStore {
    fun read(): String?
    fun write(secret: String?)
}

/**
 * Who is signed in.
 *
 * @param refresh swaps a refresh token for new tokens. Returns null when the session has ended, and throws when the
 *   server could not say, in which case the customer stays signed in.
 */
class Session internal constructor(
    private val store: SecretStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val refresh: (String) -> Tokens?,
) {
    private val current = MutableStateFlow(load())
    private val renewing = Any()

    val state: StateFlow<SessionState?> = current.asStateFlow()

    fun signIn(tokens: Tokens) = change { tokens.toState() }
    fun updateUser(user: User) = change { it?.copy(user = user) }
    fun clear() = change { null }

    /**
     * A usable access token, or null when signed out. Renews it when it is about to expire or was [rejected].
     * Waits for the network, so call it off the main thread. Runs one renewal at a time, because each refresh token works once.
     */
    internal fun accessToken(rejected: String? = null): String? {
        val before = current.value ?: return null
        if (before.isUsable(rejected)) return before.accessToken
        synchronized(renewing) {
            val old = current.value ?: return null
            if (old.isUsable(rejected)) return old.accessToken
            val new = refresh(old.refreshToken)?.toState()
            // Someone may have signed out while this waited. That must not bring the session back.
            change { if (it?.refreshToken == old.refreshToken) new else it }
            return current.value?.accessToken
        }
    }

    private fun SessionState.isUsable(rejected: String?) =
        accessToken != rejected && accessTokenExpiresAt - now() > RENEW_BEFORE_MS

    private fun Tokens.toState() =
        SessionState(accessToken, Instant.parse(accessTokenExpiresAt).toEpochMilli(), refreshToken, user)

    @Synchronized
    private fun change(update: (SessionState?) -> SessionState?) {
        val next = update(current.value)
        if (next == current.value) return
        store.write(next?.let(apiJson::encodeToString))
        current.value = next
    }

    private fun load(): SessionState? = try {
        store.read()?.let { apiJson.decodeFromString<SessionState>(it) }
    } catch (_: SerializationException) {
        null
    }

    private companion object {
        const val RENEW_BEFORE_MS = 30_000L
    }
}
