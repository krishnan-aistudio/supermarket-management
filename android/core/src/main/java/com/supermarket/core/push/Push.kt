package com.supermarket.core.push

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.DeviceRequest
import com.supermarket.core.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** An application that shows push messages. */
interface PushOwner {
    val push: Push
}

/**
 * Tells the server which phone belongs to whoever is signed in, and shows what it sends. Does nothing in a build without a
 * Firebase project.
 *
 * @param app     the name the server has for this app
 * @param channel the server names the same one
 */
class Push(
    private val context: Context,
    private val client: ApiClient,
    private val scope: CoroutineScope,
    private val app: String,
    private val channel: String,
    private val channelName: String,
    @param:DrawableRes private val icon: Int,
    private val opens: Class<out Activity>,
) {
    private val saved = context.getSharedPreferences("push", Context.MODE_PRIVATE)

    val isPossible: Boolean get() = FirebaseApp.getApps(context).isNotEmpty()

    /** Whether to ask for the permission that newer phones need. */
    fun needsPermission(): Boolean = isPossible && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    fun start() {
        if (!isPossible) return
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_HIGH))
        scope.launch {
            client.session.state.map { it?.user?.id }.distinctUntilChanged().collect { user ->
                if (user != null) {
                    FirebaseMessaging.getInstance().register()
                    tellServer()
                }
            }
        }
    }

    internal fun registered(installationId: String) {
        saved.edit { putString(ID, installationId) }
        scope.launch { tellServer() }
    }

    /** If this fails, the next start of the app tries again. */
    private suspend fun tellServer() {
        val id = saved.getString(ID, null) ?: return
        if (client.session.state.value != null) load { client.shop.registerDevice(DeviceRequest(app, id)) }
    }

    /** Android shows messages by itself while the app is closed. This is for when it is open. */
    internal fun show(message: RemoteMessage) {
        val note = message.notification ?: return
        val open = Intent(context, opens).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        message.data.forEach { (name, value) -> open.putExtra(name, value) }
        val id = message.data.values.firstOrNull().hashCode()
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(icon)
            .setContentTitle(note.title)
            .setContentText(note.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(note.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // The person does not want notifications. The app itself shows the same.
        }
    }

    private companion object {
        const val ID = "installation"
    }
}

class PushService : FirebaseMessagingService() {
    private val push get() = (application as? PushOwner)?.push

    override fun onRegistered(installationId: String) {
        push?.registered(installationId)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        push?.show(message)
    }
}
