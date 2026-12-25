package com.supermarket.delivery.api

import com.supermarket.core.api.DeliveryTime
import com.supermarket.core.api.GeoPoint
import com.supermarket.core.api.OrderStatus
import com.supermarket.core.api.VehicleType
import kotlinx.serialization.Serializable
import okhttp3.MultipartBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/** What delivery partners can do. Every call throws an ApiError when it fails. */
interface PartnerApi {
    @GET("api/v1/delivery/me") suspend fun me(): Partner
    @PUT("api/v1/delivery/duty") suspend fun setDuty(@Body body: DutyRequest): Partner
    @GET("api/v1/delivery/assignments") suspend fun assignments(): List<Assignment>
    @POST("api/v1/delivery/assignments/{id}/accept") suspend fun accept(@Path("id") id: String): Assignment
    @POST("api/v1/delivery/assignments/{id}/reject") suspend fun decline(@Path("id") id: String, @Body body: DeclineRequest): Assignment
    @POST("api/v1/delivery/assignments/{id}/status") suspend fun report(@Path("id") id: String, @Body body: StepRequest): Assignment
    @Multipart
    @POST("api/v1/delivery/assignments/{id}/photo")
    suspend fun addPhoto(@Path("id") id: String, @Part file: MultipartBody.Part): Assignment
    @POST("api/v1/delivery/location") suspend fun sendLocation(@Body body: LocationRequest): TrackingReply
    /** Today without a [date]. */
    @GET("api/v1/delivery/day") suspend fun day(@Query("date") date: String? = null): WorkDay
}

@Serializable data class Vehicle(val type: VehicleType, val registrationNumber: String? = null, val capacityKg: Double)

@Serializable
data class Partner(
    val id: String,
    val code: String,
    val name: String,
    val onDuty: Boolean,
    val vehicle: Vehicle? = null,
    val licenceExpiresOn: String,
    val showsEarnings: Boolean = false,
)

@Serializable data class DutyRequest(val onDuty: Boolean, val position: GeoPoint? = null)

@Serializable enum class AssignmentStatus { OFFERED, ACCEPTED, REJECTED, EXPIRED, REASSIGNED, COMPLETED, FAILED, CANCELLED }

@Serializable data class PickupPlace(val name: String, val phone: String? = null, val address: String, val place: GeoPoint)

@Serializable
data class DropOff(
    val name: String,
    val phone: String,
    val address: String,
    val landmark: String? = null,
    val instructions: String? = null,
    val place: GeoPoint? = null,
)

/** An order to deliver. The [customer] is known only after accepting it. */
@Serializable
data class Assignment(
    val id: String,
    val orderNumber: String,
    val status: AssignmentStatus,
    val orderStatus: OrderStatus,
    val offerExpiresAt: String? = null,
    val area: String,
    val distanceKm: Double? = null,
    val itemCount: Int,
    val loadKg: Double,
    /** 0 when the order is paid. */
    val cashToCollect: Double,
    val earning: Double? = null,
    val deliveryTime: DeliveryTime,
    val store: PickupPlace,
    val customer: DropOff? = null,
    val hasPhoto: Boolean = false,
    /** Too many wrong codes. The store has to finish this delivery. */
    val codeLocked: Boolean = false,
)

@Serializable data class DeclineRequest(val reason: String? = null)

@Serializable enum class Step { PICKED_UP, OUT_FOR_DELIVERY, ARRIVING_SOON, DELIVERED, DELIVERY_FAILED }

@Serializable
data class StepRequest(val status: Step, val reason: String? = null, val code: String? = null, val cashCollected: Boolean = false)

@Serializable
data class LocationRequest(
    val latitude: Double,
    val longitude: Double,
    val accuracyMetres: Float? = null,
    val speedMps: Float? = null,
    val headingDegrees: Float? = null,
)

@Serializable data class TrackingReply(val keepTracking: Boolean)

@Serializable
data class PastDelivery(
    val id: String,
    val orderNumber: String,
    val area: String,
    val status: AssignmentStatus,
    val endedAt: String,
    val reason: String? = null,
    val earning: Double? = null,
    val cashCollected: Double,
)

@Serializable
data class WorkDay(
    val date: String,
    val completed: Int,
    val failed: Int,
    val earnings: Double? = null,
    val cashCollected: Double,
    val deliveries: List<PastDelivery>,
)
