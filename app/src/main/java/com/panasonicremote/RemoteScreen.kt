package com.panasonicremote

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ink = Color(0xFF0D1417)
private val Panel = Color(0xFF162126)
private val Raised = Color(0xFF22313A)
private val Mist = Color(0xFFE6EFF2)
private val Fog = Color(0xFF9DB0B8)
private val Ice = Color(0xFF7FD6E8)
private val Moss = Color(0xFF9BD6A4)
private val Sand = Color(0xFFE9C58A)
private val Coral = Color(0xFFFFB4A6)

private val PULSE_LENGTHS = mapOf(0 to "Standard", 50 to "Long", 100 to "Longer", 150 to "Longest")
private val CARRIERS = listOf(36_700, 37_500, 38_000, 38_500, 39_000)
private val CHIP_MINUTES = listOf(30, 60, 90, 120, 180, 240)

private fun accentFor(mode: AcMode) = when (mode) {
    AcMode.AUTO -> Moss
    AcMode.COOL -> Ice
    AcMode.DRY, AcMode.MILD_DRY -> Sand
}

private val AcMode.label
    get() = when (this) {
        AcMode.AUTO -> "Auto"
        AcMode.COOL -> "Cool"
        AcMode.DRY -> "Dry"
        AcMode.MILD_DRY -> "Mild dry"
    }

private val FanSpeed.label get() = if (this == FanSpeed.AUTO) "Auto" else name.drop(1)

private val SwingVertical.label
    get() = when (this) {
        SwingVertical.AUTO -> "Auto"
        SwingVertical.HIGHEST -> "Top"
        SwingVertical.HIGH -> "High"
        SwingVertical.MIDDLE -> "Mid"
        SwingVertical.LOW -> "Low"
        SwingVertical.LOWEST -> "Down"
    }

private val SwingHorizontal.label
    get() = when (this) {
        SwingHorizontal.AUTO -> "Auto"
        SwingHorizontal.FULL_LEFT -> "◀◀"
        SwingHorizontal.LEFT -> "◀"
        SwingHorizontal.MIDDLE -> "Mid"
        SwingHorizontal.RIGHT -> "▶"
        SwingHorizontal.FULL_RIGHT -> "▶▶"
    }

private val SwingHorizontal.spoken get() = name.lowercase().replace('_', ' ')

private val Profile.label get() = name.lowercase().replaceFirstChar { it.uppercase() }

@Composable
fun RemoteScreen(viewModel: RemoteViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val lastSent by viewModel.lastSent.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.tick()
                delay(1000L - System.currentTimeMillis() % 1000)
            }
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.results.collect { result ->
            val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            view.performHapticFeedback(
                when {
                    result is IrResult.Sent && modern -> HapticFeedbackConstants.CONFIRM
                    result is IrResult.Sent -> HapticFeedbackConstants.VIRTUAL_KEY
                    modern -> HapticFeedbackConstants.REJECT
                    else -> HapticFeedbackConstants.LONG_PRESS
                },
            )
            if (result is IrResult.Failed) {
                launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar("Not sent: ${result.reason}")
                }
            }
        }
    }
    val accent by animateColorAsState(if (state.power) accentFor(state.mode) else Fog, label = "accent")
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accent,
            onPrimary = Ink,
            background = Ink,
            onBackground = Mist,
            surface = Panel,
            onSurface = Mist,
            onSurfaceVariant = Fog,
            surfaceContainerLow = Panel,
            surfaceContainerHigh = Panel,
            surfaceContainerHighest = Raised,
            error = Coral,
        ),
    ) {
        Scaffold(
            containerColor = Ink,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = { ThumbBar(state, viewModel) },
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Display(
                    state, now, lastSent, viewModel.hasEmitter,
                    onHelp = { showHelp = true }, onSettings = { showSettings = true },
                )
                TimerSection(state, now, viewModel)
                Section("Mode") {
                    Options(AcMode.entries, state.mode, { it.label }, viewModel::setMode)
                }
                Section("Fan speed") {
                    Options(FanSpeed.entries, state.fan, { it.label }, viewModel::setFan)
                }
                Section("Power level") {
                    Options(Profile.entries, state.profile, { it.label }, viewModel::setProfile)
                }
                Section("Vertical swing") {
                    Options(SwingVertical.entries, state.swingVertical, { it.label }, viewModel::setSwingVertical)
                }
                if (state.variant.hasHorizontalSwing) {
                    Section("Horizontal swing") {
                        Options(
                            SwingHorizontal.entries, state.swingHorizontal, { it.label },
                            viewModel::setSwingHorizontal, spoken = { it.spoken },
                        )
                    }
                }
                SpecialFunctions(state, viewModel)
                ScheduleSection(state, viewModel)
                Spacer(Modifier.height(4.dp))
            }
        }
        if (showHelp) HelpSheet { showHelp = false }
        if (showSettings) SettingsSheet(state, viewModel) { showSettings = false }
    }
}

