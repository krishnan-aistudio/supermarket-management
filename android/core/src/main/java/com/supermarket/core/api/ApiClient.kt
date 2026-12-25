package com.supermarket.core.api

import java.io.IOException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.create

val apiJson = Json {
    ignoreUnknownKeys = true
    // Leaves missing values out of requests, and reads a value this version does not know as the default.
    explicitNulls = false
    coerceInputValues = true
    encodeDefaults = true
}

private val JSON = "application/json".toMediaType()

/** The API and the session that signs its requests. */
class ApiClient(baseUrl: String, store: SecretStore, http: OkHttpClient = OkHttpClient()) {
    private val base: HttpUrl = baseUrl.trimEnd('/').plus('/').toHttpUrl()
    private val plain = http.newBuilder().addInterceptor(::explainFailure).build()

    val session = Session(store) { refreshToken -> renew(refreshToken) }

    val shop: ShopApi = Retrofit.Builder()
        .baseUrl(base)
        // Signing goes first, so that it sees failures already explained and can try again.
        .client(http.newBuilder().addInterceptor(::sign).addInterceptor(::explainFailure).build())
        .addConverterFactory(apiJson.asConverterFactory(JSON))
        .build()
        .create()

    /** Turns an address such as /media/a.jpg into a full one. */
    fun absolute(path: String): String = base.resolve(path)?.toString() ?: path

    private fun renew(refreshToken: String): Tokens? {
        val body = apiJson.encodeToString(RefreshRequest(refreshToken)).toRequestBody(JSON)
        val request = Request.Builder().url(absolute("api/v1/auth/refresh")).post(body).build()
        return try {
            plain.newCall(request).execute().use { apiJson.decodeFromString<Tokens>(it.body.string()) }
        } catch (e: ApiError) {
            if (e.status == 401 || e.status == 400) null else throw e
        }
    }

    private fun sign(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        val signsIn = "/api/v1/auth/" in path && !path.endsWith("/logout")
        val token = if (signsIn) null else session.accessToken()
        return try {
            chain.proceed(request.signedWith(token))
        } catch (e: ApiError) {
            if (e.status != 401 || token == null) throw e
            // The session may have been ended elsewhere. Try once with a new token, or as a visitor.
            chain.proceed(request.signedWith(session.accessToken(rejected = token)))
        }
    }

    private fun Request.signedWith(token: String?): Request =
        if (token == null) this else newBuilder().header("Authorization", "Bearer $token").build()
}

private fun explainFailure(chain: Interceptor.Chain): Response {
    val response = try {
        chain.proceed(chain.request())
    } catch (_: IOException) {
        throw ApiError.offline()
    }
    if (response.isSuccessful) return response
    throw response.use(ApiError::from)
}
