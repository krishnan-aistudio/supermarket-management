package com.supermarket.customer.products

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.supermarket.core.R
import com.supermarket.core.api.ProductCard
import com.supermarket.core.api.ShopApi
import com.supermarket.core.design.ShopIcon
import com.supermarket.customer.common.Picture
import com.supermarket.customer.common.load
import com.supermarket.customer.common.rupees
import com.supermarket.customer.common.shopViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

/** Suggests products while someone types, after a short pause so that each letter does not become a request. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(shop: ShopApi) : ViewModel() {
    private val text = MutableStateFlow("")

    val suggestions: StateFlow<List<ProductCard>> = text
        .map { it.trim() }
        .distinctUntilChanged()
        .debounce(200)
        .mapLatest { q -> if (q.length < 2) emptyList() else load { shop.products(q = q, size = 8) }.ready?.items.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun type(value: String) { text.value = value }
}

@Composable
fun SearchScreen(start: String, onBack: () -> Unit, onProduct: (String) -> Unit, onSearch: (String) -> Unit) {
    val model = shopViewModel { SearchViewModel(it.shop) }
    val suggestions by model.suggestions.collectAsStateWithLifecycle()
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text.text) { model.type(text.text) }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TextField(
            text,
            { text = it.copy(text = it.text.take(100)) },
            Modifier.fillMaxWidth().focusRequester(focus),
            placeholder = { Text("Search for milk, tomatoes, soap…", maxLines = 1) },
            leadingIcon = { IconButton(onBack) { ShopIcon(R.drawable.ic_arrow_left, "Back") } },
            trailingIcon = {
                if (text.text.isNotEmpty()) {
                    IconButton({ text = TextFieldValue(); focus.requestFocus() }) { ShopIcon(R.drawable.ic_x, "Clear search", Modifier.size(20.dp)) }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { text.text.trim().takeIf { it.isNotEmpty() }?.let(onSearch) }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LazyColumn {
            items(suggestions, { it.id }) { product ->
                Row(
                    Modifier.fillMaxWidth().clickable { onProduct(product.slug) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    Arrangement.spacedBy(14.dp),
                    Alignment.CenterVertically,
                ) {
                    Picture(product.image?.thumbnailUrl, null, Modifier.size(48.dp).clip(MaterialTheme.shapes.small))
                    Column(Modifier.weight(1f)) {
                        Text(product.name, style = MaterialTheme.typography.titleSmall)
                        product.variants.firstOrNull()?.let {
                            Text("${it.name}, ${rupees(it.sellingPrice)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
