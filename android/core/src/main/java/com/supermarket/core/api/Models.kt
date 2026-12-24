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
