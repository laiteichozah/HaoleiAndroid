package org.marareih.haolei.ui.common

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/** One-off messages from a ViewModel to its screen (shown once, never replayed after rotation). */
sealed interface UiEvent {
    data class Message(val text: String) : UiEvent
}

class EventChannel {
    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()
    fun message(text: String) {
        _events.tryEmit(UiEvent.Message(text))
    }
}

@Composable
fun CollectMessages(events: Flow<UiEvent>, snackbarHost: SnackbarHostState) {
    LaunchedEffect(events) {
        events.collect { if (it is UiEvent.Message) snackbarHost.showSnackbar(it.text) }
    }
}

/**
 * Lets another screen (Search history) or another activity (a Quick Lookup popup's "Search in Haolei") hand a query to
 * Home's search bar. A conflated channel rather than a shared flow, so a query sent before Home exists is kept and
 * delivered once when it starts listening.
 */
@Singleton
class SearchLauncher @Inject constructor() {
    private val channel = Channel<String>(Channel.CONFLATED)
    val requests: Flow<String> = channel.receiveAsFlow()
    fun open(query: String) {
        channel.trySend(query)
    }
}
