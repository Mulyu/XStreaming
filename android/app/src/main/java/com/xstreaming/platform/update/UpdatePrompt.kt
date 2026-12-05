package com.xstreaming.platform.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusRing
import java.util.Locale

/**
 * The update flow the RN app shows at start (src/App.tsx): "Update available"
 * with Cancel / Manual download / Auto install, then a download progress
 * dialog the user can hide. Checks once per process. Draw it once at the app
 * root, above the NavHost.
 */
@Composable
fun UpdatePrompt(updater: AppUpdater) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by updater.state.collectAsState()
    var progressHidden by remember { mutableStateOf(false) }

    LaunchedEffect(updater) { updater.checkOnce() }

    // A download that finished while the app was in the background opens
    // the installer when the user comes back.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, updater) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) updater.onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openPage(url: String) {
        if (url.isEmpty()) return
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // No browser (some TV boxes): nothing else to offer.
        }
    }

    when (val s = state) {
        is AppUpdater.State.Available -> {
            val info = s.info
            AlertDialog(
                onDismissRequest = updater::dismiss,
                title = { Text(stringResource(R.string.platform_update_title)) },
                text = {
                    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            stringResource(
                                R.string.platform_update_message,
                                buildLabel(info.remoteBuild),
                                currentLabel(context, info.currentBuild),
                            ),
                        )
                        if (info.notes.isNotBlank()) {
                            Text(info.notes, color = Palette.textSoft, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = updater::dismiss, modifier = Modifier.tvFocusRing()) {
                        Text(stringResource(R.string.platform_update_cancel))
                    }
                },
                confirmButton = {
                    TextButton(onClick = { openPage(info.pageUrl); updater.dismiss() }, modifier = Modifier.tvFocusRing()) {
                        Text(stringResource(R.string.platform_update_manual))
                    }
                    if (!info.apkUrl.isNullOrEmpty()) {
                        TextButton(
                            onClick = { progressHidden = false; updater.downloadAndInstall(scope, info) },
                            modifier = Modifier.tvFocusRing(),
                        ) {
                            Text(stringResource(R.string.platform_update_auto))
                        }
                    }
                },
            )
        }

        is AppUpdater.State.Downloading, is AppUpdater.State.Installing -> if (!progressHidden) {
            AlertDialog(
                onDismissRequest = { progressHidden = true },
                title = { Text(stringResource(R.string.platform_update_downloading)) },
                text = {
                    Column(Modifier.fillMaxWidth()) {
                        if (s is AppUpdater.State.Downloading) {
                            val progress = s.progress
                            if (progress != null) {
                                LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            val downloaded = stringResource(R.string.platform_update_downloaded)
                            Text(
                                if (s.totalBytes > 0 && progress != null) {
                                    "$downloaded ${(progress * 100).toInt()}% " +
                                        "(${formatBytes(s.downloadedBytes)} / ${formatBytes(s.totalBytes)})"
                                } else {
                                    "$downloaded ${formatBytes(s.downloadedBytes)}"
                                },
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        } else {
                            LinearProgressIndicator(progress = 1f, modifier = Modifier.fillMaxWidth())
                            Text(
                                stringResource(R.string.platform_update_preparing),
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { progressHidden = true }, modifier = Modifier.tvFocusRing()) {
                        Text(stringResource(R.string.platform_update_hide))
                    }
                },
            )
        }

        is AppUpdater.State.PermissionRequired, is AppUpdater.State.Failed -> {
            val info = if (s is AppUpdater.State.Failed) s.info else (s as AppUpdater.State.PermissionRequired).info
            AlertDialog(
                onDismissRequest = updater::dismiss,
                title = { Text(stringResource(R.string.platform_update_notice)) },
                text = {
                    Text(
                        stringResource(
                            if (s is AppUpdater.State.PermissionRequired) {
                                R.string.platform_update_permission_required
                            } else {
                                R.string.platform_update_failed
                            },
                        ),
                    )
                },
                dismissButton = {
                    TextButton(onClick = { openPage(info.pageUrl); updater.dismiss() }, modifier = Modifier.tvFocusRing()) {
                        Text(stringResource(R.string.platform_update_manual))
                    }
                },
                confirmButton = {
                    TextButton(onClick = updater::dismiss, modifier = Modifier.tvFocusRing()) {
                        Text(stringResource(R.string.platform_update_confirm))
                    }
                    // Back from the system page with the permission granted
                    // (or after a failed attempt): try again without
                    // restarting the app, since the check runs once per process.
                    if (!info.apkUrl.isNullOrEmpty()) {
                        TextButton(
                            onClick = { progressHidden = false; updater.downloadAndInstall(scope, info) },
                            modifier = Modifier.tvFocusRing(),
                        ) {
                            Text(stringResource(R.string.platform_update_auto))
                        }
                    }
                },
            )
        }

        AppUpdater.State.Idle -> Unit
    }
}

private fun buildLabel(build: Int) = "build $build"

private fun currentLabel(context: android.content.Context, build: Int): String {
    if (build > 0) return buildLabel(build)
    return try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }
}

/** Same format as the RN progress dialog (formatUpdateBytes in App.tsx). */
internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 MB"
    val mb = bytes / 1024.0 / 1024.0
    return String.format(Locale.US, if (mb >= 10) "%.1f MB" else "%.2f MB", mb)
}
