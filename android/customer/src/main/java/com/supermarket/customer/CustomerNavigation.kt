package com.supermarket.customer

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.shopColors
import com.supermarket.core.ui.shopViewModel
import com.supermarket.customer.account.AccountScreen
import com.supermarket.customer.account.AddressEditorScreen
import com.supermarket.customer.account.AddressesScreen
import com.supermarket.customer.account.DetailsScreen
import com.supermarket.customer.account.PreferencesScreen
import com.supermarket.customer.cart.BasketViewModel
import com.supermarket.customer.cart.CartAccess
import com.supermarket.customer.cart.CartScreen
import com.supermarket.customer.cart.CheckoutScreen
import com.supermarket.customer.cart.LocalCartAccess
import com.supermarket.customer.home.CategoriesScreen
import com.supermarket.customer.home.HomeScreen
import com.supermarket.customer.orders.OrderScreen
import com.supermarket.customer.orders.OrdersScreen
import com.supermarket.customer.products.ProductScreen
import com.supermarket.customer.products.ProductsScreen
import com.supermarket.customer.products.SearchScreen
import com.supermarket.customer.signin.SignInScreen
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.Serializable
import com.supermarket.core.R as CoreR

@Serializable data object HomeRoute
@Serializable data object CategoriesRoute
@Serializable data object OffersRoute
@Serializable data object AccountRoute
@Serializable data class SearchRoute(val text: String = "")
@Serializable data class ProductsRoute(val title: String, val category: String? = null, val q: String? = null, val brand: String? = null)
@Serializable data class ProductRoute(val slug: String)
@Serializable data class SignInRoute(val setPassword: Boolean = false)
@Serializable data object DetailsRoute
@Serializable data object AddressesRoute
@Serializable data class AddressRoute(val id: String? = null)
@Serializable data object PreferencesRoute
@Serializable data object CartRoute
@Serializable data object CheckoutRoute
@Serializable data object OrdersRoute
@Serializable data class OrderRoute(val id: String, val justPlaced: Boolean = false)

private enum class Tab(val route: Any, val label: String, @param:DrawableRes val icon: Int) {
    HOME(HomeRoute, "Home", CoreR.drawable.ic_house),
    CATEGORIES(CategoriesRoute, "Categories", CoreR.drawable.ic_layout_grid),
    OFFERS(OffersRoute, "Offers", CoreR.drawable.ic_tag),
    CART(CartRoute, "Cart", CoreR.drawable.ic_shopping_basket),
    ACCOUNT(AccountRoute, "Account", CoreR.drawable.ic_user),
}

