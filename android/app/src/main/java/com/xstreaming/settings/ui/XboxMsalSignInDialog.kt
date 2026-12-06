package com.xstreaming.settings.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.xstreaming.R
import com.xstreaming.settings.XboxMsalAuthCancelled
import com.xstreaming.settings.XboxMsalAuthClient
import com.xstreaming.settings.XboxMsalDeviceChallenge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private sealed class XboxMsalSignInUiState {
    object Starting : XboxMsalSignInUiState()
    data class Waiting(val challenge: XboxMsalDeviceChallenge) : XboxMsalSignInUiState()
    object Failed : XboxMsalSignInUiState()
}

// Mirrors MsalAuth.tsx's own formatSeconds(): mm:ss, zero-padded.
private fun formatSeconds(totalSeconds: Long): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val minutes = clamped / 60
    val seconds = clamped % 60
    return "%02d:%02d".format(minutes, seconds)
}

/**
 * Kotlin/Compose port of entities/xbox-token/ui/MsalAuth.tsx (shown from
 * useXcloudLogin.ts's startMsal() -- the MSAL device-code fallback
 * XboxSignInDialog's Failed state offers when the XAL flow itself fails):
 * the verification link, the authorization-code button (tap to copy, same
 * as MsalAuth.tsx's own Clipboard.setString()+Toast), and the countdown
 * timer, past which it shows the same expiry warning and a refresh action.
 * Not ported: the QR code MsalAuth.tsx renders above the link -- a QR
 * encoder is more machinery than this narrow fallback needs, and the link
 * + code below work the same way on the one other device this requires
 * regardless.
 *
 * Two deliberate deviations from MsalAuth.tsx, both because this dialog
 * already polls automatically (same as GfnSignInDialog) rather than
 * waiting for a manual "Completed" tap to mean anything:
 * - The "Completed" button here is purely cosmetic, matching the JS
 *   version's own onPress (it only flips a loading flag, never anything
 *   that actually drives sign-in) -- actual completion is already detected
 *   by XboxMsalAuthClient.pollForToken() in the background either way.
 * - "Refresh" asks for a fresh device code in place (bumping retryKey)
 *   instead of MsalAuthTip's RNRestart.restart(): restarting the whole app
 *   would dismiss this very dialog (and the Settings screen under it),
 *   which is a worse outcome than just showing a new code, for the exact
 *   same practical result.
 */
@Composable
fun XboxMsalSignInDialog(onDismiss: () -> Unit, onSignedIn: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var uiState by remember { mutableStateOf<XboxMsalSignInUiState>(XboxMsalSignInUiState.Starting) }
    var cancelled by remember { mutableStateOf(false) }
    var retryKey by remember { mutableStateOf(0) }
    val onSignedInState = rememberUpdatedState(onSignedIn)

    LaunchedEffect(retryKey) {
        uiState = XboxMsalSignInUiState.Starting
        try {
            val challenge = XboxMsalAuthClient.requestDeviceCode(context)
            uiState = XboxMsalSignInUiState.Waiting(challenge)
            XboxMsalAuthClient.pollForToken(context, challenge) { cancelled }
            onSignedInState.value()
            // Same reason as XboxSignInDialog's own onSignedIn: the still-JS
            // process (if still alive) has to notice the MMKV write via a
            // restart, same as signOutOfXbox()'s own direction.
            restartApp(context)
        } catch (e: XboxMsalAuthCancelled) {
            // Dismissed by the user -- no error to show.
        } catch (e: CancellationException) {
            // The coroutine itself was cancelled (e.g. this composable left
            // the composition) for a reason OTHER than the explicit
            // cancelled flag above -- rethrow, don't swallow it as a
            // "failed" sign-in.
            throw e
        } catch (e: Exception) {
            uiState = XboxMsalSignInUiState.Failed
        }
    }

    // Ticks once a second while a challenge is showing, same as
    // MsalAuth.tsx's own setInterval(); stops (LaunchedEffect cancels) once
    // the challenge changes (a fresh retryKey) or this dialog leaves
    // composition.
    var secondsLeft by remember(retryKey) { mutableStateOf(0L) }
    val waitingChallenge = (uiState as? XboxMsalSignInUiState.Waiting)?.challenge
    LaunchedEffect(waitingChallenge) {
        val challenge = waitingChallenge ?: return@LaunchedEffect
        while (true) {
            secondsLeft = ((challenge.expiresAt - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
            if (secondsLeft <= 0) {
                return@LaunchedEffect
            }
            delay(1000L)
        }
    }

    // key(): same fix as GfnSignInDialog -- the Compose 2023.03 BOM's Dialog
    // keeps its first window height, so growing from the Starting spinner
    // (or from the one-frame "expired" branch before secondsLeft is set) to
    // the code/countdown clipped them. A new key per layout makes a freshly
    // measured dialog window.
    key(uiState::class, secondsLeft > 0) {
        AlertDialog(
            onDismissRequest = {
                cancelled = true
                onDismiss()
            },
            title = { Text(stringResource(R.string.XboxAccountTitle)) },
            text = {
                when (val state = uiState) {
                    is XboxMsalSignInUiState.Starting -> CircularProgressIndicator()
                    is XboxMsalSignInUiState.Waiting -> Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        // Mirrors LinkText.tsx: a plain tappable, underlined
                        // link (not a labeled button -- MsalAuth.tsx's own
                        // design, unlike GfnSignInModal.tsx's, which does use
                        // one).
                        TextButton(onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(state.challenge.verificationUri)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            try {
                                context.startActivity(intent)
                            } catch (e: ActivityNotFoundException) {
                                // No browser to hand off to -- the code below is
                                // this dialog's only other way to finish sign-in.
                            }
                        }) {
                            Text(
                                state.challenge.verificationUri,
                                style = TextStyle(
                                    color = MaterialTheme.colorScheme.primary,
                                    textDecoration = TextDecoration.Underline,
                                ),
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(stringResource(R.string.msal_login_instruction))
                        if (secondsLeft > 0) {
                            // Mirrors the JS button's own onPress: copies the
                            // code (Clipboard.setString()+Toast), the same as
                            // tapping it is meant to let the user finish typing
                            // it in on their other device.
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(state.challenge.userCode))
                                Toast.makeText(context, context.getString(R.string.Copied), Toast.LENGTH_SHORT).show()
                            }) {
                                Text(state.challenge.userCode, style = MaterialTheme.typography.headlineMedium)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(formatSeconds(secondsLeft), style = MaterialTheme.typography.labelSmall)
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(onClick = { /* cosmetic only -- see this dialog's own doc comment */ }) {
                                Text(stringResource(R.string.Completed))
                            }
                        } else {
                            Text(
                                stringResource(R.string.MsalAuthTimeout),
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = { retryKey += 1 }) {
                                Text(stringResource(R.string.Refresh))
                            }
                        }
                    }
                    XboxMsalSignInUiState.Failed -> Column {
                        Text(stringResource(R.string.AuthFailDesc))
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(onClick = {
                            cancelled = false
                            retryKey += 1
                        }) {
                            Text(stringResource(R.string.Retry))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    cancelled = true
                    onDismiss()
                }) {
                    Text(stringResource(R.string.Cancel))
                }
            },
        )
    }
}
