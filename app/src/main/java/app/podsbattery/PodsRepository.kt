package app.podsbattery

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Link { DISCONNECTED, CONNECTING, OPEN, FAILED }

/** What the app currently knows, shared by the service, the notifications and the main screen. */
data class PodsState(
    /** A paired device named like "AirPods" is connected over Bluetooth. */
    val connected: Boolean = false,
    val name: String? = null,
    /** State of the direct control channel to the AirPods. */
    val link: Link = Link.DISCONNECTED,
    val error: String? = null,
    val battery: Aap.Battery? = null,
    val noiseMode: Aap.NoiseMode? = null,
    /** System.currentTimeMillis of the last battery packet. */
    val batteryAt: Long = 0,
    val lastPacketHex: String? = null,
    val bluetoothOn: Boolean = true,
)

object PodsRepository {
    private val _state = MutableStateFlow(PodsState())
    val state: StateFlow<PodsState> = _state.asStateFlow()

    fun update(transform: (PodsState) -> PodsState) {
        synchronized(this) { _state.value = transform(_state.value) }
    }

    /** Set by the running service so the screen can send commands; null when not connected. */
    @Volatile var client: AapClient? = null
}
