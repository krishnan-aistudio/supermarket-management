package com.supermarket.core.api

import kotlinx.serialization.Serializable

// The shapes in docs/openapi.json. Fields that may be missing have a default of null.

@Serializable
data class User(
    val id: String,
    val phone: String,
    val fullName: String? = null,
    val email: String? = null,
    val emailVerified: Boolean = false,
    val hasPassword: Boolean = false,
)

@Serializable
data class Tokens(
    val accessToken: String,
    val accessTokenExpiresAt: String,
    val refreshToken: String,
    val newAccount: Boolean = false,
    val user: User,
)

@Serializable
data class Challenge(val challengeId: String, val resendAfterSeconds: Long)

/** Holds either tokens, or a challenge when the account also needs a code. */
@Serializable
data class LoginReply(val tokens: Tokens? = null, val challenge: Challenge? = null)

@Serializable data class PhoneRequest(val phone: String)
@Serializable data class CodeRequest(val challengeId: String, val code: String)
@Serializable data class LoginRequest(val identifier: String, val password: String)
@Serializable data class ResetPasswordRequest(val challengeId: String, val code: String, val newPassword: String)
@Serializable data class RefreshRequest(val refreshToken: String)
@Serializable data class NameRequest(val fullName: String)
@Serializable data class EmailRequest(val email: String)
@Serializable data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

@Serializable
data class Store(val name: String, val addressLine1: String, val city: String, val pincode: String, val latitude: Double, val longitude: Double)

/** Addresses may be relative to the API, such as /media/a.jpg. */
@Serializable data class Image(val url: String, val thumbnailUrl: String)

@Serializable
data class Category(
    val id: String,
    val name: String,
    val slug: String,
    val image: Image? = null,
    val children: List<Category> = emptyList(),
)

@Serializable data class CategoryRef(val name: String, val slug: String)
@Serializable data class Brand(val id: String, val name: String, val slug: String)

@Serializable
enum class BannerLink { NONE, CATEGORY, PRODUCT, OFFER, URL }

@Serializable
data class Banner(val id: String, val title: String, val image: Image, val linkType: BannerLink = BannerLink.NONE, val linkValue: String? = null)

@Serializable
enum class FoodType { VEGAN, VEG, EGG, NON_VEG }

@Serializable
data class Variant(
    val id: String,
    val sku: String,
    val name: String,
    val unit: String,
    val unitQuantity: Double,
    val mrp: Double,
    val sellingPrice: Double,
    val discountPercent: Int = 0,
    val availableStock: Double,
    val maxPerOrder: Double? = null,
    val barcode: String? = null,
    val earliestExpiry: String? = null,
    val soldByWeight: Boolean = false,
)

@Serializable
data class ProductCard(
    val id: String,
    val slug: String,
    val name: String,
    val foodType: FoodType? = null,
    val image: Image? = null,
    val inStock: Boolean,
    val variants: List<Variant>,
)

@Serializable data class Picture(val url: String, val thumbnailUrl: String, val altText: String = "", val variantId: String? = null)

@Serializable
data class Product(
    val id: String,
    val slug: String,
    val name: String,
    val description: String? = null,
    val brand: Brand? = null,
    val category: CategoryRef,
    val foodType: FoodType? = null,
    val gstRate: Double,
    val images: List<Picture> = emptyList(),
    val variants: List<Variant>,
)

@Serializable data class Page<T>(val items: List<T>, val page: Int, val totalItems: Long, val totalPages: Int)

@Serializable
data class Home(val banners: List<Banner>, val categories: List<Category>, val todaysOffers: List<ProductCard>, val bestSellers: List<ProductCard>)

@Serializable
data class PersonalHome(val recentlyPurchased: List<ProductCard>, val frequentlyOrdered: List<ProductCard>, val recommended: List<ProductCard>)

@Serializable
enum class Diet { NONE, VEGETARIAN, EGGETARIAN, VEGAN, JAIN }

@Serializable
enum class Substitution { ASK, ALLOW, NEVER }

