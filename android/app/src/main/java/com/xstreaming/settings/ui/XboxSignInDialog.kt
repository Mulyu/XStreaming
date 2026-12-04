package com.xstreaming.settings.ui

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xstreaming.R
import com.xstreaming.settings.XboxAuthClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private sealed class XboxSignInUiState {
    object Starting : XboxSignInUiState()
    data class LoggingIn(val start: XboxAuthClient.SignInStart) : XboxSignInUiState()
    object Finishing : XboxSignInUiState()
    // Unlike GfnSignInUiState.Failed, this carries the underlying message:
    // mirrors useXcloudLogin.ts's own `t('AuthFailDesc') + message` (plain
    // concatenation, not a translated placeholder), since xal.ts's own
    // errors (HTTP status, a malformed response, a state mismatch) are
    // worth showing, not just a generic "failed" the way GFN's device-code
    // flow's own JS component does.
    data class Failed(val message: String) : XboxSignInUiState()
}

// Mirrors useLoginScreen.ts's onNavigationStateChange()/
// onShouldStartLoadWithRequest(): the WebView's own navigation to the
// ms-xal-...://auth redirect must never actually be attempted (there's no
// app registered for that scheme, and letting it try wastes a navigation),
// so this blocks it and reports the full URL back instead.
private class XboxLoginWebViewClient(private val onRedirect: (String) -> Unit) : WebViewClient() {
    private fun isRedirect(url: String) = url.startsWith(XboxAuthClient.REDIRECT_URI)

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        if (isRedirect(url)) {
            onRedirect(url)
            return true
        }
        return false
    }
}

@Composable
private fun XboxLoginWebView(authUrl: String, onRedirect: (String) -> Unit) {
    val context = LocalContext.current
    val onRedirectState = rememberUpdatedState(onRedirect)
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // The react-native-webview component this replaces defaults
            // thirdPartyCookiesEnabled to true; Android's own CookieManager
            // blocks third-party cookies unless told otherwise, which would
            // break a login.live.com step that sets/reads cookies from a
            // different subdomain (2FA, "stay signed in" prompts).
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = XboxLoginWebViewClient { url -> onRedirectState.value(url) }
            loadUrl(authUrl)
        }
    }
    // Without this, the WebView (its JS context, Chromium renderer bindings,
    // and the loaded SISU/login.live.com page) is simply left for GC once
    // this leaves composition (dialog dismissed, retried, or sign-in
    // completes) -- the well-known WebView-leak pattern, since it can
    // otherwise keep native resources (and a reference to the hosting
    // Activity/Context) alive longer than needed.
    DisposableEffect(webView) {
        onDispose { webView.destroy() }
    }
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { webView })
}

/**
 * Kotlin/Compose port of the XAL half of src/pages/login/ui/LoginView.tsx +
 * useLoginScreen.ts + useXcloudLogin.ts's startLogin(): fetch the SISU auth
 * URL (XboxAuthClient.startSignIn()), show it in a WebView, intercept the
 * ms-xal-...://auth redirect the same way useLoginScreen.ts's
 * onNavigationStateChange() does, then finish the flow
 * (XboxAuthClient.finishSignIn()). The Failed state's
 * [onUseAlternateSignIn] shows useXcloudLogin.ts's own MSAL device-code
 * fallback (triggered when the XAL network calls themselves fail) --
 * XboxMsalSignInDialog/XboxMsalAuthClient's native Kotlin port of it, not a
 * hand-off to JS -- alongside the Retry button, same shape as
 * GfnSignInDialog's own Failed state.
 *
 * LoginView.tsx is its own full-screen stack route (a WebView filling the
 * screen under a "Login" title bar), not a boxed dialog -- a real Microsoft
 * sign-in flow (its own redirects, 2FA, "stay signed in" prompts) is hard
 * to use cramped into a small AlertDialog. Compose has no separate
 * full-screen navigation route this Activity's own ad hoc lane-switching
 * state uses, so this instead renders as a Dialog with
 * usePlatformDefaultWidth = false (letting its content size to the whole
 * window) whose content is its own full-screen Scaffold -- same visual
 * result as a dedicated route, without restructuring this screen's
 * navigation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XboxSignInDialog(onDismiss: () -> Unit, onSignedIn: () -> Unit, onUseAlternateSignIn: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var uiState by remember { mutableStateOf<XboxSignInUiState>(XboxSignInUiState.Starting) }
    var retryKey by remember { mutableStateOf(0) }
    val onSignedInState = rememberUpdatedState(onSignedIn)

    LaunchedEffect(retryKey) {
        uiState = XboxSignInUiState.Starting
        try {
            uiState = XboxSignInUiState.LoggingIn(XboxAuthClient.startSignIn())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            uiState = XboxSignInUiState.Failed(e.message ?: e.toString())
        }
    }

    fun onRedirect(start: XboxAuthClient.SignInStart, redirectUrl: String) {
        // Guards against shouldOverrideUrlLoading() firing more than once
        // for what is effectively the same navigation (some WebView/OEM
        // versions do this) -- without it, two concurrent finishSignIn()
        // calls could redeem the same single-use authorization code twice,
        // and whichever loses the race would overwrite uiState with a
        // spurious Failed even after the other one already signed in.
        if (uiState != XboxSignInUiState.LoggingIn(start)) {
            return
        }
        uiState = XboxSignInUiState.Finishing
        scope.launch {
            try {
                XboxAuthClient.finishSignIn(context, start, redirectUrl)
                onSignedInState.value()
                // If the RN/JS process is still alive (the native Settings
                // Activity doesn't kill it), its own long-lived
                // Authentication/TokenStore instance -- loaded once at app
                // start -- has no way to notice the tokens this just wrote
                // to MMKV; actual xCloud streaming would keep seeing the
                // old, unauthenticated state. Same fix signOutOfXbox()
                // already uses for the opposite direction (sign-out).
                restartApp(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                uiState = XboxSignInUiState.Failed(e.message ?: e.toString())
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = { BackTopBar(title = stringResource(R.string.Login), onBack = onDismiss) },
        ) { contentPadding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(contentPadding),
                contentAlignment = Alignment.Center,
            ) {
                when (val state = uiState) {
                    is XboxSignInUiState.Starting, is XboxSignInUiState.Finishing -> CircularProgressIndicator()
                    is XboxSignInUiState.LoggingIn -> XboxLoginWebView(
                        authUrl = state.start.authUrl,
                        onRedirect = { url -> onRedirect(state.start, url) },
                    )
                    is XboxSignInUiState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(R.string.AuthFailDesc) + state.message,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(onClick = { retryKey += 1 }) {
                            Text(stringResource(R.string.Retry))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = onUseAlternateSignIn) {
                            Text(stringResource(R.string.try_another_sign_in_method))
                        }
                    }
                }
            }
        }
    }
}
