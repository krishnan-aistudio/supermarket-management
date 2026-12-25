package com.supermarket.core.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import com.supermarket.core.R
import com.supermarket.core.api.GeoPoint
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.shopColors

fun GeoPoint.kmTo(other: GeoPoint): Double {
    val metres = FloatArray(1)
    android.location.Location.distanceBetween(latitude, longitude, other.latitude, other.longitude, metres)
    return metres[0] / 1000.0
}

/** Opens the phone app with the number filled in. */
fun Context.dial(phone: String) = open(Intent(Intent.ACTION_DIAL, "tel:$phone".toUri()))

/** Starts turn by turn directions in Google Maps, or in the browser without that app. */
fun Context.navigateTo(place: GeoPoint?, address: String) {
    val to = place?.run { "$latitude,$longitude" } ?: address
    open(Intent(Intent.ACTION_VIEW, "https://www.google.com/maps/dir/?api=1&dir_action=navigate&destination=${Uri.encode(to)}".toUri()))
}

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // A tablet without a phone app, for example. The number and address are on the screen.
    }
}

/** The way as a line, for when there is no map: from the store, past the partner, to the door. [done] goes from 0 to 1. */
@Composable
fun RouteStrip(done: Float, description: String, modifier: Modifier = Modifier) {
    val gone = done.coerceIn(0.02f, 0.98f)
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        ShopIcon(R.drawable.ic_store)
        Box(Modifier.weight(gone).height(4.dp).background(colors.primary, CircleShape))
        Badge(R.drawable.ic_bike)
        Box(Modifier.weight(1 - gone).height(4.dp).background(colors.outlineVariant, CircleShape))
        ShopIcon(R.drawable.ic_house)
    }
}

@Composable
private fun Badge(@DrawableRes icon: Int, small: Boolean = false) {
    val size = if (small) 34.dp else 40.dp
    Box(Modifier.size(size).background(MaterialTheme.shopColors.action, CircleShape), Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.shopColors.onAction) { ShopIcon(icon, modifier = Modifier.size(size * 0.6f)) }
    }
}

/**
 * Store, door and [partner] on Google Maps. Shows all of them until someone moves the map. Only for builds with a key.
 *
 * @param showMe lets the map draw this phone's own position, which needs the location permission
 */
@Composable
fun DeliveryMap(store: GeoPoint, door: GeoPoint?, partner: GeoPoint?, modifier: Modifier = Modifier, showMe: Boolean = false, padding: PaddingValues = PaddingValues()) {
    val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(store.latLng, 14f) }
    var loaded by remember { mutableStateOf(false) }
    var moved by remember { mutableStateOf(false) }
    LaunchedEffect(camera.isMoving) {
        if (camera.isMoving && camera.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE) moved = true
    }
    LaunchedEffect(loaded, store, door, partner) {
        val places = listOfNotNull(partner, door, store.takeIf { partner == null || door == null })
        if (!loaded || moved) return@LaunchedEffect
        if (places.distinct().size < 2) {
            camera.animate(CameraUpdateFactory.newLatLngZoom(places.first().latLng, 16f))
        } else {
            val bounds = LatLngBounds.builder().apply { places.forEach { include(it.latLng) } }.build()
            camera.animate(CameraUpdateFactory.newLatLngBounds(bounds, 120))
        }
    }
    GoogleMap(
        modifier,
        cameraPositionState = camera,
        contentDescription = "Map of the delivery",
        properties = MapProperties(isMyLocationEnabled = showMe, maxZoomPreference = 18f),
        uiSettings = MapUiSettings(mapToolbarEnabled = false, zoomControlsEnabled = false, myLocationButtonEnabled = showMe),
        contentPadding = padding,
        onMapLoaded = { loaded = true },
    ) {
        Place(store, R.drawable.ic_store, "Store")
        door?.let { Place(it, R.drawable.ic_house, "Door") }
        partner?.let { Place(it, R.drawable.ic_bike, "Delivery partner", above = true) }
    }
}

@Composable
@GoogleMapComposable
private fun Place(at: GeoPoint, @DrawableRes icon: Int, name: String, above: Boolean = false) {
    MarkerComposable(
        icon,
        state = rememberUpdatedMarkerState(at.latLng),
        contentDescription = name,
        anchor = Offset(0.5f, 0.5f),
        title = name,
        zIndex = if (above) 1f else 0f,
    ) { Badge(icon, small = !above) }
}

private val GeoPoint.latLng get() = LatLng(latitude, longitude)
