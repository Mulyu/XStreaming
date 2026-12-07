package com.xstreaming.core.ui

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows

/**
 * Hosts a composable in a plain ComponentActivity through ActivityScenario, the way the e2e tests
 * launch the app. (Robolectric.buildActivity + setContent works for one class per JVM only: the
 * next Compose test class then never gets idle.) Pair it with createEmptyComposeRule() and close the
 * returned scenario in an @After.
 */
internal fun launchComposeContent(content: @Composable () -> Unit): ActivityScenario<ComponentActivity> {
    val app = ApplicationProvider.getApplicationContext<Application>()
    // ComponentActivity is not in the app manifest; the unit tests register it themselves.
    Shadows.shadowOf(app.packageManager)
        .addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    val scenario = ActivityScenario.launch(ComponentActivity::class.java)
    scenario.onActivity { it.setContent(content = content) }
    return scenario
}