/** Read from the profile and sent back whole. Every value is sent, so nothing is left to a default on the server. */
@Serializable
data class Preferences(
    val householdSize: Int? = null,
    val dietaryPreference: Diet = Diet.NONE,
    val substitutionPolicy: Substitution = Substitution.ASK,
    val allergies: List<String> = emptyList(),
    val marketingOptIn: Boolean = false,
)

@Serializable
data class Address(
    val id: String,
    val label: String,
    val recipientName: String,
    val recipientPhone: String,
    val line1: String,
    val line2: String? = null,
    val landmark: String? = null,
    val city: String,
    val state: String,
    val pincode: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val deliveryInstructions: String? = null,
    val isDefault: Boolean = false,
)

@Serializable
data class AddressRequest(
    val label: String,
    val recipientName: String,
    val recipientPhone: String,
    val line1: String,
    val line2: String? = null,
    val landmark: String? = null,
    val city: String,
    val state: String,
    val pincode: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val deliveryInstructions: String? = null,
    val makeDefault: Boolean = false,
)

@Serializable
enum class LineProblem { UNAVAILABLE, OUT_OF_STOCK, NOT_ENOUGH_STOCK, OVER_LIMIT }

/** A line with a problem is not in the totals, and blocks checkout. */
@Serializable
data class CartLine(
    val variantId: String,
    val slug: String,
    val name: String,
    val variantName: String,
    val image: Image? = null,
    val soldByWeight: Boolean = false,
    val quantity: Double,
    val availableStock: Double,
    val maxPerOrder: Double? = null,
    val unitPrice: Double,
    val lineTotal: Double,
    val problem: LineProblem? = null,
)

@Serializable data class CartCoupon(val code: String, val description: String? = null, val discount: Double, val problem: String? = null)

@Serializable data class CartDelivery(val fee: Double, val minOrderValue: Double, val shortOfMinimum: Double, val shortOfFree: Double? = null)

/** [delivery] is there once an address is given that the store delivers to. */
@Serializable
data class Cart(
    val items: List<CartLine>,
    val mrpTotal: Double,
    val itemsTotal: Double,
    val coupon: CartCoupon? = null,
    val discount: Double,
    val delivery: CartDelivery? = null,
    val taxTotal: Double,
    val total: Double,
    val canCheckout: Boolean,
)

@Serializable data class QuantityRequest(val quantity: Double)
@Serializable data class CouponRequest(val code: String)

@Serializable data class DeliverySlot(val id: String, val startsAt: String, val endsAt: String, val full: Boolean)
@Serializable data class DeliveryDay(val date: String, val slots: List<DeliverySlot>)

@Serializable
data class CheckoutOptions(
    val delivers: Boolean,
    val standardFee: Double? = null,
    val freeDeliveryThreshold: Double? = null,
    val expressFee: Double? = null,
    val slots: List<DeliveryDay> = emptyList(),
    val onlinePayment: Boolean,
)

@Serializable
enum class DeliveryType { STANDARD, EXPRESS }

@Serializable
enum class PaymentMethod { COD, CASH, UPI, CARD }

@Serializable
enum class PaymentStatus { PENDING, PAID, FAILED, PARTIALLY_REFUNDED, REFUNDED }

@Serializable
enum class OrderStatus {
    ORDER_PLACED, ORDER_CONFIRMED, PICKING_IN_PROGRESS, PACKED, READY_FOR_DISPATCH, DELIVERY_ASSIGNED, PICKED_UP,
    OUT_FOR_DELIVERY, ARRIVING_SOON, DELIVERED, DELIVERY_FAILED, RETURNED, CANCELLED;

    val isOnItsWay: Boolean get() = this in DELIVERY_ASSIGNED..ARRIVING_SOON
    val isFinal: Boolean get() = this == DELIVERED || this == RETURNED || this == CANCELLED
}

@Serializable
data class PlaceOrderRequest(
    val addressId: String,
    val deliveryType: DeliveryType,
    val slotId: String? = null,
    val deliveryDate: String? = null,
    val paymentMethod: PaymentMethod,
    val expectedTotal: Double,
)

@Serializable data class ItemPreview(val name: String, val image: Image? = null)

@Serializable
data class OrderSummary(
    val id: String,
    val orderNumber: String,
    val placedAt: String,
    val status: OrderStatus,
    val awaitingPayment: Boolean,
    val total: Double,
    val itemCount: Int,
    val preview: List<ItemPreview>,
)

