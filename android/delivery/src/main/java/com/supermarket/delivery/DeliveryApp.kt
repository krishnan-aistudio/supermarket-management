package com.supermarket.delivery

import android.app.Application
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.KeystoreStore
import com.supermarket.core.push.Push
import com.supermarket.core.push.PushOwner
import kotlinx.coroutines.MainScope

class DeliveryApp : Application(), PushOwner {
    val client: ApiClient by lazy {
        check(BuildConfig.API_URL.isNotEmpty()) { "Build the release with -PreleaseApiUrl=https://…" }
        ApiClient(BuildConfig.API_URL, KeystoreStore(this, "session"))
    }

    override val push by lazy {
        Push(this, client, MainScope(), "DELIVERY_ANDROID", "deliveries", "New deliveries", R.drawable.ic_notification, MainActivity::class.java)
    }

    override fun onCreate() {
        super.onCreate()
        push.start()
    }
}
