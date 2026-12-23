package com.panasonicremote

/*
 * Panasonic A/C infrared encoder. Pure Kotlin: no Android imports, fully unit-testable.
 *
 * The 27-byte state layout is ported from IRremoteESP8266 (src/ir_Panasonic.cpp / .h, LGPL-2.1).
 * Features that library does not implement come from captures of real remotes, cited where used:
 *   [PR649]    https://github.com/crankyoldgit/IRremoteESP8266/pull/649    (CS-Z9RKR)
 *   [Issue540] https://github.com/crankyoldgit/IRremoteESP8266/issues/540  (MKE series)
 *   [Issue544] https://github.com/crankyoldgit/IRremoteESP8266/issues/544  (CKP, timers)
 */

/**
 * Remote families. They share one layout but differ in a few signature bytes.
 *
 * RKR is included because it is the only family whose documentation covers a unit with
 * nanoe-G, ECONAVI and Mild Dry together.
 */
enum class ProtocolVariant(val hasHorizontalSwing: Boolean) {
    DKE(true),
    JKE(false),
    NKE(false),
    CKP(false),
    RKR(true);

    /** CKP units treat the power bit as "toggle", not as an absolute on/off. */
    val powerBitToggles: Boolean get() = this == CKP

    /** Only DKE carries the ion/nanoe flag in the state; other families use a toggle frame. */
    val hasIonStateBit: Boolean get() = this == DKE
}

enum class AcMode(internal val code: Int) {
    AUTO(0),
    COOL(3),
    DRY(2),

    /** COOL plus a different byte 15, see [PanasonicIrEncoder.encodeState]. */
    MILD_DRY(3),
}

/** The high nibble of byte 16. */
enum class FanSpeed(internal val code: Int) {
    AUTO(0xA), F1(3), F2(4), F3(5), F4(6), F5(7)
}

/** The low nibble of byte 16. */
enum class SwingVertical(internal val code: Int) {
    AUTO(0xF), HIGHEST(1), HIGH(2), MIDDLE(3), LOW(4), LOWEST(5)
}

/** The low nibble of byte 17. */
enum class SwingHorizontal(internal val code: Int) {
    AUTO(0xD), FULL_LEFT(0x9), LEFT(0xA), MIDDLE(0x6), RIGHT(0xB), FULL_RIGHT(0xC)
}

enum class Profile { NORMAL, POWERFUL, QUIET }

/** Everything carried by one full state frame. Times are minutes since midnight; null = not set. */
data class AcCommand(
    val variant: ProtocolVariant,
    /** Raw power bit. On CKP `true` means "toggle". */
    val powerBit: Boolean,
    val mode: AcMode = AcMode.COOL,
    val temperature: Int = 25,
    val fan: FanSpeed = FanSpeed.AUTO,
    val swingVertical: SwingVertical = SwingVertical.AUTO,
    val swingHorizontal: SwingHorizontal = SwingHorizontal.AUTO,
    val profile: Profile = Profile.NORMAL,
    val ion: Boolean = false,
    val clock: Int? = null,
    val onTimer: Int? = null,
    val offTimer: Int? = null,
)

object PanasonicIrEncoder {
    const val STATE_LENGTH = 27
    const val SHORT_LENGTH = 16
    const val SECTION1_LENGTH = 8
    const val MIN_TEMP = 16
    const val MAX_TEMP = 30
    const val MINUTES_PER_DAY = 24 * 60

    // Pulse timings in microseconds.
    const val HEADER_MARK = 3456
    const val HEADER_SPACE = 1728
    const val BIT_MARK = 432
    const val ONE_SPACE = 1296
    const val ZERO_SPACE = 432
    const val SECTION_GAP = 10_000
    const val MAX_STRETCH = 150

    /** Value the remotes send in an 11-bit time field that is not in use. */
    private const val TIME_UNSET = 0x600
    private const val CHECKSUM_INIT = 0xF4

    private val SECTION1 = intArrayOf(0x02, 0x20, 0xE0, 0x04, 0x00, 0x00, 0x00, 0x06)

    // Short frames captured from a real remote [Issue540].
    val AUTO_COMFORT_ON: ByteArray get() = encodeShort(0x69, 0xF2)
    val AUTO_COMFORT_OFF: ByteArray get() = encodeShort(0x52, 0x33)

    /** "Patrol / e-ion" button. The unit toggles; the frame says nothing about on or off. */
    val ION_TOGGLE: ByteArray get() = encodeShort(0x66, 0x33)

