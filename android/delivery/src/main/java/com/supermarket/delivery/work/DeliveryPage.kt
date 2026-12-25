package com.supermarket.delivery.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.R
import com.supermarket.core.api.OrderStatus
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.ChoiceRow
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.PlainButton
import com.supermarket.core.ui.DeliveryMap
import com.supermarket.core.ui.RouteStrip
import com.supermarket.core.ui.dial
import com.supermarket.core.ui.mayLocatePrecisely
import com.supermarket.core.ui.navigateTo
import com.supermarket.core.ui.rupees
import com.supermarket.delivery.BuildConfig
import com.supermarket.delivery.api.Assignment
import com.supermarket.delivery.api.Step
import com.supermarket.delivery.api.StepRequest

/** One order: where to go now, how to get there, and one large button for what comes next. */
@Composable
internal fun DeliveryPage(assignment: Assignment, work: Work, model: WorkViewModel, onBack: () -> Unit, onHandOver: () -> Unit) {
    val context = LocalContext.current
    val form by model.step.state.collectAsStateWithLifecycle()
    var failing by rememberSaveable { mutableStateOf(false) }
    val status = assignment.orderStatus
    val customer = assignment.customer
    val toStore = status == OrderStatus.DELIVERY_ASSIGNED || customer == null

    Column(Modifier.fillMaxSize()) {
        BackBar(assignment.orderNumber, onBack)
        if (BuildConfig.HAS_MAPS) {
            DeliveryMap(assignment.store.place, customer?.place, null, Modifier.fillMaxWidth().weight(1f), showMe = context.mayLocatePrecisely())
        }
        // The map gives way when large text needs the room.
        val room = if (BuildConfig.HAS_MAPS) Modifier.weight(1.6f, fill = false) else Modifier.weight(1f)
        Column(room.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
            if (!BuildConfig.HAS_MAPS) RouteStrip(status.done, if (toStore) "On the way to the store" else "On the way to the customer")
            if (toStore) {
                Target("Collect from ${assignment.store.name}", assignment.store.address)
                Ways({ context.navigateTo(assignment.store.place, assignment.store.address) }, assignment.store.phone?.let { { context.dial(it) } })
            } else {
                Target(customer.name, customer.address)
                customer.landmark?.let { Text("Near $it") }
                customer.instructions?.let {
                    Text(it, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small).padding(14.dp), MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Ways({ context.navigateTo(customer.place, customer.address) }, { context.dial(customer.phone) })
            }
            Text(
                if (assignment.cashToCollect > 0) "Collect ${rupees(assignment.cashToCollect)} in cash" else "Already paid. Collect nothing.",
                style = MaterialTheme.typography.titleMedium,
            )
            if (work.accepted.size > 1) Text("You have ${work.accepted.size} orders to deliver.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(8.dp)) {
            ErrorNote(form.error?.message)
            fun next(step: Step) = model.report(assignment.id, StepRequest(step))
            when (status) {
                OrderStatus.DELIVERY_ASSIGNED -> ActionButton("I have the order", { next(Step.PICKED_UP) }, Large, form.busy)
                OrderStatus.PICKED_UP -> ActionButton("Start delivery", { next(Step.OUT_FOR_DELIVERY) }, Large, form.busy)
                OrderStatus.OUT_FOR_DELIVERY -> {
                    ActionButton("Almost there", { next(Step.ARRIVING_SOON) }, Large, form.busy, quiet = true)
                    ActionButton("Hand over the order", onHandOver, Large, enabled = !form.busy)
                }
                else -> ActionButton("Hand over the order", onHandOver, Large, enabled = !form.busy)
            }
            if (!toStore) PlainButton("I cannot deliver it", { model.step.reset(); failing = true }, Modifier.fillMaxWidth(), !form.busy)
        }
    }
    if (failing) FailureDialog(assignment, model) { failing = false }
}

private val OrderStatus.done: Float
    get() = when (this) {
        OrderStatus.OUT_FOR_DELIVERY -> 0.5f
        OrderStatus.ARRIVING_SOON -> 0.9f
        else -> 0f
    }

@Composable
private fun Target(name: String, address: String) {
    Column {
        Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(address, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Ways(onNavigate: () -> Unit, onCall: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        val half = Modifier.weight(1f).heightIn(min = 56.dp)
        ActionButton("Directions", onNavigate, half, quiet = true, icon = R.drawable.ic_navigation)
        if (onCall != null) ActionButton("Call", onCall, half, quiet = true, icon = R.drawable.ic_phone)
    }
}

private val REASONS = listOf("Nobody is at home", "The customer does not answer", "I cannot find the address", "The customer refused the order", "The order is damaged")

@Composable
private fun FailureDialog(assignment: Assignment, model: WorkViewModel, onClose: () -> Unit) {
    val form by model.step.state.collectAsStateWithLifecycle()
    var reason by rememberSaveable { mutableStateOf(REASONS.first()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Why can you not deliver it?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                REASONS.forEach { ChoiceRow(it, it == reason, { reason = it }) }
                Text("Take the order back to the store.")
                ErrorNote(form.error?.message)
            }
        },
        confirmButton = {
            PlainButton("Report it", { model.report(assignment.id, StepRequest(Step.DELIVERY_FAILED, reason = reason)) }, enabled = !form.busy)
        },
        dismissButton = { PlainButton("Go back", onClose) },
    )
}