/** What the A/C should be doing right now. */
@Composable
private fun Display(
    state: RemoteState, now: LocalDateTime, lastSent: LocalDateTime?, hasEmitter: Boolean,
    onHelp: () -> Unit, onSettings: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Phone clock ${Timers.formatTime(now.minuteOfDay)}", color = Fog, fontSize = 14.sp)
                if (lastSent != null) {
                    Text(
                        "Last sent %02d:%02d:%02d".format(lastSent.hour, lastSent.minute, lastSent.second),
                        color = Fog, fontSize = 14.sp,
                    )
                }
            }
            IconButton(onClick = onHelp) {
                Icon(painterResource(R.drawable.ic_help), "Help", tint = Fog)
            }
            IconButton(onClick = onSettings) {
                Icon(painterResource(R.drawable.ic_settings), "Settings", tint = Fog)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${state.temperature}°",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 96.sp, lineHeight = 100.sp, fontWeight = FontWeight.Light,
            )
            Spacer(Modifier.width(20.dp))
            Column {
                Text(
                    if (state.power) state.mode.label else "Off",
                    fontSize = 24.sp, fontWeight = FontWeight.Medium,
                )
                Text(
                    if (state.fan == FanSpeed.AUTO) "Fan auto" else "Fan ${state.fan.label}",
                    color = Fog,
                )
                if (state.profile != Profile.NORMAL) Text(state.profile.label, color = Fog)
            }
        }
        if (!hasEmitter) {
            Text("This phone has no IR blaster, so nothing will be sent.", color = Coral)
        }
    }
}

@Composable
private fun TimerSection(state: RemoteState, now: LocalDateTime, viewModel: RemoteViewModel) {
    var showCustom by rememberSaveable { mutableStateOf(false) }
    val end = state.countdownEnd
    fun targetOf(minutes: Int) =
        Timers.formatTime(Timers.target(now, minutes, state.exactMinutes).minuteOfDay)

    Surface(shape = RoundedCornerShape(24.dp), color = Panel) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (end == null) "Turn off in"
                else "OFF in ${Timers.formatDuration(Timers.minutesLeft(now, end))} " +
                    "(at ${Timers.formatTime(end.minuteOfDay)})",
                fontSize = 20.sp, fontWeight = FontWeight.Medium,
                color = if (end == null) Mist else MaterialTheme.colorScheme.primary,
            )
            CHIP_MINUTES.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { minutes ->
                        TimerChip(
                            if (minutes == 90) "1.5h" else Timers.formatDuration(minutes),
                            "at ${targetOf(minutes)}",
                            Modifier.weight(1f),
                        ) { viewModel.startCountdown(minutes) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Custom", Modifier.weight(1f)) { showCustom = true }
                PillButton("Cancel timer", Modifier.weight(1f), enabled = end != null) {
                    viewModel.cancelCountdown()
                }
            }
        }
    }
    if (showCustom) {
        CustomTimerDialog(::targetOf, onDismiss = { showCustom = false }) {
            showCustom = false
            viewModel.startCountdown(it)
        }
    }
}

@Composable
private fun TimerChip(label: String, target: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.heightIn(min = 60.dp), shape = RoundedCornerShape(16.dp), color = Raised) {
        Column(
            Modifier.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(label, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(target, fontSize = 13.sp, color = Fog)
        }
    }
}

@Composable
private fun CustomTimerDialog(targetOf: (Int) -> String, onDismiss: () -> Unit, onStart: (Int) -> Unit) {
    var minutes by rememberSaveable { mutableIntStateOf(40) }
    fun step(delta: Int) {
        minutes = (minutes + delta).coerceIn(Timers.MIN_COUNTDOWN, Timers.MAX_COUNTDOWN)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Turn off in") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    Timers.formatDuration(minutes),
                    Modifier.fillMaxWidth(), fontSize = 44.sp, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text("at ${targetOf(minutes)}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("−1h", Modifier.weight(1f)) { step(-60) }
                    PillButton("−10", Modifier.weight(1f)) { step(-10) }
                    PillButton("+10", Modifier.weight(1f)) { step(10) }
                    PillButton("+1h", Modifier.weight(1f)) { step(60) }
                }
            }
        },
        confirmButton = { TextButton({ onStart(minutes) }) { Text("Start timer") } },
        dismissButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

