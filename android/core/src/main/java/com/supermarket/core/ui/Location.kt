package com.supermarket.core.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

fun Context.mayLocate(): Boolean = LOCATION_PERMISSIONS.any(::has)
fun Context.mayLocatePrecisely(): Boolean = has(Manifest.permission.ACCESS_FINE_LOCATION)

private fun Context.has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** The best source of positions that is switched on. Works with or without Google Play services. */
fun LocationManager.bestProvider(): String? =
    listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .firstOrNull { it in allProviders && isProviderEnabled(it) }

/** Asks the phone once, for at most [patience] milliseconds. Check [mayLocate] first. */
@SuppressLint("MissingPermission")
suspend fun Context.currentLocation(patience: Long = 15_000): Location? {
    val manager = getSystemService(LocationManager::class.java) ?: return null
    val provider = manager.bestProvider() ?: return null
    return withTimeoutOrNull(patience) {
        suspendCancellableCoroutine { result ->
            val signal = CancellationSignal()
            result.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(this@currentLocation)) { result.resume(it) }
        }
    }
}
