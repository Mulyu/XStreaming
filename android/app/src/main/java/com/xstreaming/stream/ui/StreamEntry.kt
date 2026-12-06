package com.xstreaming.stream.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.xstreaming.app.AppContainer
import com.xstreaming.stream.StreamRequest

/**
 * Owned by S7 (stream-ui). Port of src/pages/native-stream. Creates the
 * session with `container.streams.create(request)` and talks to it only
 * through com.xstreaming.stream.StreamSession. [request] is null when the
 * route arguments were invalid: then there is nothing to stream, so leave.
 */
@Composable
fun StreamEntry(
    container: AppContainer,
    request: StreamRequest?,
    onExit: () -> Unit,
) {
    if (request == null) {
        LaunchedEffect(Unit) { onExit() }
        return
    }
    StreamScreen(container, request, onExit)
}
