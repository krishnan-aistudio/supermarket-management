package com.supermarket.customer.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.supermarket.core.R
import com.supermarket.core.api.Category
import com.supermarket.core.api.ShopApi
import com.supermarket.core.design.Notice
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.Skeleton
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.Picture
import com.supermarket.customer.common.load
import com.supermarket.customer.common.shopViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class CategoriesViewModel(private val shop: ShopApi) : ViewModel() {
    private val current = MutableStateFlow<Load<List<Category>>>(Load.Busy)
    val state: StateFlow<Load<List<Category>>> = current.asStateFlow()

    init { reload() }

    fun reload() {
        current.value = Load.Busy
        viewModelScope.launch { current.value = load { shop.categories() } }
    }
}

@Composable
fun CategoriesScreen(onSearch: () -> Unit, onOpen: (Category) -> Unit) {
    val model = shopViewModel { CategoriesViewModel(it.shop) }
    val state by model.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Categories", Modifier.padding(16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        SearchPill(onSearch, Modifier.padding(horizontal = 16.dp))
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (val s = state) {
                Load.Busy -> items(8) { Skeleton(Modifier.fillMaxWidth().height(84.dp), MaterialTheme.shapes.large) }
                is Load.Failed -> item { Notice("Categories did not load", s.error.message, action = "Try again", onAction = model::reload) }
                is Load.Ready -> items(s.value, { it.id }) { CategoryRow(it) { onOpen(it) } }
            }
        }
    }
}

@Composable
private fun CategoryRow(category: Category, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onOpen).padding(10.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Picture(category.image?.thumbnailUrl, null, Modifier.size(64.dp).clip(MaterialTheme.shapes.medium))
        Column(Modifier.weight(1f)) {
            Text(category.name, style = MaterialTheme.typography.titleMedium)
            if (category.children.isNotEmpty()) {
                Text(
                    category.children.joinToString { it.name },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        ShopIcon(R.drawable.ic_chevron_right, modifier = Modifier.padding(end = 6.dp).size(20.dp))
    }
}