@Composable
private fun SpecialFunctions(state: RemoteState, viewModel: RemoteViewModel) {
    Section("Special functions") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(
                "nanoe-G", Modifier.weight(1f),
                selected = state.variant.hasIonStateBit && state.nanoe,
                onClick = viewModel::pressNanoe,
            )
            PillButton(
                "ECONAVI", Modifier.weight(1f),
                enabled = state.econaviCode != null, onClick = viewModel::pressEconavi,
            )
            PillButton(
                "Comfort", Modifier.weight(1f),
                selected = state.autoComfort, onClick = viewModel::toggleAutoComfort,
            )
        }
        val notes = listOfNotNull(
            "nanoe-G switches on or off with each press; check the light on the unit."
                .takeIf { !state.variant.hasIonStateBit },
            "ECONAVI needs a code from your remote. Enter it in Settings."
                .takeIf { state.econaviCode == null },
        )
        notes.forEach { Text(it, color = Fog, fontSize = 13.sp) }
    }
}

@Composable
private fun ScheduleSection(state: RemoteState, viewModel: RemoteViewModel) {
    val schedule = state.schedule
    var editingOn by rememberSaveable { mutableStateOf<Boolean?>(null) }

    Surface(shape = RoundedCornerShape(24.dp), color = Panel) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleRow(
                "24-hour schedule", "Fixed on and off times, using the phone clock",
                schedule.enabled, enabled = schedule.on != null || schedule.off != null,
            ) { viewModel.setSchedule(schedule.copy(enabled = it)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fun text(name: String, time: Int?) = "$name ${time?.let(Timers::formatTime) ?: "not set"}"
                PillButton(text("On", schedule.on), Modifier.weight(1f)) { editingOn = true }
                PillButton(text("Off", schedule.off), Modifier.weight(1f)) { editingOn = false }
            }
        }
    }
    editingOn?.let { isOn ->
        fun save(time: Int?) {
            editingOn = null
            val next = if (isOn) schedule.copy(on = time) else schedule.copy(off = time)
            viewModel.setSchedule(next.copy(enabled = next.enabled && (next.on != null || next.off != null)))
        }
        TimeDialog(
            title = if (isOn) "Turn on at" else "Turn off at",
            initial = (if (isOn) schedule.on else schedule.off) ?: if (isOn) 18 * 60 else 6 * 60,
            exact = state.exactMinutes,
            onDismiss = { editingOn = null }, onClear = { save(null) }, onSet = ::save,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(
    title: String, initial: Int, exact: Boolean,
    onDismiss: () -> Unit, onClear: () -> Unit, onSet: (Int) -> Unit,
) {
    val picker = rememberTimePickerState(initial / 60, initial % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(picker)
                if (!exact) Text("Rounded to the nearest 10 minutes", color = Fog, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton({ onSet(picker.hour * 60 + picker.minute) }) { Text("Set") } },
        dismissButton = { TextButton(onClear) { Text("Clear") } },
    )
}

/** Power and temperature, always within reach of the thumb. */
@Composable
private fun ThumbBar(state: RemoteState, viewModel: RemoteViewModel) {
    Surface(color = Panel, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton("−", "Lower temperature", state.temperature > PanasonicIrEncoder.MIN_TEMP) {
                viewModel.changeTemperature(-1)
            }
            Surface(
                onClick = viewModel::togglePower,
                modifier = Modifier.size(80.dp),
                shape = CircleShape,
                color = if (state.power) MaterialTheme.colorScheme.primary else Raised,
                contentColor = if (state.power) Ink else Mist,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(R.drawable.ic_power),
                        if (state.power) "Turn off" else "Turn on", Modifier.size(36.dp),
                    )
                }
            }
            RoundButton("+", "Raise temperature", state.temperature < PanasonicIrEncoder.MAX_TEMP) {
                viewModel.changeTemperature(1)
            }
        }
    }
}

@Composable
private fun RoundButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick, Modifier.size(72.dp).semantics { contentDescription = description },
        enabled = enabled, shape = CircleShape, color = Raised,
        contentColor = if (enabled) Mist else Fog.copy(alpha = 0.4f),
    ) {
        Box(contentAlignment = Alignment.Center) { Text(symbol, fontSize = 34.sp) }
    }
}

