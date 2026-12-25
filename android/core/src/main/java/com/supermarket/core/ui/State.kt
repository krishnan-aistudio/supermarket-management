package com.supermarket.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.ApiError
import com.supermarket.core.api.apiJson
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

val LocalClient = staticCompositionLocalOf<ApiClient> { error("No ApiClient") }

/** The view model of the current screen, made with the app's API client. Another [key] gets another one. */
@Composable
inline fun <reified VM : ViewModel> shopViewModel(key: String? = null, noinline create: CreationExtras.(ApiClient) -> VM): VM {
    val client = LocalClient.current
    return viewModel(key = key, factory = viewModelFactory { initializer { create(client) } })
}

/** Something that comes from the server. */
sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data class Failed(val error: ApiError) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>

    val ready: T? get() = (this as? Ready)?.value
}

suspend fun <T> load(block: suspend () -> T): Load<T> = try {
    Load.Ready(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Load.Failed(ApiError.from(e))
}

data class FormState(val busy: Boolean = false, val error: ApiError? = null, val saved: Boolean = false) {
    /** The error, unless it is shown beside [fields] already. */
    fun note(vararg fields: String): String? = error?.takeUnless { e -> e.fields.isNotEmpty() && e.fields.keys.all { it in fields } }?.message
    fun field(name: String): String? = error?.fields?.get(name)
}

/** Sends a form, once at a time, and remembers how it went. */
class Submission(private val scope: CoroutineScope) {
    private val current = MutableStateFlow(FormState())
    val state: StateFlow<FormState> = current.asStateFlow()

    fun send(block: suspend () -> Unit) {
        if (current.value.busy) return
        current.value = FormState(busy = true)
        scope.launch {
            current.value = when (val result = load(block)) {
                is Load.Failed -> FormState(error = result.error)
                else -> FormState(saved = true)
            }
        }
    }

    fun reset() {
        if (!current.value.busy) current.value = FormState()
    }
}

/** Keeps a form through rotation, and when Android stops the app in the background. */
inline fun <reified T : Any> jsonSaver(): Saver<T, String> =
    Saver({ apiJson.encodeToString(it) }, { apiJson.decodeFromString<T>(it) })
