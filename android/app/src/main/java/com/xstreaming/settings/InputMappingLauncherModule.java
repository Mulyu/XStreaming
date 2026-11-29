package com.xstreaming.settings;

import android.app.Activity;
import android.content.Intent;

import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReactContextBaseJavaModule;
import com.facebook.react.bridge.ReactMethod;

/**
 * The JS/RN bridge half of the "Key mapping" row's native -> JS navigation
 * (SettingsScreen.kt's CommonLane). That row starts a plain Android Intent
 * back to MainActivity directly -- no bridge call of its own needed for
 * that half: MainActivity's own android:launchMode="singleTask" plus
 * FLAG_ACTIVITY_CLEAR_TOP/SINGLE_TOP (the same flags
 * TitleShortcutManagerModule's own buildOpenTitleIntent() uses) brings the
 * already-running MainActivity back to the front and finishes
 * SettingsActivity.
 *
 * This module only covers the other half: telling JS to actually navigate
 * to the InputMapping screen once MainActivity is back on screen.
 * MainActivity.onNewIntent() emits EVENT_OPEN_INPUT_MAPPING for the normal
 * (warm) case, where that Activity instance is still alive;
 * getInitialOpenInputMapping() below covers a cold start (Android killed
 * MainActivity's process while Settings was in the foreground, so a fresh
 * instance's onCreate() sees this Intent instead of onNewIntent()) -- the
 * same two-path shape ShortcutManager.getInitialShortcut()/
 * onTitleShortcutOpen already uses for shortcut intents.
 */
public class InputMappingLauncherModule extends ReactContextBaseJavaModule {
    public static final String ACTION_OPEN_INPUT_MAPPING = "com.xstreaming.OPEN_INPUT_MAPPING";
    public static final String EVENT_OPEN_INPUT_MAPPING = "onOpenInputMapping";

    public InputMappingLauncherModule(ReactApplicationContext reactContext) {
        super(reactContext);
    }

    @Override
    public String getName() {
        return "InputMappingLauncherModule";
    }

    public static boolean shouldOpenInputMapping(Intent intent) {
        return intent != null && ACTION_OPEN_INPUT_MAPPING.equals(intent.getAction());
    }

    @ReactMethod
    public void getInitialOpenInputMapping(Promise promise) {
        Activity activity = getCurrentActivity();
        Intent intent = activity != null ? activity.getIntent() : null;
        promise.resolve(shouldOpenInputMapping(intent));
    }
}
