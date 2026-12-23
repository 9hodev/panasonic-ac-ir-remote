package com.panasonicremote

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds the remote's state and turns every change into an IR burst. All public functions must be
 * called on the main thread, which is what makes the unsynchronised fields below safe.
 */
class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    private val store = StateStore(app)
    private val transmitter = IrTransmitter(app)

    private val _state = MutableStateFlow(store.load().reconcile(LocalDateTime.now()))
    val state: StateFlow<RemoteState> = _state.asStateFlow()

    private val _now = MutableStateFlow(LocalDateTime.now())
    val now: StateFlow<LocalDateTime> = _now.asStateFlow()

    private val _lastSent = MutableStateFlow<LocalDateTime?>(null)

    /** When the phone last transmitted. Says nothing about whether the A/C received it. */
    val lastSent: StateFlow<LocalDateTime?> = _lastSent.asStateFlow()

    private val _results = Channel<IrResult>(Channel.BUFFERED)
    val results = _results.receiveAsFlow()

    val hasEmitter: Boolean get() = transmitter.hasEmitter
    fun listsCarrier(hz: Int): Boolean? = transmitter.listsCarrier(hz)

    /** A short frame to send, or null for "the full state as it is when its turn comes". */
    private val queue = Channel<ByteArray?>(Channel.UNLIMITED)
    private var statePending = false
    private var powerPressed = false

    init {
        viewModelScope.launch {
            for (shortFrame in queue) {
                val frame = shortFrame ?: takeStateFrame()
                val hz = _state.value.carrierHz
                val stretch = _state.value.pulseStretch
                val result = withContext(Dispatchers.IO) { transmitter.transmit(hz, frame, stretch) }
                if (result is IrResult.Sent) _lastSent.value = LocalDateTime.now()
                _results.trySend(result)
                delay(MESSAGE_GAP_MS)
            }
        }
    }

    /** Refreshes the displayed clock and applies timers that have fired. */
    fun tick() {
        _now.value = LocalDateTime.now()
        val current = _state.value
        val next = current.reconcile(_now.value)
        _state.value = next
        // syncedAt changes every tick; write to disk only when something visible changed.
        if (next.power != current.power || next.countdownEnd != current.countdownEnd) store.save(next)
    }

    // --- Core controls ---

    fun togglePower() {
        // Two quick presses cancel out on units whose power bit is a toggle.
        powerPressed = !powerPressed
        change { it.togglePower() }
    }

    fun changeTemperature(delta: Int) = change {
        it.copy(
            temperature = (it.temperature + delta)
                .coerceIn(PanasonicIrEncoder.MIN_TEMP, PanasonicIrEncoder.MAX_TEMP),
        )
    }

    fun setMode(mode: AcMode) = change { it.copy(mode = mode) }
    fun setFan(fan: FanSpeed) = change { it.copy(fan = fan) }
    fun setSwingVertical(swing: SwingVertical) = change { it.copy(swingVertical = swing) }
    fun setSwingHorizontal(swing: SwingHorizontal) = change { it.copy(swingHorizontal = swing) }
    fun setProfile(profile: Profile) = change { it.copy(profile = profile) }

    // --- Special functions ---

    /** DKE carries nanoe in the state. Other families only have a frame that flips it. */
    fun pressNanoe() {
        if (_state.value.variant.hasIonStateBit) {
            change { it.copy(nanoe = !it.nanoe) }
        } else {
            queue.trySend(PanasonicIrEncoder.ION_TOGGLE)
        }
    }

    fun toggleAutoComfort() {
        update { it.copy(autoComfort = !it.autoComfort) }
        val frame = if (_state.value.autoComfort) PanasonicIrEncoder.AUTO_COMFORT_ON
        else PanasonicIrEncoder.AUTO_COMFORT_OFF
        queue.trySend(frame)
    }

    fun pressEconavi() {
        val code = _state.value.econaviCode ?: return
        queue.trySend(PanasonicIrEncoder.encodeShort(code shr 8, code and 0xFF))
    }

    // --- Timers ---

    fun startCountdown(minutes: Int) = change { it.startCountdown(LocalDateTime.now(), minutes) }
    fun cancelCountdown() = change { it.copy(countdownEnd = null) }

    fun setSchedule(schedule: Schedule) {
        val wasEnabled = _state.value.schedule.enabled
        val exact = _state.value.exactMinutes
        val snapped = schedule.copy(
            on = schedule.on?.let { Timers.snap(it, exact) },
            off = schedule.off?.let { Timers.snap(it, exact) },
        )
        // Editing times while the schedule is off does not concern the A/C.
        if (wasEnabled || snapped.enabled) change { it.copy(schedule = snapped) }
        else update { it.copy(schedule = snapped) }
    }

    // --- Settings: stored only, nothing is transmitted ---

    fun setVariant(variant: ProtocolVariant) = update { it.copy(variant = variant) }
    fun setCarrier(hz: Int) = update { it.copy(carrierHz = hz) }
    fun setPulseStretch(stretch: Int) = update { it.copy(pulseStretch = stretch) }
    fun setExactMinutes(exact: Boolean) = update { it.copy(exactMinutes = exact) }
    fun setEconaviCode(code: Int?) = update { it.copy(econaviCode = code) }

    // --- Internals ---

    /** Applies [transform] to a state in which already fired timers are accounted for, and saves. */
    private fun update(transform: (RemoteState) -> RemoteState) {
        _now.value = LocalDateTime.now()
        _state.value = transform(_state.value.reconcile(_now.value))
        store.save(_state.value)
    }

    /** [update] and transmit. Taps made while a burst is on air collapse into one more burst. */
    private fun change(transform: (RemoteState) -> RemoteState) {
        update(transform)
        if (!statePending) {
            statePending = true
            queue.trySend(null)
        }
    }

    /** Encodes the state with the phone clock read immediately before transmission. */
    private fun takeStateFrame(): ByteArray {
        tick()
        val command = _state.value.toCommand(LocalDateTime.now(), powerPressed)
        statePending = false
        powerPressed = false
        return PanasonicIrEncoder.encodeState(command)
    }

    private companion object {
        /** Silence after a message, so that the unit sees the next one as separate. */
        const val MESSAGE_GAP_MS = 100L
    }
}
