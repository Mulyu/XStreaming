package com.xstreaming.stream.ui

import androidx.compose.runtime.Composable
import com.xstreaming.app.AppContainer
import com.xstreaming.core.ui.NotMigratedScreen
import com.xstreaming.stream.StreamRequest

/**
 * Owned by S7 (stream-ui). Port of src/pages/native-stream. Create the
 * session with `container.streams.create(request)` and talk to it only
 * through com.xstreaming.stream.StreamSession. [request] is null when the
 * route arguments were invalid.
 */
@Composable
fun StreamEntry(
    container: AppContainer,
    request: StreamRequest?,
    onExit: () -> Unit,
) {
    NotMigratedScreen("Stream: ${request?.title.orEmpty()}", onExit)
}
