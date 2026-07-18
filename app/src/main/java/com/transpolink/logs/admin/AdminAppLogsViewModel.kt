package com.transpolink.logs.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.transpolink.logs.apiAppLogsList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class AdminAppLogsViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(AdminAppLogsUiState())
    val uiState: StateFlow<AdminAppLogsUiState> = _uiState

    init {
        loadRecords(firstPage = true)
    }

    fun onRefresh() {
        _uiState.value = _uiState.value.copy(currentPage = 1, records = emptyList())
        loadRecords(firstPage = true)
    }

    fun onLoadMore() {
        val current = _uiState.value
        if (!current.hasMore || current.isLoadingMore) return
        _uiState.value = current.copy(currentPage = current.currentPage + 1)
        loadRecords(firstPage = false)
    }

    private fun loadRecords(firstPage: Boolean) {
        val state = _uiState.value
        viewModelScope.launch {
            val page = if (firstPage) 1 else state.currentPage
            _uiState.value = state.copy(
                isInitialLoading = firstPage,
                isLoadingMore = !firstPage,
                errorMessage = null
            )
            try {
                val (pageRecords, more) = apiAppLogsList(page = page, pageSize = 15)
                val merged = if (firstPage) pageRecords else state.records + pageRecords
                _uiState.value = _uiState.value.copy(
                    records = merged,
                    hasMore = more,
                    currentPage = page,
                    isInitialLoading = false,
                    isLoadingMore = false
                )
            } catch (_: Exception) {
                val rollbackPage = if (!firstPage && state.currentPage > 1) state.currentPage - 1 else state.currentPage
                _uiState.value = _uiState.value.copy(
                    currentPage = rollbackPage,
                    isInitialLoading = false,
                    isLoadingMore = false,
                    errorMessage = "Failed to load app logs."
                )
            }
        }
    }
}

