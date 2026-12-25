package com.supermarket.customer.orders

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.repeatOnLifecycle
import com.supermarket.core.api.IssueStatus
import com.supermarket.core.api.Order
import com.supermarket.core.api.OrderLine
import com.supermarket.core.api.OrderStatus
import com.supermarket.core.api.PaymentSession
import com.supermarket.core.api.PaymentStatus
import com.supermarket.core.api.RefundStatus
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.ChoiceRow
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.Notice
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.Skeleton
import com.supermarket.core.ui.Load
import com.supermarket.core.ui.LocalClient
import com.supermarket.core.ui.dateTime
import com.supermarket.core.ui.label
import com.supermarket.core.ui.load
import com.supermarket.core.ui.quantity
import com.supermarket.core.ui.rupees
import com.supermarket.core.ui.shopViewModel
import com.supermarket.core.ui.timeOfDay
import com.supermarket.customer.cart.LocalCartAccess
import com.supermarket.customer.cart.Totals
import com.supermarket.customer.common.Picture
import java.io.File
import kotlinx.coroutines.launch

/** @param justPlaced says thank you, and opens the payment page if there is something to pay */
@Composable
fun OrderScreen(id: String, justPlaced: Boolean, onBack: () -> Unit, onCart: () -> Unit) {
    val model = shopViewModel { OrderViewModel(id, justPlaced, it, createSavedStateHandle()) }
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { model.follow() }
            launch { model.followCourier() }
        }
    }
    var reporting by rememberSaveable { mutableStateOf(false) }
    val order = state.ready
    if (reporting && order != null) return ReportPage(order, model) { reporting = false }
    Column(Modifier.fillMaxSize()) {
        BackBar(order?.orderNumber.orEmpty(), onBack)
        when (val load = state) {
            Load.Busy -> Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                Skeleton(Modifier.fillMaxWidth().height(60.dp))
                Skeleton(Modifier.fillMaxWidth().height(260.dp))
            }
            is Load.Failed -> Notice("This order did not load", load.error.message, action = "Try again", onAction = model::retry)
            is Load.Ready -> {
                Details(load.value, justPlaced, model, onCart) { model.reporting.reset(); reporting = true }
                PaymentPage(load.value, model)
            }
        }
    }
}

