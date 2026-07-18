package com.transpolink.logs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavHostController
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun ClientScreen(navController: NavHostController) {
    val viewModel: ClientViewModel = viewModel()
    val state by viewModel.uiState.collectAsState()

    ClientScreenContent(
        state = state,
        onRefresh = { viewModel.onRefresh() },
        onClientDropdownToggle = { viewModel.onToggleClientDropdown() },
        onClientSelected = { viewModel.onClientSelected(it) },
        onLoadMore = { viewModel.onLoadMore() }
    )
}
