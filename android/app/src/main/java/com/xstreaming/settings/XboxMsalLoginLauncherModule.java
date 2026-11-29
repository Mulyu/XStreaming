package com.xstreaming.settings;

import android.app.Activity;
import android.content.Intent;

import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReactContextBaseJavaModule;
import com.facebook.react.bridge.ReactMethod;

/**
 * The JS/RN bridge half of XboxSignInDialog.kt's Failed-state "try another
 * sign-in method" escape hatch -- same two-path (warm/cold) shape as
 * InputMappingLauncherModule, see its own doc comment. The dialog itself
 * only starts a plain Intent back to MainActivity (no bridge call for that
 * half); this module covers telling JS to actually navigate once
 * MainActivity is back on screen, plus the cold-start case.
 *
 * This is the one place the native Settings screen still hands off to the
 * JS Settings screen instead of handling something itself: useXcloudLogin.ts's
 * MSAL device-code flow (the fallback XAL itself falls back to when it
 * fails) was never ported to Kotlin, since the common XAL path doesn't need
 * it -- see XboxSignInDialog.kt's own doc comment.
 */
public class XboxMsalLoginLauncherModule extends ReactContextBaseJavaModule {
    public static final String ACTION_OPEN_XBOX_MSAL_LOGIN = "com.xstreaming.OPEN_XBOX_MSAL_LOGIN";
    public static final String EVENT_OPEN_XBOX_MSAL_LOGIN = "onOpenXboxMsalLogin";

    public XboxMsalLoginLauncherModule(ReactApplicationContext reactContext) {
        super(reactContext);
    }

    @Override
    public String getName() {
        return "XboxMsalLoginLauncherModule";
    }

    public static boolean shouldOpenXboxMsalLogin(Intent intent) {
        return intent != null && ACTION_OPEN_XBOX_MSAL_LOGIN.equals(intent.getAction());
    }

    @ReactMethod
    public void getInitialOpenXboxMsalLogin(Promise promise) {
        Activity activity = getCurrentActivity();
        Intent intent = activity != null ? activity.getIntent() : null;
        promise.resolve(shouldOpenXboxMsalLogin(intent));
    }
}
