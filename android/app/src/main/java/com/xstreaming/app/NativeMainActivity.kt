package com.xstreaming.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.xstreaming.app.navigation.XsApp
import com.xstreaming.core.ui.XsTheme

/**
 * The single Activity of the native app. During the migration it is only a
 * launcher entry in the dev flavor (src/dev/AndroidManifest.xml); prod keeps
 * launching the RN MainActivity until cutover (S12) moves the LAUNCHER
 * intent filter here.
 */
class NativeMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = AppContainer.get(this)
        setContent {
            XsTheme {
                XsApp(container)
            }
        }
    }
}
