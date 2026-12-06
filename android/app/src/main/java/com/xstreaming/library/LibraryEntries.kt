package com.xstreaming.library

import androidx.compose.runtime.Composable
import com.xstreaming.app.AppContainer
import com.xstreaming.stream.StreamRequest

/**
 * Owned by S3 (library). Port of src/pages/library and
 * src/pages/library-title-detail (+ features/launch-title, cover-screen).
 * Keep these signatures. The screens are LibraryScreen and TitleDetailScreen;
 * data comes from `container.catalog` (S2's CatalogRepository) plus the
 * Library's own MMKV keys (LibraryStore).
 */
@Composable
fun LibraryEntry(
    container: AppContainer,
    onOpenTitle: (key: String) -> Unit,
    onPlay: (StreamRequest) -> Unit,
    mode: LibraryMode = LibraryMode.OWNED,
) {
    LibraryScreen(container, onOpenTitle, onPlay, mode)
}

@Composable
fun TitleDetailEntry(
    container: AppContainer,
    titleKey: String,
    onPlay: (StreamRequest) -> Unit,
    onBack: () -> Unit,
) {
    TitleDetailScreen(container, titleKey, onPlay, onBack)
}
