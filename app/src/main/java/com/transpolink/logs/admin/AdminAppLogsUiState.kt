package com.transpolink.logs.admin

import com.transpolink.logs.AppLogEntryDto

data class AdminAppLogsUiState(
    val records: List<AppLogEntryDto> = emptyList(),
    val currentPage: Int = 1,
    val hasMore: Boolean = false,
    val isInitialLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null
)

