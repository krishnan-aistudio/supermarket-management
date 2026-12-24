package com.supermarket.core.api

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** What customers can do. Every call throws [ApiError] when it fails. */
interface ShopApi {
    @POST("api/v1/auth/request-otp") suspend fun requestCode(@Body body: PhoneRequest): Challenge
    @POST("api/v1/auth/verify-otp") suspend fun verifyCode(@Body body: CodeRequest): Tokens
    @POST("api/v1/auth/login") suspend fun login(@Body body: LoginRequest): LoginReply
    @POST("api/v1/auth/password/forgot") suspend fun forgotPassword(@Body body: PhoneRequest): Challenge
    @POST("api/v1/auth/password/reset") suspend fun resetPassword(@Body body: ResetPasswordRequest)
    @POST("api/v1/auth/logout") suspend fun logout()

    @PATCH("api/v1/users/me") suspend fun rename(@Body body: NameRequest): User
    @POST("api/v1/users/me/email") suspend fun changeEmail(@Body body: EmailRequest): Challenge
    @POST("api/v1/users/me/email/verify") suspend fun verifyEmail(@Body body: CodeRequest): User
    @PUT("api/v1/users/me/password") suspend fun changePassword(@Body body: ChangePasswordRequest)

    @GET("api/v1/store") suspend fun store(): Store
    @GET("api/v1/home") suspend fun home(): Home
    @GET("api/v1/home/personal") suspend fun personalHome(): PersonalHome
    @GET("api/v1/categories") suspend fun categories(): List<Category>
    @GET("api/v1/brands") suspend fun brands(@Query("category") category: String?): List<Brand>

    @GET("api/v1/products")
    suspend fun products(
        @Query("q") q: String? = null,
        @Query("category") category: String? = null,
        @Query("brand") brands: List<String> = emptyList(),
        @Query("minPrice") minPrice: Int? = null,
        @Query("maxPrice") maxPrice: Int? = null,
        @Query("inStock") inStock: Boolean? = null,
        @Query("onOffer") onOffer: Boolean? = null,
        @Query("foodType") foodTypes: List<@JvmSuppressWildcards FoodType> = emptyList(),
        @Query("sort") sort: String? = null,
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 24,
    ): Page<ProductCard>

    @GET("api/v1/products/{slug}") suspend fun product(@Path("slug") slug: String): Product
    @GET("api/v1/products/{slug}/similar") suspend fun similar(@Path("slug") slug: String): List<ProductCard>

    @GET("api/v1/customers/me/profile") suspend fun preferences(): Preferences
    @PUT("api/v1/customers/me/preferences") suspend fun savePreferences(@Body body: Preferences): Preferences
    @GET("api/v1/customers/me/addresses") suspend fun addresses(): List<Address>
    @POST("api/v1/customers/me/addresses") suspend fun addAddress(@Body body: AddressRequest): Address
    @PUT("api/v1/customers/me/addresses/{id}") suspend fun changeAddress(@Path("id") id: String, @Body body: AddressRequest): Address
    @POST("api/v1/customers/me/addresses/{id}/default") suspend fun makeDefault(@Path("id") id: String): Address
    @DELETE("api/v1/customers/me/addresses/{id}") suspend fun deleteAddress(@Path("id") id: String)
}
