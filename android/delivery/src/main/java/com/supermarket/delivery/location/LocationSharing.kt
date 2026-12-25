package com.supermarket.delivery.location

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import com.supermarket.core.ui.Load
import com.supermarket.core.ui.bestProvider
import com.supermarket.core.ui.load
import com.supermarket.core.ui.mayLocatePrecisely
import com.supermarket.delivery.DeliveryApp
import com.supermarket.delivery.MainActivity
import com.supermarket.delivery.R
import com.supermarket.delivery.api.LocationRequest
import com.supermarket.delivery.api.PartnerApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Tells the store where the partner is while there is an order to deliver, also when another app such as Google Maps is in
 * front. It shows a notification for as long as it runs, and it ends itself as soon as the server says that nothing is left
 * to deliver, or that the partner is off duty or signed out.
 */
class LocationSharing : Service() {
    private val scope = MainScope()
    private val latest = MutableStateFlow<Location?>(null)
    private val listener = LocationListenerCompat { latest.value = it }
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = begin()
            if (!running) stopSelf()
        }
        // After Android stopped the app, the open app starts it again. Alone it would not be allowed to locate.
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun begin(): Boolean {
        val manager = getSystemService(LocationManager::class.java)
        val provider = manager.bestProvider() ?: LocationManager.GPS_PROVIDER.takeIf { it in manager.allProviders } ?: return false
        try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            val request = LocationRequestCompat.Builder(EVERY_MS).setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY).build()
            LocationManagerCompat.requestLocationUpdates(manager, provider, request, listener, Looper.getMainLooper())
        } catch (_: SecurityException) {
            return false // The permission was taken away.
        } catch (_: IllegalStateException) {
            return false // The app went to the background just before.
        }
        val api = (application as DeliveryApp).client.service(PartnerApi::class.java)
        scope.launch {
            latest.filterNotNull().collect {
                if (api.tell(it)) delay(EVERY_MS - 1_000) else stopSelf()
            }
        }
        return true
    }

    override fun onDestroy() {
        LocationManagerCompat.removeUpdates(getSystemService(LocationManager::class.java), listener)
        scope.cancel()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Location sharing", NotificationManager.IMPORTANCE_LOW))
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sharing your location")
            .setContentText("The customer can follow the delivery. This ends when it is delivered.")
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    companion object {
        private const val EVERY_MS = 5_000L
        private const val NOTIFICATION = 1
        private const val CHANNEL = "sharing"

        /** Call it while the app is on the screen. Starting it twice does no harm. */
        fun start(context: Context) {
            if (!context.mayLocatePrecisely()) return
            try {
                context.startService(Intent(context, LocationSharing::class.java))
            } catch (_: IllegalStateException) {
                // The app has just left the screen. It tries again when it comes back.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocationSharing::class.java))
        }
    }
}

/** Returns whether to go on. Without a connection the next position is another chance. */
internal suspend fun PartnerApi.tell(at: Location): Boolean {
    val body = LocationRequest(
        at.latitude,
        at.longitude,
        if (at.hasAccuracy()) at.accuracy.coerceAtMost(99_999f) else null,
        if (at.hasSpeed()) at.speed.coerceIn(0f, 100f) else null,
        if (at.hasBearing()) at.bearing.coerceIn(0f, 360f) else null,
    )
    return when (val reply = load { sendLocation(body) }) {
        is Load.Ready -> reply.value.keepTracking
        // Signed out, not a partner any more, or off duty.
        is Load.Failed -> reply.error.status !in setOf(401, 403, 409)
        Load.Busy -> true
    }
}
