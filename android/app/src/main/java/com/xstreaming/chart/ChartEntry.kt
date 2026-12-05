package com.xstreaming.chart

import androidx.compose.runtime.Composable
import com.xstreaming.app.AppContainer
import com.xstreaming.core.ui.NotMigratedScreen

/**
 * Owned by S4 (chart). Port of src/pages/chart and features/store-charts.
 * Keep the signature; data comes from `container.catalog`.
 */
@Composable
fun ChartEntry(
    container: AppContainer,
    onOpenTitle: (key: String) -> Unit,
) {
    NotMigratedScreen("Chart")
}
