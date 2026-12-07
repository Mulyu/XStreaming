package com.xstreaming.app.navigation

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.xstreaming.R
import com.xstreaming.app.AppContainer
import com.xstreaming.chart.ChartEntry
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.rememberIsTelevision
import com.xstreaming.core.ui.tvFocusRing
import com.xstreaming.gamepad.CustomGamepadEntry
import com.xstreaming.gamepad.GameMapDetailEntry
import com.xstreaming.gamepad.GameMapEntry
import com.xstreaming.gamepad.InputMappingEntry
import com.xstreaming.library.LibraryEntry
import com.xstreaming.library.LibraryMode
import com.xstreaming.library.TitleDetailEntry
import com.xstreaming.platform.PlatformNavigation
import com.xstreaming.platform.launch.TitleLaunch
import com.xstreaming.platform.platformGraph
import com.xstreaming.stream.StreamRequest
import com.xstreaming.stream.ui.StreamEntry

/**
 * App shell: tab bar on phones, side rail on TV, the NavHost that maps every
 * [Routes] entry to its feature's `XxxEntry` composable, and the app-wide
 * overlays (updater). [pendingLaunch] is a pinned shortcut or widget tile
 * the Activity was opened with; [onLaunchHandled] clears it once handled.
 */
@Composable
fun XsApp(
    container: AppContainer,
    pendingLaunch: TitleLaunch? = null,
    onLaunchHandled: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showTabs = currentRoute == null || currentRoute in Routes.tabs
    val isTv = rememberIsTelevision()
    val context = LocalContext.current
    val expiredMessage = stringResource(R.string.app_title_shortcut_expired)

    LaunchedEffect(pendingLaunch) {
        val launch = pendingLaunch ?: return@LaunchedEffect
        when (val target = TitleLaunchRouter.resolve(container, launch)) {
            is TitleLaunchRouter.Target.Stream -> navController.navigate(Routes.stream(target.request))
            is TitleLaunchRouter.Target.Detail -> navController.navigate(Routes.titleDetail(target.key))
            TitleLaunchRouter.Target.Expired -> Toast.makeText(context, expiredMessage, Toast.LENGTH_LONG).show()
            null -> Unit
        }
        onLaunchHandled()
    }

    // One NavHost instance moved between the two layouts: switching the UI mode in Settings must
    // not rebuild the screen (scroll position, selected lane, saved state) it was changed from.
    val navHost = remember(container, navController) {
        movableContentOf { XsNavHost(container, navController) }
    }

    Box(Modifier.fillMaxSize()) {
        if (isTv) {
            Row(Modifier.fillMaxSize().background(Palette.bg)) {
                if (showTabs) TabRail(currentRoute, navController)
                Box(Modifier.weight(1f)) { navHost() }
            }
        } else {
            Column(Modifier.fillMaxSize().background(Palette.bg)) {
                Box(Modifier.weight(1f)) { navHost() }
                if (showTabs) TabBar(currentRoute, navController)
            }
        }
        PlatformNavigation.Overlays(container)
    }
}

private data class Tab(val route: String, val labelRes: Int, val icon: ImageVector)

private val TABS = listOf(
    Tab(Routes.LIBRARY, R.string.app_tab_library, Icons.Filled.Home),
    Tab(Routes.STORE, R.string.app_tab_store, Icons.Filled.ShoppingCart),
    Tab(Routes.CHART, R.string.app_tab_chart, Icons.Filled.Star),
    Tab(PlatformNavigation.SETTINGS_ROUTE, R.string.app_tab_settings, Icons.Filled.Settings),
)

@Composable
private fun TabBar(currentRoute: String?, navController: NavHostController) {
    NavigationBar(containerColor = Palette.surface) {
        TABS.forEach { tab ->
            NavigationBarItem(
                selected = tab.route == currentRoute,
                onClick = { onTab(tab, navController) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.labelRes)) },
            )
        }
    }
}

@Composable
private fun TabRail(currentRoute: String?, navController: NavHostController) {
    NavigationRail(containerColor = Palette.surface) {
        TABS.forEach { tab ->
            NavigationRailItem(
                modifier = Modifier.tvFocusRing(),
                selected = tab.route == currentRoute,
                onClick = { onTab(tab, navController) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.labelRes)) },
            )
        }
    }
}

private fun onTab(tab: Tab, navController: NavHostController) {
    navController.navigate(tab.route) {
        popUpTo(Routes.LIBRARY) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun XsNavHost(container: AppContainer, navController: NavHostController) {
    val back: () -> Unit = { navController.popBackStack() }
    val play: (StreamRequest) -> Unit = { navController.navigate(Routes.stream(it)) }

    NavHost(navController = navController, startDestination = Routes.LIBRARY) {
        composable(Routes.LIBRARY) {
            LibraryEntry(
                container = container,
                onOpenTitle = { key -> navController.navigate(Routes.titleDetail(key)) },
                onPlay = play,
                mode = LibraryMode.OWNED,
            )
        }
        composable(Routes.STORE) {
            LibraryEntry(
                container = container,
                onOpenTitle = { key -> navController.navigate(Routes.titleDetail(key)) },
                onPlay = play,
                mode = LibraryMode.STORE,
            )
        }
        composable(Routes.CHART) {
            ChartEntry(
                container = container,
                onOpenTitle = { key -> navController.navigate(Routes.titleDetail(key)) },
            )
        }
        composable(
            Routes.TITLE_DETAIL,
            arguments = listOf(navArgument("key") { type = NavType.StringType }),
        ) { entry ->
            TitleDetailEntry(
                container = container,
                titleKey = entry.arguments?.getString("key").orEmpty(),
                onPlay = play,
                onBack = back,
            )
        }
        composable(
            Routes.STREAM,
            arguments = listOf("kind", "id", "title", "extra").map { name ->
                navArgument(name) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            },
        ) { entry ->
            val args = entry.arguments
            val request = StreamRequest.fromArgs(
                kind = args?.getString("kind"),
                id = args?.getString("id"),
                title = args?.getString("title"),
                extra = args?.getString("extra"),
            )
            StreamEntry(container = container, request = request, onExit = back)
        }
        platformGraph(
            container = container,
            onOpenInputMapping = { navController.navigate(Routes.INPUT_MAPPING) },
        )
        composable(Routes.CUSTOM_GAMEPAD) {
            CustomGamepadEntry(container = container, onBack = back)
        }
        composable(Routes.INPUT_MAPPING) {
            InputMappingEntry(container = container, onBack = back)
        }
        composable(
            Routes.GAME_MAP,
            arguments = listOf(
                navArgument("button") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("keyCode") {
                    type = NavType.IntType
                    defaultValue = -1
                },
            ),
        ) { entry ->
            GameMapEntry(
                container = container,
                button = entry.arguments?.getString("button")?.takeIf { it.isNotEmpty() },
                keyCode = entry.arguments?.getInt("keyCode")?.takeIf { it >= 0 },
                onOpenButton = { button -> navController.navigate(Routes.gameMapDetail(button)) },
                onBack = back,
            )
        }
        composable(
            Routes.GAME_MAP_DETAIL,
            arguments = listOf(navArgument("button") { type = NavType.StringType }),
        ) { entry ->
            GameMapDetailEntry(
                container = container,
                button = entry.arguments?.getString("button").orEmpty(),
                onMapped = { button, keyCode ->
                    navController.navigate(Routes.gameMap(button, keyCode)) {
                        popUpTo(Routes.GAME_MAP) { inclusive = true }
                    }
                },
                onBack = back,
            )
        }
    }
}
