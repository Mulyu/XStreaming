package com.xstreaming.settings.ui

import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xstreaming.MainActivity
import com.xstreaming.R
import com.xstreaming.settings.AccountDisplay
import com.xstreaming.settings.GfnDeviceAuthClient
import com.xstreaming.settings.XboxMsalLoginLauncherModule
import com.xstreaming.settings.XboxTokenStore
import com.xstreaming.settings.clearXcloudSessionData
import com.xstreaming.settings.getGfnAccountStatus
import com.xstreaming.settings.getXboxAccountStatus

/** A section header, matching shared/ui/SettingRows' SectionLabel look. */
@Composable
fun SectionLabel(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

// Mirrors SettingsView.tsx's signedInText(): "Current user: <name>" with
// " · <plan>" appended when there's a plan to show, or null (meaning the
// caller falls back to its own plain "signed in" string) when there's no
// name to show at all.
@Composable
private fun signedInText(userName: String?, plan: String?): String? {
    if (userName.isNullOrEmpty()) {
        return null
    }
    val current = stringResource(R.string.current_user)
    return if (!plan.isNullOrEmpty()) "$current: $userName · $plan" else "$current: $userName"
}

/**
 * A Warning-titled Confirm/Cancel dialog -- the shape both
 * handleGfnAccountPress() and handleXcloudAccountPress() use in
 * useSettingsScreen.ts for their own sign-out confirm, differing only in
 * the body text (GfnSignOutConfirm vs. the generic "Do you want to log
 * out?" Xbox reuses).
 */
@Composable
private fun WarningConfirmDialog(text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.Warning)) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.Confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.Cancel)) }
        },
    )
}

/**
 * GFN account status row -- see AccountStatus.kt (Kotlin port of
 * useSettingsScreen.ts's gfnSignedIn/gfnAccount computation) for what this
 * shows. GFN actually signs in/out natively (GfnDeviceAuthClient/
 * GfnSignInDialog), so tapping drives that flow directly, same as
 * useSettingsScreen.ts's handleGfnAccountPress(): signed in -> a confirm
 * dialog before signing out; signed out -> the interactive sign-in dialog.
 * Placed under the GFN lane, matching SettingsView.tsx's own layout (its
 * GfnAccountTitle row only appears in the 'gfn' lane).
 *
 * [status]/[onStatusChanged] are lifted to the caller (GfnLane) rather than
 * owned here, so the GFN lane's own network-backed rows (playtime, region)
 * can react to a sign-in/out that happens inside this row without a second,
 * independent "is GFN signed in" read of their own going stale.
 */
@Composable
fun GfnAccountRow(status: AccountDisplay, onStatusChanged: (AccountDisplay) -> Unit) {
    val context = LocalContext.current
    var showGfnSignIn by remember { mutableStateOf(false) }
    var showGfnSignOutConfirm by remember { mutableStateOf(false) }

    ActionRow(
        title = stringResource(R.string.GfnAccountTitle),
        description = if (status.signedIn) {
            signedInText(status.userName, status.planTitle) ?: stringResource(R.string.GfnSignedIn)
        } else {
            stringResource(R.string.GfnAccountSignedOutDesc)
        },
        onClick = {
            if (status.signedIn) {
                showGfnSignOutConfirm = true
            } else {
                showGfnSignIn = true
            }
        },
    )

    if (showGfnSignIn) {
        GfnSignInDialog(
            onDismiss = { showGfnSignIn = false },
            onSignedIn = {
                showGfnSignIn = false
                onStatusChanged(getGfnAccountStatus(context))
            },
        )
    }
    if (showGfnSignOutConfirm) {
        WarningConfirmDialog(
            text = stringResource(R.string.GfnSignOutConfirm),
            onConfirm = {
                showGfnSignOutConfirm = false
                GfnDeviceAuthClient.signOut()
                onStatusChanged(getGfnAccountStatus(context))
            },
            onDismiss = { showGfnSignOutConfirm = false },
        )
    }
}

