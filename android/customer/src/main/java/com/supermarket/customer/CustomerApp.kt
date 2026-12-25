package com.supermarket.customer

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.map.Mapper
import coil3.request.crossfade
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.KeystoreStore
import com.supermarket.core.push.Push
import com.supermarket.core.push.PushOwner
import kotlinx.coroutines.MainScope

class CustomerApp : Application(), SingletonImageLoader.Factory, PushOwner {
    val client: ApiClient by lazy {
        check(BuildConfig.API_URL.isNotEmpty()) { "Build the release with -PreleaseApiUrl=https://…" }
        ApiClient(BuildConfig.API_URL, KeystoreStore(this, "session"))
    }

    override val push by lazy {
        Push(this, client, MainScope(), "CUSTOMER_ANDROID", "orders", "Your orders", R.drawable.ic_notification, MainActivity::class.java)
    }

    override fun onCreate() {
        super.onCreate()
        push.start()
    }

    override fun newImageLoader(context: PlatformContext) = imageLoader(context, client)
}

/** Loads pictures whose address is relative to the API, as well as full ones. */
fun imageLoader(context: PlatformContext, client: ApiClient): ImageLoader =
    ImageLoader.Builder(context)
        .components { add(Mapper<String, String> { path, _ -> client.absolute(path) }) }
        .crossfade(true)
        .build()
