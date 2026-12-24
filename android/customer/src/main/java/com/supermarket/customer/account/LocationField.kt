package com.supermarket.customer.account

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import android.os.CancellationSignal
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.rememberCameraPositionState
import com.supermarket.core.R
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.shopColors
import com.supermarket.customer.BuildConfig
import kotlin.coroutines.resume
import kotlin.math.roundToLong
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

data class Point(val latitude: Double, val longitude: Double)

/** The database keeps six decimals, which is about ten centimetres. */
private fun point(latitude: Double, longitude: Double): Point {
    fun round(value: Double) = (value * 1e6).roundToLong() / 1e6
    return Point(round(latitude), round(longitude))
}

/**
 * Marks where the door is. With a Google Maps key people move a map under a pin; without one they can still use their
 * phone's position.
 */
@Composable
fun LocationField(value: Point?, storeAt: Point?, onChange: (Point?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }

    fun locate() {
        busy = true
        scope.launch {
            val found = context.currentLocation()
            busy = false
            if (found == null) problem = "We could not find your position. Turn on location, or try again near a window."
            else onChange(point(found.latitude, found.longitude))
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (answers.values.any { it }) locate() else problem = "Location is turned off for this app. You can allow it in your phone's settings."
    }

    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium).padding(16.dp)) {
        Text("Location on the map", style = MaterialTheme.typography.titleSmall)
        Text(
            if (value == null) "Optional. It helps the delivery partner find your door." else "Saved at ${value.latitude}, ${value.longitude}",
            color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.shopColors.inStock,
            style = MaterialTheme.typography.bodyMedium,
        )
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        ActionButton("Use where I am now", {
            problem = null
            if (context.mayLocate()) locate()
            else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }, Modifier.padding(top = 10.dp), busy, quiet = true, icon = R.drawable.ic_locate_fixed)
        Row {
            if (BuildConfig.HAS_MAPS) PlainButton("Choose on the map", { picking = true })
            if (value != null) PlainButton("Remove", { onChange(null) })
        }
    }
    if (picking) {
        MapPicker(value ?: storeAt, value != null, { picking = false }) {
            picking = false
            onChange(it)
        }
    }
}

/** The pin stays in the middle and the map moves under it, which is easier with one thumb than dragging a pin. */
@Composable
private fun MapPicker(start: Point?, close: Boolean, onClose: () -> Unit, onPick: (Point) -> Unit) {
    val centre = start ?: Point(20.59, 78.96)
    val zoom = if (close) 18f else if (start != null) 14f else 4f
    val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(LatLng(centre.latitude, centre.longitude), zoom) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                BackBar("Move the map to your door", onClose)
                Box(Modifier.weight(1f), Alignment.Center) {
                    GoogleMap(Modifier.fillMaxSize(), cameraPositionState = camera)
                    // The tip of the pin, not its middle, marks the place.
                    ShopIcon(R.drawable.ic_map_pin, "Your pin", Modifier.size(44.dp).offset(y = (-20).dp))
                }
                ActionButton("Use this place", {
                    camera.position.target.let { onPick(point(it.latitude, it.longitude)) }
                }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), enabled = !camera.isMoving)
            }
        }
    }
}

private fun Context.mayLocate() = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    .any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

/** Asks the phone once, for at most 15 seconds. Works with or without Google Play services. */
@SuppressLint("MissingPermission") // LocationField checks it first.
private suspend fun Context.currentLocation(): Location? {
    val manager = getSystemService(LocationManager::class.java) ?: return null
    val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return null
    return withTimeoutOrNull(15_000) {
        suspendCancellableCoroutine { result ->
            val signal = CancellationSignal()
            result.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(this@currentLocation)) { result.resume(it) }
        }
    }
}