@Serializable
data class OrderLine(
    val id: String,
    val slug: String? = null,
    val name: String,
    val variantName: String,
    val image: Image? = null,
    val quantity: Double,
    val pickedQuantity: Double? = null,
    val unitPrice: Double,
    val discount: Double,
    val lineTotal: Double,
) {
    val received: Double get() = pickedQuantity ?: quantity
}

@Serializable
data class OrderAddress(
    val recipientName: String,
    val line1: String,
    val line2: String? = null,
    val landmark: String? = null,
    val city: String,
    val state: String,
    val pincode: String,
)

@Serializable data class DeliveryTime(val type: DeliveryType, val date: String? = null, val startsAt: String? = null, val endsAt: String? = null)
@Serializable data class TimelineEntry(val status: OrderStatus, val at: String)

@Serializable
enum class RefundStatus { REQUESTED, PROCESSING, COMPLETED, FAILED, REJECTED }

@Serializable data class Refund(val id: String, val amount: Double, val reason: String, val status: RefundStatus)

@Serializable
enum class IssueType { MISSING, DAMAGED, EXPIRED, WRONG_ITEM }

@Serializable
enum class IssueStatus { OPEN, APPROVED, REJECTED }

@Serializable
data class Issue(val id: String, val itemName: String, val type: IssueType, val quantity: Double, val status: IssueStatus, val resolution: String? = null)

@Serializable
data class Order(
    val id: String,
    val orderNumber: String,
    val placedAt: String,
    val status: OrderStatus,
    val paymentMethod: PaymentMethod,
    val paymentStatus: PaymentStatus,
    /** Only while a payment is awaited. */
    val payBefore: String? = null,
    val delivery: DeliveryTime,
    val address: OrderAddress,
    val items: List<OrderLine>,
    val itemsTotal: Double,
    val discount: Double,
    val couponCode: String? = null,
    val deliveryFee: Double,
    val taxTotal: Double,
    val total: Double,
    val timeline: List<TimelineEntry>,
    val refunds: List<Refund> = emptyList(),
    val issues: List<Issue> = emptyList(),
    val invoiceNumber: String? = null,
    val cancellationReason: String? = null,
    val canCancel: Boolean,
    val canReportIssue: Boolean,
)

/** What the payment page needs. [amount] is in paise. */
@Serializable
data class PaymentSession(
    val provider: String,
    val key: String,
    val providerOrderId: String,
    val amount: Long,
    val currency: String,
    val method: PaymentMethod,
)

/** What the payment page gives back once the customer has paid. */
@Serializable data class PaymentProof(val paymentId: String, val signature: String)
@Serializable data class SimulatedPayment(val succeed: Boolean)
@Serializable data class CancelRequest(val reason: String)
@Serializable data class ReorderResult(val unavailable: List<String>)
@Serializable data class ProblemReport(val itemId: String, val type: IssueType, val quantity: Double, val description: String? = null)
@Serializable data class ReportRequest(val problems: List<ProblemReport>)

@Serializable data class GeoPoint(val latitude: Double, val longitude: Double)

@Serializable
enum class VehicleType { BICYCLE, MOTORCYCLE, SCOOTER, THREE_WHEELER, VAN }

@Serializable
data class Courier(
    val name: String,
    val phone: String,
    val photo: Image? = null,
    val vehicleType: VehicleType? = null,
    val registrationNumber: String? = null,
)

/** Where an order is. [courier] is there from accepting the order until it is delivered. */
@Serializable
data class Tracking(
    val orderId: String,
    val status: OrderStatus,
    val storeName: String,
    val store: GeoPoint,
    val destination: GeoPoint? = null,
    val courier: Courier? = null,
    val position: GeoPoint? = null,
    val positionAt: String? = null,
    val finishingAnotherDelivery: Boolean = false,
    val distanceKm: Double? = null,
    val estimatedArrivalAt: String? = null,
    val deliveryCode: String? = null,
)

/** [app] is CUSTOMER_ANDROID or DELIVERY_ANDROID. */
@Serializable data class DeviceRequest(val app: String, val installationId: String)
