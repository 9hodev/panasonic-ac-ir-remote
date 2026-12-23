package com.panasonicremote

import android.content.Context
import androidx.core.content.edit
import java.time.LocalDateTime

/** Persists [RemoteState] in SharedPreferences. Unknown or damaged values fall back to defaults. */
class StateStore(context: Context) {
    private val prefs = context.getSharedPreferences("remote_state", Context.MODE_PRIVATE)

    fun save(s: RemoteState) = prefs.edit {
        putBoolean("power", s.power)
        putString("mode", s.mode.name)
        putInt("temperature", s.temperature)
        putString("fan", s.fan.name)
        putString("swingV", s.swingVertical.name)
        putString("swingH", s.swingHorizontal.name)
        putString("profile", s.profile.name)
        putBoolean("nanoe", s.nanoe)
        putBoolean("autoComfort", s.autoComfort)
        putString("countdownEnd", s.countdownEnd?.toString())
        putBoolean("scheduleEnabled", s.schedule.enabled)
        putInt("scheduleOn", s.schedule.on ?: NONE)
        putInt("scheduleOff", s.schedule.off ?: NONE)
        putString("syncedAt", s.syncedAt?.toString())
        putString("variant", s.variant.name)
        putInt("carrierHz", s.carrierHz)
        putInt("pulseStretch", s.pulseStretch)
        putBoolean("exactMinutes", s.exactMinutes)
        putInt("econaviCode", s.econaviCode ?: NONE)
    }

    fun load(): RemoteState {
        val d = RemoteState()
        return RemoteState(
            power = prefs.getBoolean("power", d.power),
            mode = enum("mode", d.mode),
            temperature = prefs.getInt("temperature", d.temperature)
                .coerceIn(PanasonicIrEncoder.MIN_TEMP, PanasonicIrEncoder.MAX_TEMP),
            fan = enum("fan", d.fan),
            swingVertical = enum("swingV", d.swingVertical),
            swingHorizontal = enum("swingH", d.swingHorizontal),
            profile = enum("profile", d.profile),
            nanoe = prefs.getBoolean("nanoe", d.nanoe),
            autoComfort = prefs.getBoolean("autoComfort", d.autoComfort),
            countdownEnd = dateTime("countdownEnd"),
            schedule = Schedule(
                enabled = prefs.getBoolean("scheduleEnabled", false),
                on = optionalInt("scheduleOn"),
                off = optionalInt("scheduleOff"),
            ),
            syncedAt = dateTime("syncedAt"),
            variant = enum("variant", d.variant),
            carrierHz = prefs.getInt("carrierHz", d.carrierHz),
            pulseStretch = prefs.getInt("pulseStretch", d.pulseStretch)
                .coerceIn(0, PanasonicIrEncoder.MAX_STRETCH),
            exactMinutes = prefs.getBoolean("exactMinutes", d.exactMinutes),
            econaviCode = optionalInt("econaviCode"),
        )
    }

    private inline fun <reified T : Enum<T>> enum(key: String, default: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: default

    private fun optionalInt(key: String): Int? = prefs.getInt(key, NONE).takeIf { it != NONE }

    private fun dateTime(key: String): LocalDateTime? =
        prefs.getString(key, null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

    private companion object {
        const val NONE = -1
    }
}
