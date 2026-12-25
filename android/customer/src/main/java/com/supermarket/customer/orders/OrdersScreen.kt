package com.supermarket.customer.orders

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.OrderSummary
import com.supermarket.core.api.ShopApi
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.Notice
import com.supermarket.core.design.Skeleton
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.Picture
import com.supermarket.customer.common.Submission
import com.supermarket.customer.common.dateTime
import com.supermarket.customer.common.label
import com.supermarket.customer.common.load
import com.supermarket.customer.common.rupees
import com.supermarket.customer.common.shopViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class OrderList(val orders: List<OrderSummary>, val pages: Int, val more: Boolean)

class OrdersViewModel(private val shop: ShopApi) : ViewModel() {
    private val current = MutableStateFlow<Load<OrderList>>(Load.Busy)
    val state: StateFlow<Load<OrderList>> = current.asStateFlow()
    val more = Submission(viewModelScope)

    /** Starts again at the newest order, because statuses change. */
    fun reload() {
        viewModelScope.launch {
            val next = load { shop.orders(0).let { OrderList(it.items, 1, it.totalPages > 1) } }
            if (next is Load.Ready || current.value !is Load.Ready) current.value = next
        }
    }

    fun loadMore() {
        val list = current.value.ready ?: return
        more.send {
            val page = shop.orders(list.pages)
            // An order placed meanwhile pushes others onto the next page, where they would show twice.
            current.value = Load.Ready(OrderList((list.orders + page.items).distinctBy { it.id }, list.pages + 1, page.totalPages > list.pages + 1))
        }
    }
}

@Composable
fun OrdersScreen(onBack: () -> Unit, onOrder: (String) -> Unit) {
    val model = shopViewModel { OrdersViewModel(it.shop) }
    val state by model.state.collectAsStateWithLifecycle()
    val more by model.more.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(model) {
        model.reload()
        onStopOrDispose {}
    }
    Column(Modifier.fillMaxSize()) {
        BackBar("Orders", onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val s = state) {
                Load.Busy -> items(3) { Skeleton(Modifier.fillMaxWidth().height(130.dp)) }
                is Load.Failed -> item { Notice("Your orders did not load", s.error.message, action = "Try again", onAction = model::reload) }
                is Load.Ready -> {
                    if (s.value.orders.isEmpty()) item { Text("You have not ordered anything yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(s.value.orders, { it.id }) { OrderCard(it) { onOrder(it.id) } }
                    if (s.value.more) {
                        item {
                            ErrorNote(more.error?.message)
                            ActionButton("Show older orders", model::loadMore, busy = more.busy, quiet = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderCard(order: OrderSummary, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onOpen)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium).padding(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (order.awaitingPayment) "Waiting for payment" else order.status.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(rupees(order.total), style = MaterialTheme.typography.titleMedium)
        }
        Text("${dateTime(order.placedAt)}, ${order.orderNumber}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            order.preview.forEach { Picture(it.image?.thumbnailUrl, it.name, Modifier.size(48.dp).clip(MaterialTheme.shapes.small)) }
            val more = order.itemCount - order.preview.size
            if (more > 0) Text("and $more more", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
