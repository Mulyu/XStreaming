package com.xstreaming.gamepad

import androidx.compose.runtime.Composable
import com.xstreaming.app.AppContainer
import com.xstreaming.core.ui.NotMigratedScreen

/**
 * Owned by S9 (gamepad-editor). Ports of src/pages/custom-gamepad,
 * input-mapping, native-game-map, game-map-detail and
 * widgets/virtual-gamepad-editor. Bindings come from
 * `container.inputBindings` (S8). Keep these signatures.
 */
@Composable
fun CustomGamepadEntry(container: AppContainer, onBack: () -> Unit) {
    NotMigratedScreen("Custom gamepad", onBack)
}

@Composable
fun InputMappingEntry(container: AppContainer, onBack: () -> Unit) {
    NotMigratedScreen("Input mapping", onBack)
}

/** RN NativeGameMap. [button]/[keyCode] are set when returning from the detail screen. */
@Composable
fun GameMapEntry(
    container: AppContainer,
    button: String?,
    keyCode: Int?,
    onOpenButton: (button: String) -> Unit,
    onBack: () -> Unit,
) {
    NotMigratedScreen("Game map", onBack)
}

/** RN GameMapDetail: waits for a key press and reports it via [onMapped]. */
@Composable
fun GameMapDetailEntry(
    container: AppContainer,
    button: String,
    onMapped: (button: String, keyCode: Int) -> Unit,
    onBack: () -> Unit,
) {
    NotMigratedScreen("Game map: $button", onBack)
}
