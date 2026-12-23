package com.panasonicremote

import java.time.Duration
import java.time.LocalDateTime

/** Exact 24 h schedule. Times are minutes since midnight; null = that half is not used. */
data class Schedule(
    val enabled: Boolean = false,
    val on: Int? = null,
    val off: Int? = null,
)

/**
 * What the app believes the A/C is doing, plus settings. IR is one-way, so this is an assumption,
 * not a reading. Pure Kotlin so that all the timer rules can be unit-tested.
 */
data class RemoteState(
    val power: Boolean = false,
    val mode: AcMode = AcMode.COOL,
    val temperature: Int = 25,
    val fan: FanSpeed = FanSpeed.AUTO,
    val swingVertical: SwingVertical = SwingVertical.AUTO,
    val swingHorizontal: SwingHorizontal = SwingHorizontal.AUTO,
    val profile: Profile = Profile.NORMAL,
    val nanoe: Boolean = false,
    val autoComfort: Boolean = false,
    /** When the running countdown switches the A/C off. */
    val countdownEnd: LocalDateTime? = null,
    val schedule: Schedule = Schedule(),
    /** Up to when timer events have been applied to [power]. */
    val syncedAt: LocalDateTime? = null,

    val variant: ProtocolVariant = ProtocolVariant.DKE,
    /** 38 kHz is what a CS-PC18QKT (remote PN1122) was seen to respond to. */
    val carrierHz: Int = 38_000,
    /**
     * See [PanasonicIrEncoder.toPulses]. Of 0, 50 and 100, the last reached furthest from a
     * POCO X6 Pro to a CS-PC18QKT.
     */
    val pulseStretch: Int = 100,
    /** Send timers to the minute instead of on the 10-minute grid the real remotes use. */
    val exactMinutes: Boolean = false,
    /** The two identifying bytes of the ECONAVI frame, if the user has supplied them. */
    val econaviCode: Int? = null,
) {
    /** The off time to transmit. A running countdown takes priority over the schedule. */
    fun effectiveOff(now: LocalDateTime): Int? =
        countdownEnd?.takeIf { it.isAfter(now) }?.minuteOfDay
            ?: schedule.off.takeIf { schedule.enabled }

    fun effectiveOn(): Int? = schedule.on.takeIf { schedule.enabled }

    /**
     * Starts a countdown. An OFF timer only makes sense on a running unit, so this also turns the
     * A/C on, except on CKP where the power bit is a toggle and could switch a running unit off.
     */
    fun startCountdown(now: LocalDateTime, minutes: Int): RemoteState = copy(
        countdownEnd = Timers.target(now, minutes, exactMinutes),
        power = power || !variant.powerBitToggles,
    )

    fun togglePower(): RemoteState =
        if (power) copy(power = false, countdownEnd = null) else copy(power = true)

    /**
     * Applies any timer that has fired since [syncedAt], so that the next command does not, for
     * example, switch the A/C back on after its countdown ended.
     */
    fun reconcile(now: LocalDateTime): RemoteState {
        val since = syncedAt ?: return copy(syncedAt = now)
        // The phone clock went backwards (travel, manual change): restart from here.
        if (since.isAfter(now)) return copy(syncedAt = now)

        val events = buildList {
            if (schedule.enabled) {
                schedule.on?.let { add(Timers.lastOccurrence(now, it) to true) }
                // While a countdown was running, its time was sent in place of the scheduled one.
                if (countdownEnd == null) {
                    schedule.off?.let { add(Timers.lastOccurrence(now, it) to false) }
                }
            }
            countdownEnd?.let { add(it to false) }
        }
        val fired = events.filter { (at, _) -> at.isAfter(since) && !at.isAfter(now) }
        return copy(
            power = fired.maxByOrNull { it.first }?.second ?: power,
            countdownEnd = countdownEnd?.takeIf { it.isAfter(now) },
            syncedAt = now,
        )
    }

    /**
     * Builds the command to transmit at [now], always with the phone's current clock.
     * [powerPressed] matters only on CKP, where the power bit must be sent just for that button.
     */
    fun toCommand(now: LocalDateTime, powerPressed: Boolean) = AcCommand(
        variant = variant,
        powerBit = if (variant.powerBitToggles) powerPressed else power,
        mode = mode,
        temperature = temperature,
        fan = fan,
        swingVertical = swingVertical,
        swingHorizontal = swingHorizontal,
        profile = profile,
        ion = nanoe,
        clock = now.minuteOfDay,
        onTimer = effectiveOn(),
        offTimer = effectiveOff(now),
    )
}

val LocalDateTime.minuteOfDay: Int get() = hour * 60 + minute

object Timers {
    const val STEP = 10
    const val MIN_COUNTDOWN = 10
    const val MAX_COUNTDOWN = 23 * 60 + 50

    /** now + minutes, rounded to the nearest 10-minute mark unless [exact]. */
    fun target(now: LocalDateTime, minutes: Int, exact: Boolean): LocalDateTime {
        val raw = now.withSecond(0).withNano(0)
            .plusMinutes(minutes.coerceIn(MIN_COUNTDOWN, MAX_COUNTDOWN).toLong())
        if (exact) return raw
        val past = raw.minute % STEP
        return raw.plusMinutes((if (past >= STEP / 2) STEP - past else -past).toLong())
    }

    /** Puts a time picked by the user on the 10-minute grid, wrapping at midnight. */
    fun snap(minuteOfDay: Int, exact: Boolean): Int =
        if (exact) minuteOfDay else (minuteOfDay + STEP / 2) / STEP * STEP % (24 * 60)

    /** The latest moment not after [now] at which the clock showed [minuteOfDay]. */
    fun lastOccurrence(now: LocalDateTime, minuteOfDay: Int): LocalDateTime {
        val today = now.toLocalDate().atStartOfDay().plusMinutes(minuteOfDay.toLong())
        return if (today.isAfter(now)) today.minusDays(1) else today
    }

    /** Minutes left, rounded up, so a countdown never shows 0 while it is still running. */
    fun minutesLeft(now: LocalDateTime, end: LocalDateTime): Int =
        ((Duration.between(now, end).seconds + 59) / 60).toInt().coerceAtLeast(0)

    fun formatTime(minuteOfDay: Int): String =
        "%02d:%02d".format(java.util.Locale.ROOT, minuteOfDay / 60, minuteOfDay % 60)

    fun formatDuration(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "${m}m"
            m == 0 -> "${h}h"
            else -> "${h}h ${m}m"
        }
    }
}