/**
 * Mirrors useSettingsScreen.ts's handleItemPress('logout'): drops every
 * session cache a signed-in Xbox account built up (SessionCaches.kt) and
 * the token store itself (XboxTokenStore.kt), plus the WebView's own login
 * cookies (CookieManager.clearAll() in the JS version), then restarts the
 * app -- same 1000ms delay as restartAppDelayed(), which is exactly what
 * the JS version's own setTimeout(..., 1000) uses. A full restart (not just
 * updating this row's own state) matches the JS behavior: actual xCloud
 * streaming elsewhere in the app still reads these tokens through its own
 * long-lived JS Authentication/TokenStore instance, not a fresh read on
 * every use, so clearing storage alone would leave that instance holding
 * now-stale tokens in memory until the process restarts anyway.
 */
private fun signOutOfXbox(context: Context) {
    clearXcloudSessionData(context)
    XboxTokenStore.clear(context)
    CookieManager.getInstance().removeAllCookies(null)
    restartAppDelayed(context)
}

/**
 * Xbox account status row -- see AccountStatus.kt for what this shows.
 * Xbox now signs in/out natively too (XboxAuthClient/XboxSignInDialog),
 * same shape as GfnAccountRow above: signed in -> a confirm dialog before
 * signing out; signed out -> the interactive XAL WebView sign-in dialog.
 * Placed under the Xbox lane, matching SettingsView.tsx's own layout.
 *
 * [status]/[onStatusChanged] are lifted to the caller (XboxLane), same as
 * GfnAccountRow's own status/onStatusChanged above -- so any future
 * network-backed row in the Xbox lane (e.g. the still-pending Xbox
 * playtime row) can react to a sign-in/out that happens inside this row
 * without a second, independent "is Xbox signed in" read of its own going
 * stale.
 *
 * [onBack] (threaded down from SettingsScreen, same as CommonLane's own
 * "Key mapping" row) finishes this Activity when the sign-in dialog's
 * Failed state hands off to the JS Settings screen's MSAL fallback --
 * see XboxSignInDialog's own doc comment.
 */
@Composable
fun XboxAccountRow(status: AccountDisplay, onStatusChanged: (AccountDisplay) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var showXboxSignIn by remember { mutableStateOf(false) }
    var showXboxSignOutConfirm by remember { mutableStateOf(false) }

    ActionRow(
        title = stringResource(R.string.XboxAccountTitle),
        description = if (status.signedIn) {
            signedInText(status.userName, status.planTitle) ?: stringResource(R.string.XcloudAccountSignedInDesc)
        } else {
            stringResource(R.string.XcloudAccountSignedOutDesc)
        },
        onClick = {
            if (status.signedIn) {
                showXboxSignOutConfirm = true
            } else {
                showXboxSignIn = true
            }
        },
    )

    if (showXboxSignIn) {
        XboxSignInDialog(
            onDismiss = { showXboxSignIn = false },
            onSignedIn = {
                showXboxSignIn = false
                onStatusChanged(getXboxAccountStatus(context))
            },
            onUseAlternateSignIn = {
                // Mirrors CommonLane's own "Key mapping" row: a plain
                // Android Intent back to MainActivity (no bridge call of
                // its own) -- see XboxMsalLoginLauncherModule's own doc
                // comment for the other half. FLAG_ACTIVITY_NEW_TASK is
                // required here: this context (LocalContext.current, see
                // SettingsActivity.kt's localizedContext) isn't itself an
                // Activity instance, and starting one without that flag
                // throws AndroidRuntimeException regardless of this
                // context's own activity token.
                showXboxSignIn = false
                val intent = Intent(context, MainActivity::class.java).apply {
                    action = XboxMsalLoginLauncherModule.ACTION_OPEN_XBOX_MSAL_LOGIN
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                }
                context.startActivity(intent)
                onBack()
            },
        )
    }
    if (showXboxSignOutConfirm) {
        // Mirrors handleXcloudAccountPress()'s own confirm text: the
        // generic "Do you want to log out?" Alert.alert(), not a
        // Xbox-specific string -- there isn't one in the JS source.
        WarningConfirmDialog(
            text = stringResource(R.string.do_you_want_to_logout),
            onConfirm = {
                showXboxSignOutConfirm = false
                signOutOfXbox(context)
                // Same immediate refresh GfnAccountRow's own sign-out does:
                // restartAppDelayed() inside signOutOfXbox() only restarts
                // after ~1s, and without this, this row would keep showing
                // the just-logged-out account (and a second tap in that
                // window would reopen the sign-out confirm instead of
                // sign-in) until the restart actually happens.
                onStatusChanged(getXboxAccountStatus(context))
            },
            onDismiss = { showXboxSignOutConfirm = false },
        )
    }
}
