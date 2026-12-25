package com.supermarket.customer.account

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
import com.supermarket.core.ui.LOCATION_PERMISSIONS
import com.supermarket.core.ui.currentLocation
import com.supermarket.core.ui.mayLocate
import com.supermarket.customer.BuildConfig
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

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
            else permission.launch(LOCATION_PERMISSIONS)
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
