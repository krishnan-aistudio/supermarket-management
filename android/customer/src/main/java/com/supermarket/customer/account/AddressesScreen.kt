package com.supermarket.customer.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.supermarket.core.R
import com.supermarket.core.api.Address
import com.supermarket.core.api.ShopApi
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.Notice
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.Skeleton
import com.supermarket.core.design.shopColors
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.Submission
import com.supermarket.customer.common.load
import com.supermarket.customer.common.phoneNumber
import com.supermarket.customer.common.shopViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AddressesViewModel(private val shop: ShopApi) : ViewModel() {
    private val current = MutableStateFlow<Load<List<Address>>>(Load.Busy)
    val state: StateFlow<Load<List<Address>>> = current.asStateFlow()
    val change = Submission(viewModelScope)

    fun reload() {
        viewModelScope.launch { fetch() }
    }

    fun makeDefault(address: Address) = change.send {
        shop.makeDefault(address.id)
        fetch()
    }

    fun delete(address: Address) = change.send {
        shop.deleteAddress(address.id)
        fetch()
    }

    private suspend fun fetch() {
        val next = load { shop.addresses() }
        if (next is Load.Ready || current.value !is Load.Ready) current.value = next
    }
}

@Composable
fun AddressesScreen(onBack: () -> Unit, onEdit: (String?) -> Unit) {
    val model = shopViewModel { AddressesViewModel(it.shop) }
    val state by model.state.collectAsStateWithLifecycle()
    val change by model.change.state.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<Address?>(null) }
    // Also when coming back from the form, which may have changed the list.
    LifecycleStartEffect(model) {
        model.reload()
        onStopOrDispose {}
    }

    Column(Modifier.fillMaxSize()) {
        BackBar("Addresses", onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            change.error?.let { item { ErrorNote(it.message) } }
            when (val s = state) {
                Load.Busy -> items(2) { Skeleton(Modifier.fillMaxWidth().height(150.dp)) }
                is Load.Failed -> item { Notice("Your addresses did not load", s.error.message, action = "Try again", onAction = model::reload) }
                is Load.Ready -> {
                    if (s.value.isEmpty()) item { Text("Save the places you order to, such as home and work.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(s.value, { it.id }) { AddressCard(it, { onEdit(it.id) }, { model.makeDefault(it) }, { deleting = it }) }
                    item { ActionButton("Add address", { onEdit(null) }, icon = R.drawable.ic_plus) }
                }
            }
        }
    }
    deleting?.let { address ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${address.label}?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("${address.line1}, ${address.city} will be removed from your addresses.") },
            confirmButton = { PlainButton("Delete address", { model.delete(address); deleting = null }) },
            dismissButton = { PlainButton("Keep it", { deleting = null }) },
        )
    }
}

@Composable
private fun AddressCard(address: Address, onEdit: () -> Unit, onDefault: () -> Unit, onDelete: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(address.label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (address.isDefault) {
                Text(
                    "Default",
                    Modifier.background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.extraSmall).padding(horizontal = 8.dp, vertical = 2.dp),
                    MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Text(listOfNotNull(address.line1, address.line2, address.landmark, address.city, "${address.state} ${address.pincode}").joinToString(), Modifier.padding(top = 4.dp))
        Text("${address.recipientName}, ${phoneNumber(address.recipientPhone)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (address.latitude != null) Text("Location saved", color = MaterialTheme.shopColors.inStock, style = MaterialTheme.typography.bodyMedium)
        Row {
            PlainButton("Edit", onEdit)
            if (!address.isDefault) PlainButton("Make default", onDefault)
            PlainButton("Delete", onDelete)
        }
    }
}
