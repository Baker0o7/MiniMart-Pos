package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.repository.ProductRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import javax.inject.Inject

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProductSearchViewModel @Inject constructor(
    private val repo: ProductRepository,
    private val sales: com.minimart.pos.data.repository.SaleRepository
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val results: StateFlow<List<Product>> = _query
        .map { it.trim() }
        .distinctUntilChanged()
        .debounce(120)
        .flatMapLatest { q ->
            if (q.isBlank()) flowOf(emptyList())
            else repo.searchProducts(q)
        }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyList())

    fun setQuery(q: String) { _query.value = q }
    fun clear() { _query.value = "" }

    /** Pinned items first, then this shop's best sellers from the last 30 days, that can be sold now. Empty on a new shop. */
    val frequent: StateFlow<List<Product>> = flow {
        val since = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        emitAll(combine(sales.getTopSellers(since), repo.getAllProducts()) { top, all ->
            val byId = all.filter { it.isActive && (it.isWeighed || it.stock > 0) }.associateBy { it.id }
            val pinned = all.filter { it.isFavorite }.sortedBy { it.name.lowercase() }.map { it.id }
            com.minimart.pos.util.QuickPicks.select(pinned, top.map { it.productId }, byId.keys).mapNotNull { byId[it] }
        })
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyList())
}
