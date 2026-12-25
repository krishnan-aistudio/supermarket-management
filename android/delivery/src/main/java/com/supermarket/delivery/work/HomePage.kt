package com.supermarket.delivery.work

import android.Manifest
import android.content.Context
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.R
import com.supermarket.core.api.GeoPoint
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.Notice
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.Skeleton
import com.supermarket.core.ui.LOCATION_PERMISSIONS
import com.supermarket.core.ui.Load
import com.supermarket.core.ui.currentLocation
import com.supermarket.core.ui.label
import com.supermarket.core.ui.mayLocatePrecisely
import com.supermarket.core.ui.quantity
import com.supermarket.core.ui.rupees
import com.supermarket.core.ui.secondsUntil
import com.supermarket.delivery.api.Assignment
import com.supermarket.delivery.location.LocationSharing
import java.time.Instant
import kotlinx.coroutines.launch

/** Buttons that are easy to hit with one thumb, outside, in a hurry. */
internal val Large = Modifier.fillMaxWidth().heightIn(min = 64.dp)

@Composable
internal fun HomePage(state: Load<Work>, model: WorkViewModel, onOpen: (String) -> Unit, onDay: () -> Unit) {
    val duty by model.duty.state.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        Arrangement.spacedBy(16.dp),
    ) {
        when (state) {
            Load.Busy -> {
                Skeleton(Modifier.padding(top = 16.dp).fillMaxWidth().height(60.dp))
                Skeleton(Modifier.fillMaxWidth().height(180.dp))
            }
            is Load.Failed -> if (state.error.status == 403) {
                Notice(
                    "This number does not deliver for us", "Ask the store to register it, or sign in with the number they have.",
                    action = "Use another number", onAction = model::signOut,
                )
            } else {
                Notice("Your deliveries did not load", state.error.message + " We keep trying.")
            }
            is Load.Ready -> {
                val work = state.value
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(work.partner.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                        Text(
                            listOfNotNull(work.partner.code, work.partner.vehicle?.registrationNumber).joinToString(", "),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onDay) { ShopIcon(R.drawable.ic_calendar_days, "Finished deliveries") }
                    IconButton(model::signOut, enabled = !duty.busy) { ShopIcon(R.drawable.ic_log_out, "Sign out") }
                }
                ErrorNote(work.problem?.message)
                Duty(work, model)
                Offers(work, model, onOpen)
                if (work.accepted.isNotEmpty()) {
                    Heading("To deliver")
                    work.accepted.forEach { Current(it) { onOpen(it.id) } }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

private val Context.locationIsOn: Boolean
    get() = getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) == true

@Composable
private fun Duty(work: Work, model: WorkViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val form by model.duty.state.collectAsStateWithLifecycle()
    var locating by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var allowed by remember { mutableStateOf(context.mayLocatePrecisely()) }

    fun goOnline() {
        if (!context.locationIsOn) {
            problem = "Turn on location on this phone first. The store and the customer need to see where the order is."
            return
        }
        locating = true
        scope.launch {
            // Without a position the store does not know who is close by, but it can still offer deliveries.
            val here = context.currentLocation(patience = 8_000)
            locating = false
            model.setDuty(true, here?.let { GeoPoint(it.latitude, it.longitude) })
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = context.mayLocatePrecisely()
        when {
            !allowed -> problem = "Allow precise location for this app in your phone's settings. It is used only while you are delivering an order."
            work.partner.onDuty -> LocationSharing.start(context.applicationContext)
            else -> goOnline()
        }
    }

    val onDuty = work.partner.onDuty
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.large).padding(20.dp), Arrangement.spacedBy(14.dp)) {
        Column {
            Text(if (onDuty) "You are online" else "You are offline", style = MaterialTheme.typography.headlineSmall)
            Text(
                when {
                    !onDuty -> "Go online to get deliveries."
                    work.assignments.isEmpty() -> "New deliveries appear here."
                    work.accepted.isEmpty() -> "A delivery is waiting for your answer."
                    else -> "Customers can see where you are until their order is delivered."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ErrorNote(problem ?: form.error?.message)
        if (onDuty && work.accepted.isNotEmpty() && !allowed) {
            ErrorNote("Location is not allowed any more, so nobody can follow this delivery.")
            ActionButton("Allow location", { problem = null; permission.launch(LOCATION_PERMISSIONS) }, Large)
        }
        if (onDuty) {
            ActionButton("Go offline", { problem = null; model.setDuty(false) }, Large, form.busy, quiet = true)
        } else {
            ActionButton("Go online", {
                problem = null
                if (context.mayLocatePrecisely()) goOnline() else permission.launch(startPermissions)
            }, Large, form.busy || locating)
        }
    }
}

/** Notifications go along, because the one about location sharing should be seen, and new deliveries too. */
private val startPermissions =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) LOCATION_PERMISSIONS + Manifest.permission.POST_NOTIFICATIONS else LOCATION_PERMISSIONS

@Composable
private fun Offers(work: Work, model: WorkViewModel, onOpen: (String) -> Unit) {
    val form by model.answer.state.collectAsStateWithLifecycle()
    if (work.offers.isNotEmpty()) Heading("New delivery")
    ErrorNote(form.error?.message)
    work.offers.forEach { offer ->
        Card(MaterialTheme.colorScheme.primary) {
            Summary(offer)
            offer.offerExpiresAt?.let {
                // The server decides when time is up. This phone's clock may be a little off.
                val left = secondsUntil(Instant.parse(it).toEpochMilli())
                Text(if (left > 0) "$left seconds left to answer" else "Time is almost up", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
            }
            ActionButton("Accept", { model.accept(offer.id) { onOpen(offer.id) } }, Large, form.busy)
            ActionButton("Decline", { model.decline(offer.id) }, Large, enabled = !form.busy, quiet = true)
        }
    }
}

@Composable
private fun Current(assignment: Assignment, onOpen: () -> Unit) {
    Card(MaterialTheme.colorScheme.outlineVariant, onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                Text(assignment.orderStatus.label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                Summary(assignment)
            }
            ShopIcon(R.drawable.ic_chevron_right)
        }
    }
}

@Composable
private fun Card(edge: Color, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Column(Modifier.fillMaxWidth().clip(shape).border(2.dp, edge, shape).then(click).padding(18.dp), Arrangement.spacedBy(12.dp), content = content)
}

/** What is worth knowing before saying yes. */
@Composable
private fun Summary(assignment: Assignment) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(assignment.customer?.name ?: assignment.area, style = MaterialTheme.typography.headlineSmall)
        if (assignment.customer != null) Text(assignment.area)
        Text(
            listOfNotNull(
                assignment.distanceKm?.let { "${quantity(it)} km" },
                if (assignment.itemCount == 1) "1 product" else "${assignment.itemCount} products",
                "${quantity(assignment.loadKg)} kg",
            ).joinToString(", "),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(assignment.deliveryTime.label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (assignment.cashToCollect > 0) Text("Collect ${rupees(assignment.cashToCollect)} in cash", style = MaterialTheme.typography.titleSmall)
        assignment.earning?.let { Text("You earn ${rupees(it)}", style = MaterialTheme.typography.titleSmall) }
    }
}