/** @param openOrder an order to show at once, because someone tapped a message about it */
@Composable
fun CustomerNavigation(openOrder: String? = null, onOpened: () -> Unit = {}) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val tab = Tab.entries.find { entry?.destination?.hasRoute(it.route::class) == true }
    val back: () -> Unit = { nav.popBackStack() }
    val openProduct: (String) -> Unit = { nav.navigate(ProductRoute(it)) }
    val openSearch: () -> Unit = { nav.navigate(SearchRoute()) }

    LaunchedEffect(openOrder) {
        if (openOrder != null) {
            nav.navigate(OrderRoute(openOrder)) { launchSingleTop = true }
            onOpened()
        }
    }

    // Made here, above the screens, so that they all share it.
    val basket = shopViewModel { BasketViewModel(it) }
    val cart by basket.state.collectAsStateWithLifecycle()
    val access = remember(basket, nav) { CartAccess(basket) { nav.navigate(SignInRoute()) } }
    val messages = remember { SnackbarHostState() }
    LaunchedEffect(basket) {
        basket.messages.collectLatest { messages.showSnackbar(it) }
    }

    CompositionLocalProvider(LocalCartAccess provides access) {
        Scaffold(
            bottomBar = { if (tab != null) Tabs(tab, cart.cart.ready?.items?.size ?: 0, nav::openTab) },
            snackbarHost = { SnackbarHost(messages) },
        ) { padding ->
            // Each screen has its own top bar, which draws behind the status bar.
            val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
            NavHost(nav, HomeRoute, Modifier.padding(bottom).consumeWindowInsets(bottom)) {
                composable<HomeRoute> {
                    HomeScreen(
                        onSearch = openSearch,
                        onProduct = openProduct,
                        onCategory = { name, slug -> nav.navigate(ProductsRoute(name, category = slug)) },
                        onOffers = { nav.openTab(Tab.OFFERS) },
                        onSignIn = { nav.navigate(SignInRoute()) },
                    )
                }
                composable<CategoriesRoute> {
                    CategoriesScreen(openSearch) { nav.navigate(ProductsRoute(it.name, category = it.slug)) }
                }
                composable<OffersRoute> { ProductsScreen("Offers", offersOnly = true, onSearch = openSearch, onProduct = openProduct) }
                composable<ProductsRoute> {
                    val route = it.toRoute<ProductsRoute>()
                    ProductsScreen(
                        route.title, route.category, route.q, route.brand,
                        onBack = back,
                        onSearch = { nav.navigate(SearchRoute(route.q.orEmpty())) },
                        onProduct = openProduct,
                    )
                }
                composable<SearchRoute> {
                    SearchScreen(
                        it.toRoute<SearchRoute>().text, back, openProduct,
                        onSearch = { q -> nav.navigate(ProductsRoute("“$q”", q = q)) { popUpTo<SearchRoute> { inclusive = true } } },
                    )
                }
                composable<ProductRoute> {
                    ProductScreen(
                        it.toRoute<ProductRoute>().slug, back, openProduct,
                        onBrand = { brand -> nav.navigate(ProductsRoute(brand.name, brand = brand.slug)) },
                    )
                }
                composable<SignInRoute> { SignInScreen(it.toRoute<SignInRoute>().setPassword, onBack = back, onDone = back) }
                composable<AccountRoute> {
                    AccountScreen(
                        onSignIn = { nav.navigate(SignInRoute()) },
                        onOrders = { nav.navigate(OrdersRoute) },
                        onDetails = { nav.navigate(DetailsRoute) },
                        onAddresses = { nav.navigate(AddressesRoute) },
                        onPreferences = { nav.navigate(PreferencesRoute) },
                    )
                }
                composable<DetailsRoute> { DetailsScreen(back) { nav.navigate(SignInRoute(setPassword = true)) } }
                composable<AddressesRoute> { AddressesScreen(back) { id -> nav.navigate(AddressRoute(id)) } }
                composable<AddressRoute> { AddressEditorScreen(it.toRoute<AddressRoute>().id, back) }
                composable<PreferencesRoute> { PreferencesScreen(back) }
                composable<CartRoute> {
                    CartScreen(openProduct, onShop = { nav.openTab(Tab.CATEGORIES) }, onCheckout = { nav.navigate(CheckoutRoute) })
                }
                composable<CheckoutRoute> {
                    CheckoutScreen(
                        back,
                        onAddAddress = { nav.navigate(AddressRoute()) },
                        // Going back from the order must not lead to a checkout that is over.
                        onPlaced = { nav.navigate(OrderRoute(it.id, justPlaced = true)) { popUpTo<CheckoutRoute> { inclusive = true } } },
                    )
                }
                composable<OrdersRoute> { OrdersScreen(back) { id -> nav.navigate(OrderRoute(id)) } }
                composable<OrderRoute> {
                    val route = it.toRoute<OrderRoute>()
                    OrderScreen(route.id, route.justPlaced, back) { nav.openTab(Tab.CART) }
                }
            }
        }
    }
}

/** Each tab keeps its place, and the back button always leads to Home before it leaves the app. */
private fun NavController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun Tabs(current: Tab, inCart: Int, onOpen: (Tab) -> Unit) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar {
            Tab.entries.forEach { tab ->
                NavigationBarItem(
                    selected = tab == current,
                    onClick = { onOpen(tab) },
                    icon = {
                        BadgedBox({
                            if (tab == Tab.CART && inCart > 0) {
                                Badge(containerColor = MaterialTheme.shopColors.offer, contentColor = MaterialTheme.shopColors.onOffer) { Text("$inCart") }
                            }
                        }) { ShopIcon(tab.icon) }
                    },
                    label = { Text(tab.label) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}
