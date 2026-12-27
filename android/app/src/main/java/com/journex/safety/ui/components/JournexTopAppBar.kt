package com.journex.safety.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Standardized JOURNEX Top App Bar.
 * Wraps [AppTopBar] with clean centered branding, back navigation and actions.
 */
@Composable
fun JournexTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    canNavigateBack: Boolean = false,
    onNavigateBack: () -> Unit = {},
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    AppTopBar(
        title = title,
        modifier = modifier,
        canNavigateBack = canNavigateBack,
        onNavigateBack = onNavigateBack,
        subtitle = subtitle,
        actions = actions
    )
}
