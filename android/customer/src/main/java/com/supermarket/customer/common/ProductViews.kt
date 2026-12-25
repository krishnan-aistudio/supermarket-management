package com.supermarket.customer.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.supermarket.core.R
import com.supermarket.core.api.FoodType
import com.supermarket.core.api.ProductCard
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.Skeleton
import com.supermarket.core.design.shopColors
import com.supermarket.core.ui.label
import com.supermarket.core.ui.rupees
import com.supermarket.customer.cart.CartButton

private val Grey = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** A picture from the store. Shows a mark when there is none, or it does not load. */
@Composable
fun Picture(url: String?, label: String?, modifier: Modifier = Modifier, faded: Boolean = false) {
    var failed by remember(url) { mutableStateOf(false) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        if (url == null || failed) {
            ShopIcon(R.drawable.ic_image_off, null, Modifier.size(28.dp).alpha(0.5f))
        } else {
            AsyncImage(
                model = url,
                contentDescription = label,
                modifier = Modifier.fillMaxSize().alpha(if (faded) 0.45f else 1f),
                onError = { failed = true },
                contentScale = ContentScale.Crop,
                colorFilter = if (faded) Grey else null,
            )
        }
    }
}

/** The square-and-dot mark that Indian food packs carry: green for vegetarian, brown for not. */
@Composable
fun FoodMark(type: FoodType, size: Dp = 14.dp) {
    val colour = when (type) {
        FoodType.VEGAN, FoodType.VEG -> Color(0xFF12833F)
        FoodType.EGG -> Color(0xFFC98A00)
        FoodType.NON_VEG -> Color(0xFF9C3515)
    }
    Canvas(Modifier.size(size).semantics { contentDescription = type.label }) {
        val u = this.size.width / 14
        val corner = CornerRadius(1.5f * u)
        drawRoundRect(Color.White, Offset(u, u), Size(12 * u, 12 * u), corner)
        drawRoundRect(colour, Offset(u, u), Size(12 * u, 12 * u), corner, Stroke(1.6f * u))
        if (type == FoodType.NON_VEG) {
            val triangle = Path().apply {
                moveTo(7 * u, 3.6f * u)
                lineTo(10.6f * u, 10 * u)
                lineTo(3.4f * u, 10 * u)
                close()
            }
            drawPath(triangle, colour)
        } else {
            drawCircle(colour, 3 * u, Offset(7 * u, 7 * u))
        }
    }
}

@Composable
fun OfferTag(percent: Int, modifier: Modifier = Modifier) {
    Text(
        "$percent% off",
        modifier.background(MaterialTheme.shopColors.offer, MaterialTheme.shapes.extraSmall).padding(horizontal = 6.dp, vertical = 2.dp),
        MaterialTheme.shopColors.onOffer,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
fun Price(price: Double, mrp: Double, style: TextStyle = MaterialTheme.typography.titleMedium) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(rupees(price), Modifier.alignByBaseline(), style = style)
        if (price < mrp) {
            Text(
                rupees(mrp),
                Modifier.alignByBaseline().semantics { contentDescription = "MRP ${rupees(mrp)}" },
                MaterialTheme.colorScheme.onSurfaceVariant,
                textDecoration = TextDecoration.LineThrough,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun ProductTile(product: ProductCard, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val shown = product.variants.firstOrNull() ?: return
    Column(modifier.clip(MaterialTheme.shapes.medium).clickable { onOpen(product.slug) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)) {
            Picture(product.image?.thumbnailUrl, null, Modifier.fillMaxSize(), faded = !product.inStock)
            if (!product.inStock) {
                Text(
                    "Out of stock",
                    Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background, MaterialTheme.shapes.extraSmall).padding(4.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleSmall,
                )
            } else if (shown.discountPercent > 0) {
                OfferTag(shown.discountPercent, Modifier.padding(8.dp))
            }
        }
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp)) {
            Text(product.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            product.foodType?.let { Box(Modifier.padding(top = 3.dp)) { FoodMark(it) } }
        }
        val others = product.variants.size - 1
        val sizes = if (others == 0) shown.name else "${shown.name}, $others more ${if (others == 1) "size" else "sizes"}"
        Text(sizes, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        Box(Modifier.padding(top = 2.dp, bottom = 6.dp)) { Price(shown.sellingPrice, shown.mrp) }
        CartButton(product.name, shown)
    }
}

@Composable
fun TileSkeleton(modifier: Modifier = Modifier) {
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Skeleton(Modifier.fillMaxWidth().aspectRatio(1f))
        Skeleton(Modifier.fillMaxWidth(0.8f).height(16.dp))
        Skeleton(Modifier.fillMaxWidth(0.4f).height(16.dp))
    }
}

/** A titled row of products that scrolls sideways. Null [products] are still loading; none at all show nothing. */
@Composable
fun ProductRail(title: String, products: List<ProductCard>?, onOpen: (String) -> Unit, modifier: Modifier = Modifier, onMore: (() -> Unit)? = null) {
    if (products?.isEmpty() == true) return
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (onMore != null) PlainButton("See all", onMore) else Box(Modifier.height(48.dp))
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (products == null) items(4) { TileSkeleton(Modifier.width(TILE)) }
            else items(products, { it.id }) { ProductTile(it, onOpen, Modifier.width(TILE)) }
        }
    }
}

private val TILE = 152.dp