    /** Builds the 27-byte state: 8 fixed bytes, 18 state bytes, checksum. */
    fun encodeState(command: AcCommand): ByteArray = with(command) {
        listOfNotNull(clock, onTimer, offTimer).forEach {
            require(it in 0 until MINUTES_PER_DAY) { "Time out of range: $it" }
        }
        val s = IntArray(STATE_LENGTH)
        SECTION1.copyInto(s)
        s[8] = 0x02
        s[9] = 0x20
        s[10] = 0xE0
        s[11] = 0x04

        s[13] = (mode.code shl 4) or
            // Undocumented and left clear by IRremoteESP8266 except on RKR, but set in nearly every
            // capture of a real remote, including DKE and all those with timers [Issue544].
            0x08 or
            (if (offTimer != null) 0x04 else 0) or
            (if (onTimer != null) 0x02 else 0) or
            (if (powerBit) 0x01 else 0)
        s[14] = temperature.coerceIn(MIN_TEMP, MAX_TEMP) shl 1
        // Mild Dry is COOL with byte 15 changed from 0x80 to 0x7F [PR649].
        s[15] = if (mode == AcMode.MILD_DRY) 0x7F else 0x80
        s[16] = (fan.code shl 4) or swingVertical.code
        s[17] = when (variant) {
            ProtocolVariant.DKE, ProtocolVariant.RKR -> swingHorizontal.code
            ProtocolVariant.NKE -> SwingHorizontal.MIDDLE.code
            ProtocolVariant.JKE, ProtocolVariant.CKP -> 0x00
        }

        // Two 11-bit times packed into bytes 18-20. Bits 19.3 and 20.7 are always set.
        // With one timer active, real remotes send 0 for the other one, not "unset" [Issue544].
        val unused = if (onTimer == null && offTimer == null) TIME_UNSET else 0
        val on = onTimer ?: unused
        val off = offTimer ?: unused
        s[18] = on and 0xFF
        s[19] = ((off and 0x0F) shl 4) or 0x08 or (on shr 8)
        s[20] = 0x80 or (off shr 4)

        val swapped = variant == ProtocolVariant.CKP || variant == ProtocolVariant.RKR
        s[21] = (if (variant == ProtocolVariant.CKP) 0x10 else 0) or when (profile) {
            Profile.NORMAL -> 0
            Profile.POWERFUL -> if (swapped) 0x01 else 0x20
            Profile.QUIET -> if (swapped) 0x20 else 0x01
        }
        s[22] = if (ion && variant.hasIonStateBit) 0x01 else 0x00
        s[23] = when (variant) {
            ProtocolVariant.DKE, ProtocolVariant.CKP -> 0x01
            ProtocolVariant.JKE, ProtocolVariant.NKE -> 0x81
            // The real remote switches from 0x89 to 0x80 while any timer is set [PR649].
            ProtocolVariant.RKR -> if (onTimer != null || offTimer != null) 0x80 else 0x89
        }

        val time = clock ?: if (variant == ProtocolVariant.DKE) TIME_UNSET else 0
        s[24] = time and 0xFF
        s[25] = time shr 8

        s[26] = checksum(s, STATE_LENGTH - 1)
        s.toByteArray()
    }

    /**
     * Builds a 16-byte special-function frame. Only two bytes identify the function; the rest is
     * fixed, so a code read off another remote can be entered as just those two bytes.
     */
    fun encodeShort(code1: Int, code2: Int): ByteArray {
        require(code1 in 0..0xFF && code2 in 0..0xFF)
        val s = IntArray(SHORT_LENGTH)
        SECTION1.copyInto(s)
        intArrayOf(0x02, 0x20, 0xE0, 0x04, 0x80, code1, code2).copyInto(s, SECTION1_LENGTH)
        s[SHORT_LENGTH - 1] = checksum(s, SHORT_LENGTH - 1)
        return s.toByteArray()
    }

    /** True if the last byte is the correct checksum of the bytes before it. */
    fun isChecksumValid(frame: ByteArray): Boolean {
        if (frame.size < 2) return false
        val s = IntArray(frame.size) { frame[it].toInt() and 0xFF }
        return checksum(s, s.size - 1) == s.last()
    }

    /**
     * Converts a frame to alternating mark/space durations in microseconds, starting and ending
     * with a mark, as [android.hardware.ConsumerIrManager.transmit] expects.
     *
     * [stretch] lengthens every mark by that many microseconds and shortens the following space by
     * the same amount, so the overall rhythm is unchanged. Receivers see weak marks as shorter than
     * they are, which this can compensate for at a distance.
     */
    fun toPulses(frame: ByteArray, stretch: Int = 0): IntArray {
        require(stretch in 0..MAX_STRETCH) { "Stretch out of range: $stretch" }
        require(frame.size > SECTION1_LENGTH) { "Frame too short: ${frame.size}" }
        // Per section: header (2) + bits (16 per byte) + stop mark (1); one gap in between.
        val pulses = IntArray(frame.size * 16 + 2 * 3 + 1)
        var i = 0
        fun section(from: Int, to: Int) {
            pulses[i++] = HEADER_MARK
            pulses[i++] = HEADER_SPACE
            for (index in from until to) {
                val value = frame[index].toInt()
                for (bit in 0 until 8) { // least significant bit first
                    pulses[i++] = BIT_MARK
                    pulses[i++] = if ((value shr bit) and 1 == 1) ONE_SPACE else ZERO_SPACE
                }
            }
            pulses[i++] = BIT_MARK
        }
        section(0, SECTION1_LENGTH)
        pulses[i++] = SECTION_GAP
        section(SECTION1_LENGTH, frame.size)
        for (n in pulses.indices) pulses[n] += if (n % 2 == 0) stretch else -stretch
        return pulses
    }

    private fun checksum(bytes: IntArray, count: Int): Int {
        var sum = CHECKSUM_INIT
        for (i in 0 until count) sum += bytes[i]
        return sum and 0xFF
    }

    private fun IntArray.toByteArray() = ByteArray(size) { this[it].toByte() }
}
