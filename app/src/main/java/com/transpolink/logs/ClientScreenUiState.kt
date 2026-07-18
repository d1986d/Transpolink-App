package com.transpolink.logs

/**
 * Aggregates all UI state for ClientScreen.
 */

data class ClientScreenUiState(
    val clients: List<String> = emptyList(),
    val isClientListLoading: Boolean = false,
    val clientDropdownExpanded: Boolean = false,
    val selectedClient: String? = null,
    val records: List<ClientRecordDto> = emptyList(),
    val currentPage: Int = 1,
    val hasMore: Boolean = false,
    val isInitialLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null
) {
    val isClientSelected: Boolean get() = !selectedClient.isNullOrBlank()
}

