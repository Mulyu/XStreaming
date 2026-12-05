package com.xstreaming.library

import androidx.compose.runtime.Composable
import com.xstreaming.app.AppContainer
import com.xstreaming.core.ui.NotMigratedScreen
import com.xstreaming.stream.StreamRequest

/**
 * Owned by S3 (library). Port of src/pages/library and
 * src/pages/library-title-detail (+ features/launch-title, cover-screen).
 * Keep these signatures; put the screens, ViewModels and helpers in this
 * package. Data comes from `container.catalog` (S2's CatalogRepository).
 */
@Composable
fun LibraryEntry(
    container: AppContainer,
    onOpenTitle: (key: String) -> Unit,
    onPlay: (StreamRequest) -> Unit,
) {
    NotMigratedScreen("Library")
}

@Composable
fun TitleDetailEntry(
    container: AppContainer,
    titleKey: String,
    onPlay: (StreamRequest) -> Unit,
    onBack: () -> Unit,
) {
    NotMigratedScreen("Title: $titleKey", onBack)
}
