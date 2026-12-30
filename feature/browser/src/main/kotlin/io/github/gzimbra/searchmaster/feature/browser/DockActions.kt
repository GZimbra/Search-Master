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
    val onDownloads: () -> Unit,
    val onOpenFile: () -> Unit,
    /** null = página atual não pode ser favoritada (página inicial). */
    val onToggleBookmark: (() -> Unit)?,
    val bookmarked: Boolean,
    /** null = página inicial ou já está nos atalhos. */
    val onAddToHome: (() -> Unit)?,
    val onSettings: () -> Unit,
    val onSecurityPanel: () -> Unit
)
