package com.supermarket.customer.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.Home
import com.supermarket.core.api.PersonalHome
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.load
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeState(
    val storeName: String? = null,
    val home: Load<Home> = Load.Busy,
    val signedIn: Boolean = false,
    /** Null until it is known, or when nobody is signed in. A failure hides these rows and leaves the rest of the shop. */
    val mine: PersonalHome? = null,
    val refreshing: Boolean = false,
)

class HomeViewModel(private val client: ApiClient) : ViewModel() {
    private val current = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = current.asStateFlow()

    init {
        viewModelScope.launch { loadShop() }
        viewModelScope.launch {
            client.session.state.map { it?.user?.id }.distinctUntilChanged().collect { userId ->
                // The next person to sign in on this phone must not see someone else's shopping.
                current.update { it.copy(signedIn = userId != null, mine = null) }
                if (userId != null) loadMine()
            }
        }
    }

    fun refresh() {
        current.update { if (it.home is Load.Failed) it.copy(home = Load.Busy) else it.copy(refreshing = true) }
        viewModelScope.launch {
            coroutineScope {
                launch { loadShop() }
                if (current.value.signedIn) launch { loadMine() }
            }
            current.update { it.copy(refreshing = false) }
        }
    }

    private suspend fun loadShop() = coroutineScope {
        launch { load { client.shop.store() }.ready?.let { store -> current.update { it.copy(storeName = store.name) } } }
        val home = load { client.shop.home() }
        // What is on the screen is better than an error in its place.
        current.update { if (home is Load.Failed && it.home is Load.Ready) it else it.copy(home = home) }
    }

    private suspend fun loadMine() {
        val userId = client.session.state.value?.user?.id
        val mine = load { client.shop.personalHome() }.ready ?: return
        if (client.session.state.value?.user?.id == userId) current.update { it.copy(mine = mine) }
    }
}
