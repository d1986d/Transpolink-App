package com.transpolink.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ClientViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(ClientScreenUiState())
    val uiState: StateFlow<ClientScreenUiState> = _uiState

    init {
        loadClients()
    }

    fun onToggleClientDropdown(expanded: Boolean? = null) {
        _uiState.value = _uiState.value.copy(
            clientDropdownExpanded = expanded ?: !_uiState.value.clientDropdownExpanded
        )
    }

    fun onClientSelected(name: String) {
        val current = _uiState.value
        if (current.selectedClient == name) {
            _uiState.value = current.copy(clientDropdownExpanded = false)
            return
        }
        _uiState.value = current.copy(
            selectedClient = name,
            clientDropdownExpanded = false,
            currentPage = 1,
            records = emptyList()
        )
        loadRecords(firstPage = true)
    }

    fun onRefresh() {
        if (_uiState.value.selectedClient.isNullOrBlank()) return
        _uiState.value = _uiState.value.copy(
            currentPage = 1,
            records = emptyList()
        )
        loadRecords(firstPage = true)
    }

    fun onLoadMore() {
        val current = _uiState.value
        if (!current.hasMore || current.isLoadingMore) return
        _uiState.value = current.copy(currentPage = current.currentPage + 1)
        loadRecords(firstPage = false)
    }

    private fun loadClients() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isClientListLoading = true,
                errorMessage = null
            )
            try {
                val list = apiClientList()
                _uiState.value = _uiState.value.copy(
                    clients = list,
                    isClientListLoading = false
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isClientListLoading = false,
                    errorMessage = "Failed to load client list."
                )
            }
        }
    }

    private fun loadRecords(firstPage: Boolean) {
        val state = _uiState.value
        val client = state.selectedClient
        if (client.isNullOrBlank()) {
            _uiState.value = state.copy(records = emptyList(), hasMore = false)
            return
        }

        viewModelScope.launch {
            val page = if (firstPage) 1 else state.currentPage

            _uiState.value = state.copy(
                isInitialLoading = firstPage,
                isLoadingMore = !firstPage,
                errorMessage = null
            )

            try {
                val (pageRecords, more) = apiClientRecords(
                    clientName = client,
                    page = page,
                    pageSize = 25
                )

                val newRecords = if (firstPage) {
                    pageRecords
                } else {
                    state.records + pageRecords
                }

                _uiState.value = _uiState.value.copy(
                    records = newRecords,
                    hasMore = more,
                    currentPage = page,
                    isInitialLoading = false,
                    isLoadingMore = false
                )
            } catch (e: Exception) {
                val rollbackPage = if (!firstPage && state.currentPage > 1) state.currentPage - 1 else state.currentPage
                _uiState.value = _uiState.value.copy(
                    errorMessage = "Failed to load records.",
                    currentPage = rollbackPage,
                    isInitialLoading = false,
                    isLoadingMore = false
                )
            }
        }
    }
}

