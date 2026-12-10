package com.xstreaming.gamepad

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.xstreaming.app.AppContainer
import com.xstreaming.core.ui.PadSkin
import com.xstreaming.gamepad.model.GameMapDraft
import com.xstreaming.gamepad.model.GamepadProfileStore
import com.xstreaming.gamepad.ui.GameMapDetailScreen
import com.xstreaming.gamepad.ui.GameMapScreen
import com.xstreaming.gamepad.ui.InputMappingScreen
import com.xstreaming.gamepad.ui.MappingTab
import com.xstreaming.gamepad.ui.VirtualGamepadEditor
import com.xstreaming.gamepad.ui.saveEditorResult
import com.xstreaming.input.MouseLookStore

/**
 * Owned by S9 (gamepad-editor). Ports of src/pages/custom-gamepad,
 * input-mapping, native-game-map, game-map-detail and
 * widgets/virtual-gamepad-editor. Bindings come from
 * `container.inputBindings` (S8). Keep these signatures.
 */
@Composable
fun CustomGamepadEntry(container: AppContainer, onBack: () -> Unit) {
    val store = remember(container) { GamepadProfileStore(container.keyValueStore) }
    // The out-of-game editor edits the default profile only; each game gets its
    // own copy of it the first time it is launched (S7 edits that copy).
    val profile = remember(store) { store.defaultProfile() }
    LandscapeImmersive()
    BackHandler(onBack = onBack)
    val settings by container.settings.settings.collectAsState()
    VirtualGamepadEditor(
        store = store,
        profileName = profile,
        skin = PadSkin.fromKey(settings.padSkin),
        onSkinChange = { skin -> container.settings.update { it.copy(padSkin = skin.key) } },
        onSave = { result ->
            store.saveEditorResult(GamepadProfileStore.DEFAULT_PROFILE, result)
            onBack()
        },
        onCancel = onBack,
    )
}

@Composable
fun InputMappingEntry(container: AppContainer, onBack: () -> Unit) {
    // The gamepad and virtual-controller tabs open their screens in place, so
    // this route needs no extra navigation callbacks from XsApp.
    var sub by remember { mutableStateOf<SubScreen?>(null) }
    var gameMapButton by remember { mutableStateOf<String?>(null) }
    val mouseLook = remember(container) { MouseLookStore(container.keyValueStore) }
    var mouseLookReverseY by remember(mouseLook) { mutableStateOf(mouseLook.reverseYXbox()) }
    when (sub) {
        SubScreen.VIRTUAL -> CustomGamepadEntry(container, onBack = { sub = null })
        SubScreen.GAME_MAP -> {
            val detail = gameMapButton
            if (detail != null) {
                BackHandler { gameMapButton = null }
                GameMapDetailScreen(
                    button = detail,
                    onMapped = { button, keyCode ->
                        GameMapDraft.set(button, keyCode)
                        gameMapButton = null
                    },
                    onBack = { gameMapButton = null },
                )
            } else {
                GameMapFlow(
                    container = container,
                    onOpenButton = { gameMapButton = it },
                    onBack = { sub = null },
                )
            }
        }
        null -> InputMappingScreen(
            keyMouse = container.inputBindings.keyMouse,
            mouseLookUp = mouseLookReverseY,
            onToggleMouseLook = {
                mouseLookReverseY = !mouseLookReverseY
                mouseLook.setReverseYXbox(mouseLookReverseY)
            },
            onResetMouseLook = {
                mouseLook.reset()
                mouseLookReverseY = mouseLook.reverseYXbox()
            },
            onOpenGamepadMap = {
                GameMapDraft.clear()
                sub = SubScreen.GAME_MAP
            },
            onOpenVirtualGamepad = { sub = SubScreen.VIRTUAL },
            onBack = onBack,
            initialTab = MappingTab.KBM,
        )
    }
}

private enum class SubScreen { GAME_MAP, VIRTUAL }

/** RN NativeGameMap. [button]/[keyCode] are set when returning from the detail screen. */
@Composable
fun GameMapEntry(
    container: AppContainer,
    button: String?,
    keyCode: Int?,
    onOpenButton: (button: String) -> Unit,
    onBack: () -> Unit,
) {
    // A fresh visit starts from what is stored; a return from the detail screen
    // (a new entry carrying button/keyCode) adds the new key to the draft.
    // Saveable, so coming back from the detail screen with Back (this entry is
    // recomposed from the back stack) does not throw the draft away.
    val handled = rememberSaveable(button, keyCode) { booleanArrayOf(false) }
    if (!handled[0]) {
        handled[0] = true
        if (button != null && keyCode != null) {
            GameMapDraft.current(container.inputBindings)
            GameMapDraft.set(button, keyCode)
        } else {
            GameMapDraft.clear()
        }
    }
    GameMapFlow(container, onOpenButton, onBack)
}

@Composable
private fun GameMapFlow(container: AppContainer, onOpenButton: (String) -> Unit, onBack: () -> Unit) {
    val bindings = container.inputBindings
    // The detail screen writes the draft while this screen is out of
    // composition, so reading it when this screen (re)enters is enough.
    var map by remember { mutableStateOf(GameMapDraft.current(bindings)) }
    val leave = {
        GameMapDraft.clear()
        onBack()
    }
    BackHandler(onBack = leave)
    GameMapScreen(
        map = map,
        onOpenButton = onOpenButton,
        onSave = {
            GameMapDraft.save(bindings, map)
            leave()
        },
        onReset = {
            val defaults = GameMapDraft.defaults()
            GameMapDraft.replace(defaults)
            map = defaults
        },
        onBack = leave,
    )
}

/** RN GameMapDetail: waits for a key press and reports it via [onMapped]. */
@Composable
fun GameMapDetailEntry(
    container: AppContainer,
    button: String,
    onMapped: (button: String, keyCode: Int) -> Unit,
    onBack: () -> Unit,
) {
    GameMapDetailScreen(button = button, onMapped = onMapped, onBack = onBack)
}

/**
 * RN useCustomGamepad's FullScreenManager.immersiveModeOn + lockToLandscape
 * while the editor is open. On leave the orientation the activity had before
 * is restored, not forced to portrait, so TV and tablets keep their own.
 */
@Composable
private fun LandscapeImmersive() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val activity = context.findActivity()
        if (activity == null) {
            onDispose { }
        } else {
            val previous = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                controller.show(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = previous
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
