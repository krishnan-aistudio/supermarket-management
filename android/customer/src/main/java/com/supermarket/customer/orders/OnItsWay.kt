package com.supermarket.customer.orders

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.supermarket.core.R
import com.supermarket.core.api.Courier
import com.supermarket.core.api.OrderStatus
import com.supermarket.core.api.Tracking
import com.supermarket.core.api.VehicleType
import com.supermarket.core.design.ActionButton
import com.supermarket.core.push.PushOwner
import com.supermarket.core.ui.DeliveryMap
import com.supermarket.core.ui.RouteStrip
import com.supermarket.core.ui.dial
import com.supermarket.core.ui.kmTo
import com.supermarket.core.ui.quantity
import com.supermarket.core.ui.timeOfDay
import com.supermarket.customer.BuildConfig
import com.supermarket.customer.common.Picture

/** Where the order is, who brings it, and the code to tell them at the door. */
@Composable
fun OnItsWay(tracking: Tracking, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().background(colors.surfaceVariant, MaterialTheme.shapes.medium).padding(16.dp), Arrangement.spacedBy(14.dp)) {
        Column {
            tracking.estimatedArrivalAt?.let { Text("Expected around ${timeOfDay(it)}", style = MaterialTheme.typography.titleLarge) }
            Text(tracking.progress, color = colors.onSurfaceVariant)
        }
        if (BuildConfig.HAS_MAPS) {
            DeliveryMap(tracking.store, tracking.destination, tracking.position, Modifier.fillMaxWidth().height(260.dp).clip(MaterialTheme.shapes.medium))
        } else {
            RouteStrip(tracking.done, tracking.progress)
        }
        tracking.deliveryCode?.let { DeliveryCode(it) }
        tracking.courier?.let { CourierRow(it) }
    }
}

private val Tracking.progress: String
    get() = when {
        finishingAnotherDelivery -> "Your delivery partner is finishing another delivery first."
        distanceKm != null && position != null && status >= OrderStatus.OUT_FOR_DELIVERY -> "${quantity(distanceKm!!)} km to go"
        status == OrderStatus.DELIVERY_ASSIGNED -> "Your delivery partner is collecting the order from $storeName."
        status == OrderStatus.PICKED_UP -> "Your delivery partner has the order."
        status == OrderStatus.ARRIVING_SOON -> "Almost at your door."
        else -> "On the way to you."
    }

/** How much of the way from the store is behind the partner. */
private val Tracking.done: Float
    get() {
        val door = destination
        val left = distanceKm
        if (status < OrderStatus.OUT_FOR_DELIVERY) return 0f
        if (door == null || left == null || position == null) return if (status == OrderStatus.ARRIVING_SOON) 0.9f else 0.5f
        val whole = maxOf(store.kmTo(door), left)
        return if (whole > 0) (1 - left / whole).toFloat() else 1f
    }

@Composable
private fun DeliveryCode(code: String) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small).padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        // Read out one digit at a time, the way it has to be told.
        Text(
            code, Modifier.semantics { contentDescription = code.toList().joinToString(" ") },
            MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.headlineLarge.copy(letterSpacing = 6.sp),
        )
        Text("Delivery code. Tell it to the delivery partner once you have your order.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CourierRow(courier: Courier) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        courier.photo?.let { Picture(it.thumbnailUrl, null, Modifier.size(48.dp).clip(CircleShape)) }
        Column(Modifier.weight(1f)) {
            Text(courier.name, style = MaterialTheme.typography.titleSmall)
            val vehicle = listOfNotNull(courier.vehicleType?.words, courier.registrationNumber).joinToString(", ")
            if (vehicle.isNotEmpty()) Text(vehicle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        ActionButton("Call", { context.dial(courier.phone) }, icon = R.drawable.ic_phone)
    }
}

private val VehicleType.words: String
    get() = when (this) {
        VehicleType.BICYCLE -> "Bicycle"
        VehicleType.MOTORCYCLE -> "Motorcycle"
        VehicleType.SCOOTER -> "Scooter"
        VehicleType.THREE_WHEELER -> "Three-wheeler"
        VehicleType.VAN -> "Van"
    }

/** Asks once, right after ordering, because that is when messages about an order start to make sense. */
@SuppressLint("InlinedApi")
@Composable
fun AskForMessages() {
    val push = (LocalContext.current.applicationContext as? PushOwner)?.push ?: return
    var asked by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (!asked && push.needsPermission()) {
            asked = true
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
