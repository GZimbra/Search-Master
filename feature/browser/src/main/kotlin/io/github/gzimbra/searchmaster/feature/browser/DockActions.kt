package io.github.gzimbra.searchmaster.feature.browser

/** Callbacks da doca inferior e do menu. */
internal class DockActions(
    val onBack: () -> Unit,
    val onForward: () -> Unit,
    val onHome: () -> Unit,
    val onTabs: () -> Unit,
    val onNewTab: () -> Unit,
    val onNewPrivateTab: () -> Unit,
    val onLibrary: () -> Unit,
    val onSettings: () -> Unit
)
