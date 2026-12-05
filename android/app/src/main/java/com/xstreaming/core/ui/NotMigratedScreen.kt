package com.xstreaming.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xstreaming.R

/**
 * Placeholder every route shows until its owning stream replaces it. Only
 * reachable from the dev flavor's native launcher, never from prod.
 */
@Composable
fun NotMigratedScreen(name: String, onBack: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.bg)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = name, style = MaterialTheme.typography.titleLarge, color = Palette.text)
        Text(
            text = stringResource(R.string.app_not_migrated),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.textSoft,
        )
        if (onBack != null) {
            TextButton(onClick = onBack, modifier = Modifier.tvFocusRing()) {
                Text(stringResource(R.string.app_back))
            }
        }
    }
}
