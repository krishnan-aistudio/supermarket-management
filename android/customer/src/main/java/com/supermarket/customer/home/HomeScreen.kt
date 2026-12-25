package com.supermarket.customer.home

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.api.Banner
import com.supermarket.core.api.BannerLink
import com.supermarket.core.api.Category
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.Notice
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.Skeleton
import com.supermarket.customer.R
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.Picture
import com.supermarket.customer.common.ProductRail
import com.supermarket.customer.common.shopViewModel
import com.supermarket.core.R as CoreR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onSearch: () -> Unit,
    onProduct: (String) -> Unit,
    onCategory: (name: String, slug: String) -> Unit,
    onOffers: () -> Unit,
    onSignIn: () -> Unit,
) {
    val model = shopViewModel { HomeViewModel(it) }
    val state by model.state.collectAsStateWithLifecycle()
    val home = state.home.ready
    val mine = state.mine

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_logo), null, Modifier.size(28.dp))
            Text(state.storeName.orEmpty(), Modifier.semantics { heading() }, MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
        }
        SearchPill(onSearch, Modifier.padding(horizontal = 16.dp))
        PullToRefreshBox(state.refreshing, model::refresh, Modifier.padding(top = 12.dp).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                (state.home as? Load.Failed)?.let {
                    item { Notice("The shop did not load", it.error.message, action = "Try again", onAction = model::refresh) }
                    return@LazyColumn
                }
                if (home?.banners?.isEmpty() != true) item("banners") { Banners(home?.banners, onProduct, onCategory, onOffers) }
                item("categories") { CategoryGrid(home?.categories) { onCategory(it.name, it.slug) } }
                if (mine != null) item("again") { ProductRail("Buy again", mine.recentlyPurchased, onProduct) }
                item("offers") { ProductRail("Today's offers", home?.todaysOffers, onProduct, onMore = onOffers) }
                if (mine != null) item("regulars") { ProductRail("Your regulars", mine.frequentlyOrdered, onProduct) }
                item("best") { ProductRail("Best sellers", home?.bestSellers, onProduct) }
                if (mine != null) item("picked") { ProductRail("Picked for you", mine.recommended, onProduct) }
                if (!state.signedIn && home != null) item("sign-in") { SignInInvitation(onSignIn) }
            }
        }
    }
}

/** Looks like a search box, and opens the search screen. */
@Composable
fun SearchPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(48.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        ShopIcon(CoreR.drawable.ic_search, modifier = Modifier.size(20.dp))
        Text("Search for milk, tomatoes, soap…", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun Banners(banners: List<Banner>?, onProduct: (String) -> Unit, onCategory: (String, String) -> Unit, onOffers: () -> Unit) {
    val browser = LocalUriHandler.current
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (banners == null) return@LazyRow item { Skeleton(Modifier.fillParentMaxWidth(BANNER_WIDTH).aspectRatio(BANNER_SHAPE), MaterialTheme.shapes.large) }
        items(banners, { it.id }) { banner ->
            val target = banner.linkValue
            val open: (() -> Unit)? = when {
                banner.linkType == BannerLink.OFFER -> onOffers
                target == null -> null
                banner.linkType == BannerLink.CATEGORY -> ({ onCategory(banner.title, target) })
                banner.linkType == BannerLink.PRODUCT -> ({ onProduct(target) })
                banner.linkType == BannerLink.URL -> ({ browser.openUri(target) })
                else -> null
            }
            Picture(
                banner.image.url,
                banner.title,
                Modifier.fillParentMaxWidth(BANNER_WIDTH).aspectRatio(BANNER_SHAPE).clip(MaterialTheme.shapes.large)
                    .clickable(enabled = open != null) { open?.invoke() },
            )
        }
    }
}

private const val BANNER_WIDTH = 0.88f
private const val BANNER_SHAPE = 2.5f

/** The top categories, four in a row. */
@Composable
private fun CategoryGrid(categories: List<Category>?, onOpen: (Category) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp)) {
        (categories ?: List(12) { null }).chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { category ->
                    if (category == null) return@forEach Skeleton(Modifier.weight(1f).aspectRatio(1f), MaterialTheme.shapes.large)
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.large).clickable { onOpen(category) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Picture(category.image?.thumbnailUrl, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.large))
                        Text(category.name, Modifier.padding(top = 6.dp, bottom = 2.dp), textAlign = TextAlign.Center, maxLines = 2, style = MaterialTheme.typography.labelMedium)
                    }
                }
                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SignInInvitation(onSignIn: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large).padding(20.dp),
    ) {
        Text("Sign in for a shop that knows you", style = MaterialTheme.typography.titleLarge)
        Text(
            "See what you bought before, save your addresses and set your family's food preferences.",
            Modifier.padding(top = 4.dp, bottom = 16.dp),
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ActionButton("Sign in", onSignIn)
    }
}
