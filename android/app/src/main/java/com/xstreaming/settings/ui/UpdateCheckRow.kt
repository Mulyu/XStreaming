package com.xstreaming.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.xstreaming.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What a manual "Check for updates" found. Mapped from the app updater by SettingsEntry. */
sealed interface UpdateCheckOutcome {
    object UpToDate : UpdateCheckOutcome
    data class Available(val build: Int) : UpdateCheckOutcome
    data class InProgress(val build: Int) : UpdateCheckOutcome
    object Failed : UpdateCheckOutcome
}

private sealed interface UpdateCheckStatus {
    object Idle : UpdateCheckStatus
    object Checking : UpdateCheckStatus
    data class Done(val outcome: UpdateCheckOutcome) : UpdateCheckStatus
}

/**
 * Settings > Common > "Check for updates": a tappable row showing this build and, after a tap, the
 * result. A newer build also opens the app's normal update dialog (the check itself is the
 * updater's; this row only asks for it and shows the answer).
 */
@Composable
fun UpdateCheckRow(appBuild: Int, check: suspend () -> UpdateCheckOutcome) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<UpdateCheckStatus>(UpdateCheckStatus.Idle) }
    val buildLabel = if (appBuild > 0) appBuild.toString() else stringResource(R.string.update_build_local)
    val current = stringResource(R.string.update_check_current, buildLabel)
    val description = when (val s = status) {
        UpdateCheckStatus.Idle -> current
        UpdateCheckStatus.Checking -> stringResource(R.string.update_checking)
        is UpdateCheckStatus.Done -> when (val o = s.outcome) {
            UpdateCheckOutcome.UpToDate -> stringResource(R.string.update_up_to_date)
            is UpdateCheckOutcome.Available -> stringResource(R.string.update_available_found, o.build)
            is UpdateCheckOutcome.InProgress -> stringResource(R.string.update_in_progress, o.build)
            UpdateCheckOutcome.Failed -> stringResource(R.string.update_check_failed)
        }
    }
    ActionRow(
        title = stringResource(R.string.update_check),
        description = description,
        onClick = {
            if (status != UpdateCheckStatus.Checking) {
                status = UpdateCheckStatus.Checking
                scope.launch {
                    status = try {
                        UpdateCheckStatus.Done(check())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        UpdateCheckStatus.Done(UpdateCheckOutcome.Failed)
                    }
                }
            }
        },
    )
}