@Composable
private fun Details(order: Order, justPlaced: Boolean, model: OrderViewModel, onCart: () -> Unit, onReport: () -> Unit) {
    val payment by model.payment.state.collectAsStateWithLifecycle()
    val tracking by model.tracking.collectAsStateWithLifecycle()
    if (justPlaced && order.payBefore == null) AskForMessages()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 24.dp)) {
        val title = when {
            order.payBefore != null -> "Waiting for your payment"
            justPlaced && order.status == OrderStatus.ORDER_PLACED -> "Thank you. We have your order."
            else -> order.status.label
        }
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text("Placed ${dateTime(order.placedAt)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        order.cancellationReason?.let { Text("Reason: $it", Modifier.padding(top = 6.dp)) }
        order.payBefore?.let { until ->
            Column(
                Modifier.padding(top = 14.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium).padding(16.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                Text("We are holding your products until ${timeOfDay(until)}. If the payment has not arrived by then, the order is cancelled.")
                ErrorNote(payment.error?.message)
                ActionButton("Pay ${rupees(order.total)}", { model.pay() }, busy = payment.busy)
            }
        }
        tracking?.let { OnItsWay(it, Modifier.padding(top = 14.dp)) }
        Actions(order, model, onCart, onReport)

        Part("Progress") {
            order.timeline.forEachIndexed { i, entry ->
                val last = i == order.timeline.lastIndex
                Row(Modifier.padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(if (last) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
                    Text(entry.status.label, Modifier.weight(1f), style = if (last) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge)
                    Text(dateTime(entry.at), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Part("Products") {
            order.items.forEach { Item(it) }
            Totals(order, Modifier.padding(top = 14.dp))
        }
        Part("Delivery") {
            Text(order.delivery.label, style = MaterialTheme.typography.titleSmall)
            order.address.run { Text(listOfNotNull(line1, line2, landmark, city, "$state $pincode").joinToString()) }
            Text(order.address.recipientName, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Part("Payment") {
            Text("${order.paymentMethod.label}, ${order.paymentStatus.words}")
            order.refunds.forEach {
                Text("Refund of ${rupees(it.amount)}, ${it.status.words}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
                Text(it.reason, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (order.issues.isNotEmpty()) {
            Part("Reported problems") {
                order.issues.forEach {
                    Text("${it.itemName}: ${issueLabels.getValue(it.type).lowercase()} (${quantity(it.quantity)})", style = MaterialTheme.typography.titleSmall)
                    Text(listOfNotNull(it.status.words, it.resolution).joinToString(". "), Modifier.padding(bottom = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Part(title: String, content: @Composable () -> Unit) {
    HorizontalDivider(Modifier.padding(top = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text(title, Modifier.padding(top = 18.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    content()
}

@Composable
private fun Item(item: OrderLine) {
    Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Picture(item.image?.thumbnailUrl, null, Modifier.size(52.dp).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall)
            Text(
                "${item.variantName}, ${quantity(item.quantity)} × ${rupees(item.unitPrice)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (item.received < item.quantity) {
                val got = if (item.received > 0) "Only ${quantity(item.received)} available" else "Not available"
                Text("$got. You do not pay for the rest.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(rupees(item.lineTotal + item.discount), style = MaterialTheme.typography.titleSmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(order: Order, model: OrderViewModel, onCart: () -> Unit, onReport: () -> Unit) {
    val basket = LocalCartAccess.current.basket
    val context = LocalContext.current
    val other by model.other.state.collectAsStateWithLifecycle()
    var cancelling by rememberSaveable { mutableStateOf(false) }
    ErrorNote(other.error?.message, Modifier.padding(top = 12.dp))
    FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        ActionButton("Order again", quiet = true, enabled = !other.busy, onClick = {
            model.reorder { missing ->
                basket.reload()
                if (missing.isNotEmpty()) basket.say("Not available now: ${missing.joinToString()}")
                onCart()
            }
        })
        order.invoiceNumber?.let { number ->
            ActionButton("Invoice", quiet = true, enabled = !other.busy, onClick = {
                model.invoice(number, File(context.cacheDir, "invoices")) { if (!showPdf(context, it)) basket.say("Install an app that shows PDF files first.") }
            })
        }
        if (order.canReportIssue) ActionButton("Report a problem", onReport, quiet = true)
        if (order.canCancel) PlainButton("Cancel order", { model.cancelling.reset(); cancelling = true })
    }
    if (cancelling) CancelDialog(order, model) { cancelling = false }
}

private fun showPdf(context: Context, file: File): Boolean = try {
    val address = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(address, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    true
} catch (_: ActivityNotFoundException) {
    false
}

private val REASONS = listOf("I ordered by mistake", "I want to change something", "Delivery is too late", "I no longer need it")

@Composable
private fun CancelDialog(order: Order, model: OrderViewModel, onClose: () -> Unit) {
    val form by model.cancelling.state.collectAsStateWithLifecycle()
    var reason by rememberSaveable { mutableStateOf(REASONS.first()) }
    LaunchedEffect(form.saved) { if (form.saved) onClose() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Cancel this order?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                REASONS.forEach { ChoiceRow(it, it == reason, { reason = it }) }
                if (order.paymentStatus == PaymentStatus.PAID) Text("We will refund ${rupees(order.total)} to the account you paid from.")
                ErrorNote(form.error?.message)
            }
        },
        confirmButton = { PlainButton("Yes, cancel it", { model.cancel(reason) }, enabled = !form.busy) },
        dismissButton = { PlainButton("Keep it", onClose) },
    )
}

@Composable
private fun PaymentPage(order: Order, model: OrderViewModel) {
    val session = model.paymentPage.collectAsStateWithLifecycle().value ?: return
    if (session.provider == "SIMULATOR") return SimulatorDialog(session, model)
    val activity = LocalActivity.current ?: return
    val client = LocalClient.current
    LaunchedEffect(session) {
        val store = load { client.shop.store() }.ready?.name ?: "Supermarket"
        model.finishPayment(RazorpayPage.show(activity, session, order, client.session.state.value?.user, store))
    }
}

/** Takes the place of the gateway's page during development. */
@Composable
private fun SimulatorDialog(session: PaymentSession, model: OrderViewModel) {
    val form by model.simulated.state.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = { model.finishPayment(null) },
        title = { Text("Pretend payment", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This shop is in test mode. No money moves. ${rupees(session.amount / 100.0)} by ${session.method.label}.")
                ErrorNote(form.error?.message)
            }
        },
        confirmButton = { PlainButton("Payment works", { model.simulate(true) }, enabled = !form.busy) },
        dismissButton = { PlainButton("Payment fails", { model.simulate(false) }, enabled = !form.busy) },
    )
}

private val PaymentStatus.words: String
    get() = when (this) {
        PaymentStatus.PENDING -> "not paid yet"
        PaymentStatus.PAID -> "paid"
        PaymentStatus.FAILED -> "not paid"
        PaymentStatus.PARTIALLY_REFUNDED -> "partly refunded"
        PaymentStatus.REFUNDED -> "refunded"
    }

private val RefundStatus.words: String
    get() = when (this) {
        RefundStatus.REQUESTED, RefundStatus.PROCESSING -> "on its way"
        RefundStatus.COMPLETED -> "sent"
        RefundStatus.FAILED -> "delayed. The store is looking into it"
        RefundStatus.REJECTED -> "not possible. Please ask the store"
    }

private val IssueStatus.words: String
    get() = when (this) {
        IssueStatus.OPEN -> "The store is looking at it"
        IssueStatus.APPROVED -> "Accepted"
        IssueStatus.REJECTED -> "Not accepted"
    }