private val HELP = listOf(
    "No beep?" to "The A/C beeps when it receives a command. If it stays silent, point the top edge " +
        "of the phone straight at the unit's receiver, usually next to its indicator lights, and " +
        "press again. Holding the phone lower can help, even though the A/C is high up. So can " +
        "moving closer and keeping your finger or case off the top edge.",
    "How do I send again without changing anything?" to "Tap the mode that is already selected. " +
        "Every command carries all settings, so one beep brings the A/C fully up to date.",
    "Never any beep?" to "In Settings, try the other carrier frequencies first, then Standard " +
        "pulse length, then the other remote types.",
    "Does tapping 30m set the timer right away?" to "Yes. The off time is sent immediately and the " +
        "TIMER light on the A/C should turn on. The A/C then switches itself off, so the phone can " +
        "be put away.",
    "Why is the off time not exactly 30 minutes away?" to "The original remotes set timers in " +
        "10-minute steps, so the time is rounded to the nearest one. The time shown is the time sent.",
    "Can I still use the original remote?" to "Yes, but the app cannot see what it changed. The next " +
        "command from the app replaces all settings with the ones shown here.",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HelpSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            HELP.forEach { (question, answer) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(question, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Text(answer, color = Fog, fontSize = 15.sp, lineHeight = 22.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(state: RemoteState, viewModel: RemoteViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Section("Remote type") {
                Options(ProtocolVariant.entries, state.variant, { it.name }, viewModel::setVariant)
                Text(
                    "If the A/C does not respond, try another type, then press a button such as " +
                        "temperature. Units with nanoe-G and ECONAVI may need RKR.",
                    color = Fog, fontSize = 13.sp,
                )
                if (state.variant.powerBitToggles) {
                    Text(
                        "CKP units only understand “switch power”, so the power shown here can be " +
                            "the opposite of the real state.",
                        color = Coral, fontSize = 13.sp,
                    )
                }
            }
            Section("Carrier frequency (kHz)") {
                Options(CARRIERS, state.carrierHz, { "${it / 1000.0}".removeSuffix(".0") }, viewModel::setCarrier)
                val note = when {
                    !viewModel.hasEmitter -> "No IR blaster found on this phone."
                    viewModel.listsCarrier(state.carrierHz) == false ->
                        "This phone does not list this frequency as supported. It may still work."
                    else -> null
                }
                if (note != null) Text(note, color = Coral, fontSize = 13.sp)
            }
            Section("Pulse length") {
                Options(
                    PULSE_LENGTHS.keys.toList(), state.pulseStretch, { PULSE_LENGTHS.getValue(it) },
                    viewModel::setPulseStretch,
                )
                Text(
                    "Longer pulses can reach further. If the A/C does not respond even up close, try " +
                        "Standard.",
                    color = Fog, fontSize = 13.sp,
                )
            }
            ToggleRow(
                "Exact-minute timers",
                "Original remotes set timers in 10-minute steps, so times are rounded. " +
                    "Turn this on to send the exact minute; your A/C may ignore it.",
                state.exactMinutes, onChange = viewModel::setExactMinutes,
            )
            EconaviCodeField(state.econaviCode, viewModel::setEconaviCode)
        }
    }
}

@Composable
private fun EconaviCodeField(code: Int?, onChange: (Int?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(code?.let { "%04X".format(it) } ?: "") }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            text = input.uppercase().filter { it in "0123456789ABCDEF" }.take(4)
            onChange(text.takeIf { it.length == 4 }?.toInt(16))
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("ECONAVI code (4 hex digits)") },
        supportingText = {
            Text("Bytes 14 and 15 of the 16-byte frame your remote sends, read with an IR receiver.")
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false,
        ),
        singleLine = true,
    )
}

// --- Building blocks ---

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Fog, fontSize = 14.sp)
        content()
    }
}

/** One row of mutually exclusive choices. */
@Composable
private fun <T> Options(
    options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit,
    spoken: (T) -> String = label,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel)
            .border(1.dp, Raised, RoundedCornerShape(16.dp)).padding(4.dp).selectableGroup(),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .selectable(isSelected, role = Role.RadioButton) { onSelect(option) }
                    .semantics { contentDescription = spoken(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option), color = if (isSelected) Ink else Mist, fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PillButton(
    label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    selected: Boolean = false, onClick: () -> Unit,
) {
    Surface(
        onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Raised,
        contentColor = when {
            selected -> Ink
            enabled -> Mist
            else -> Fog.copy(alpha = 0.5f)
        },
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun ToggleRow(
    title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = Fog, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.semantics { contentDescription = title })
    }
}
