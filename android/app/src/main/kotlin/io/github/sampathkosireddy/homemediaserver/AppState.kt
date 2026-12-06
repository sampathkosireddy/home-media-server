package io.github.sampathkosireddy.homemediaserver

import io.github.sampathkosireddy.homemediaserver.server.StreamSession
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Shared between the sharing service and the screen. */
object AppState {
    data class Status(
        val running: Boolean = false,
        /** "192.168.1.26:8200" while sharing on Wi-Fi. */
        val address: String? = null,
        val error: String? = null,
        val streams: List<StreamSession> = emptyList(),
        /** While sharing with nothing playing: when it turns off unless something plays. */
        val stopsAt: Long? = null,
        /** Why sharing is off, if the app turned it off itself. */
        val note: String? = null,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private val _settingsChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Fired when folders or the name change, so a running server picks them up. */
    val settingsChanged: SharedFlow<Unit> = _settingsChanged

    fun update(status: Status) {
        _status.value = status
    }

    fun settingsChanged() {
        _settingsChanged.tryEmit(Unit)
    }
}
