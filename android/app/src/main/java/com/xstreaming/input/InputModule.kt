package com.xstreaming.input

import com.xstreaming.app.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Owned by S8. Replace the stub; keep the `create` signature. */
object InputModule {
    fun create(@Suppress("UNUSED_PARAMETER") container: AppContainer): InputBindingsRepository =
        StubInputBindingsRepository()
}

private class StubInputBindingsRepository : InputBindingsRepository {
    private val state = MutableStateFlow<Map<Int, GamepadControl>>(emptyMap())
    override val bindings: StateFlow<Map<Int, GamepadControl>> = state

    override fun setBinding(keyCode: Int, control: GamepadControl?) {
        state.value = if (control == null) state.value - keyCode else state.value + (keyCode to control)
    }

    override fun resetToDefaults() {
        state.value = emptyMap()
    }
}
