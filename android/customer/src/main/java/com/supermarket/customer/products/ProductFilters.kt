package com.supermarket.customer.products

import com.supermarket.core.api.FoodType
import kotlinx.serialization.Serializable

/** The diets a customer can filter by, each with everything that fits it. */
enum class DietFilter(val label: String, val foodTypes: List<FoodType>) {
    VEGETARIAN("Vegetarian", listOf(FoodType.VEGAN, FoodType.VEG)),
    VEGAN("Vegan", listOf(FoodType.VEGAN)),
    EGG("Vegetarian and egg", listOf(FoodType.VEGAN, FoodType.VEG, FoodType.EGG)),
    MEAT("Meat and seafood only", listOf(FoodType.NON_VEG)),
}

/** Named as the API names them. */
enum class Sort(val label: String) {
    RELEVANCE("Best match"),
    PRICE_LOW("Price: low to high"),
    PRICE_HIGH("Price: high to low"),
    DISCOUNT("Biggest discount"),
    NEWEST("Newest first"),
}

@Serializable
data class ProductFilters(
    val inStock: Boolean = false,
    val onOffer: Boolean = false,
    val diet: DietFilter? = null,
    val minPrice: Int? = null,
    val maxPrice: Int? = null,
    val brands: Set<String> = emptySet(),
    val sort: Sort = Sort.RELEVANCE,
) {
    /** How many choices narrow the list, for the badge on the button. Sorting is not one. */
    val count: Int
        get() = listOf(inStock, onOffer, diet != null, minPrice != null, maxPrice != null).count { it } + brands.size
}
