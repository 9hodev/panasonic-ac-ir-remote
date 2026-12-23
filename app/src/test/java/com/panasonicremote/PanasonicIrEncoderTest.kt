package com.panasonicremote

import com.panasonicremote.PanasonicIrEncoder.encodeShort
import com.panasonicremote.PanasonicIrEncoder.encodeState
import com.panasonicremote.PanasonicIrEncoder.isChecksumValid
import com.panasonicremote.PanasonicIrEncoder.toPulses
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PanasonicIrEncoderTest {
    private fun ByteArray.hex() = joinToString(" ") { "%02X".format(it) }
    private fun bytes(hex: String) = hex.split(" ").map { it.toInt(16).toByte() }.toByteArray()
    private fun ByteArray.at(i: Int) = this[i].toInt() and 0xFF
    private fun dke(power: Boolean = true) = AcCommand(ProtocolVariant.DKE, power)

    // --- Frame layout, compared with captures of real remotes ---

    @Test fun `RKR frame matches the captured cool 27C all auto frame`() {
        // Issue 540 row 1. Only the signature byte 23 differs (MKE 0x81, RKR 0x89).
        val captured = "02 20 E0 04 00 00 00 06 02 20 E0 04 00 39 36 80 AF 0D 00 0E E0 00 00 81 00 00 20"
        val expected = captured.replace("00 00 81 00 00 20", "00 00 89 00 00 28")
        assertEquals(expected, encodeState(AcCommand(ProtocolVariant.RKR, true, temperature = 27)).hex())
    }

    @Test fun `CKP frame matches the issue 544 remote capture with both timers`() {
        // 23C, clock 18:16, on 16:10, off 06:30. Captured in HEAT, which this app does not offer,
        // so byte 13 is compared without its mode nibble.
        val captured = bytes("02 20 E0 04 00 00 00 06 02 20 E0 04 00 4E 2E 80 AF 00 CA 6B 98 10 00 01 48 04 DB")
        assertTrue(isChecksumValid(captured))
        val ours = encodeState(
            AcCommand(ProtocolVariant.CKP, false, temperature = 23,
                clock = 18 * 60 + 16, onTimer = 16 * 60 + 10, offTimer = 6 * 60 + 30),
        )
        assertEquals(captured.at(13) and 0x0F, ours.at(13) and 0x0F)
        for (i in 0 until 26) if (i != 13) assertEquals("byte $i", captured.at(i), ours.at(i))
    }

    @Test fun `off timer alone matches the issue 544 remote capture`() {
        // 23C, clock 18:13, off 00:00, on timer not active. HEAT again.
        val captured = bytes("02 20 E0 04 00 00 00 06 02 20 E0 04 00 4C 2E 80 AF 00 00 08 80 10 00 01 45 04 91")
        assertTrue(isChecksumValid(captured))
        val ours = encodeState(AcCommand(ProtocolVariant.CKP, false, temperature = 23,
            clock = 18 * 60 + 13, offTimer = 0))
        assertEquals(captured.at(13) and 0x0F, ours.at(13) and 0x0F)
        for (i in 0 until 26) if (i != 13) assertEquals("byte $i", captured.at(i), ours.at(i))
    }

    @Test fun `every frame is 27 bytes with the fixed first section and a valid checksum`() {
        for (variant in ProtocolVariant.entries) for (mode in AcMode.entries)
            for (temp in 16..30) for (fan in FanSpeed.entries) for (profile in Profile.entries) {
                val f = encodeState(AcCommand(variant, true, mode, temp, fan, profile = profile,
                    clock = 1439, onTimer = 1430, offTimer = 0))
                assertEquals(27, f.size)
                assertEquals("02 20 E0 04 00 00 00 06", f.copyOf(8).hex())
                assertEquals("02 20 E0 04 00", f.copyOfRange(8, 13).hex())
                assertTrue(isChecksumValid(f))
            }
    }

    // --- Checksum ---

    @Test fun `checksum agrees with real frames and rejects corruption`() {
        val real = bytes("02 20 E0 04 00 00 00 06 02 20 E0 04 00 30 32 80 AF 00 00 06 60 00 00 80 00 06 83")
        assertTrue(isChecksumValid(real))
        for (i in real.indices) {
            val bad = real.clone().also { it[i] = (it[i] + 1).toByte() }
            assertFalse("corrupt byte $i", isChecksumValid(bad))
        }
    }

    @Test fun `checksum equals the plain sum of the second section`() {
        // The first section plus the 0xF4 seed is 0 mod 256, so both descriptions must agree.
        val f = encodeState(dke().copy(clock = 754, offTimer = 820))
        assertEquals((8..25).sumOf { f.at(it) } and 0xFF, f.at(26))
    }

    // --- Clock and timers ---

    private fun clockOf(f: ByteArray) = ((f.at(25) and 7) shl 8) or f.at(24)
    private fun onOf(f: ByteArray) = ((f.at(19) and 7) shl 8) or f.at(18)
    private fun offOf(f: ByteArray) = ((f.at(20) and 0x7F) shl 4) or (f.at(19) shr 4)

    @Test fun `every minute of the day survives a round trip in all three fields`() {
        for (variant in ProtocolVariant.entries) for (m in 0 until 1440) {
            val f = encodeState(AcCommand(variant, true, clock = m,
                onTimer = (m + 481) % 1440, offTimer = (m + 30) % 1440))
            assertEquals(m, clockOf(f))
            assertEquals((m + 481) % 1440, onOf(f))
            assertEquals((m + 30) % 1440, offOf(f))
            assertTrue(isChecksumValid(f))
        }
    }

    @Test fun `off timer alone sets only the off flag`() {
        val f = encodeState(dke().copy(clock = 280, offTimer = 310))
        assertEquals(0x05, f.at(13) and 0x07)
        assertEquals(310, offOf(f))
        assertEquals(0, onOf(f))
    }

    @Test fun `no timers clears both flags and marks both fields unset`() {
        val f = encodeState(dke().copy(clock = 280))
        assertEquals(0x01, f.at(13) and 0x07)
        assertEquals("00 0E E0", f.copyOfRange(18, 21).hex())
    }

    @Test fun `out of range times are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { encodeState(dke().copy(offTimer = 1440)) }
        assertThrows(IllegalArgumentException::class.java) { encodeState(dke().copy(clock = -1)) }
    }

    // --- Fields ---

    @Test fun `mode power and temperature`() {
        fun b13(mode: AcMode, power: Boolean) = encodeState(dke(power).copy(mode = mode)).at(13)
        assertEquals(0x09, b13(AcMode.AUTO, true))
        assertEquals(0x38, b13(AcMode.COOL, false))
        assertEquals(0x29, b13(AcMode.DRY, true))
        assertEquals(0x20, encodeState(dke().copy(temperature = 5)).at(14))
        assertEquals(0x3C, encodeState(dke().copy(temperature = 99)).at(14))
    }

    @Test fun `mild dry is cool with byte 15 changed`() {
        val cool = encodeState(dke())
        val mild = encodeState(dke().copy(mode = AcMode.MILD_DRY))
        assertEquals(cool.at(13), mild.at(13))
        assertEquals(0x80, cool.at(15))
        assertEquals(0x7F, mild.at(15))
    }

    @Test fun `fan and swing match captured bytes`() {
        fun f(fan: FanSpeed, v: SwingVertical) =
            encodeState(dke().copy(fan = fan, swingVertical = v)).at(16)
        assertEquals(0x3F, f(FanSpeed.F1, SwingVertical.AUTO))
        assertEquals(0x5F, f(FanSpeed.F3, SwingVertical.AUTO))
        assertEquals(0x7F, f(FanSpeed.F5, SwingVertical.AUTO))
        assertEquals(0xA1, f(FanSpeed.AUTO, SwingVertical.HIGHEST))
        assertEquals(0xA5, f(FanSpeed.AUTO, SwingVertical.LOWEST))
        fun h(v: ProtocolVariant) = encodeState(
            AcCommand(v, true, swingHorizontal = SwingHorizontal.FULL_LEFT)).at(17)
        assertEquals(0x09, h(ProtocolVariant.DKE))
        assertEquals(0x09, h(ProtocolVariant.RKR))
        assertEquals(0x06, h(ProtocolVariant.NKE))
        assertEquals(0x00, h(ProtocolVariant.JKE))
        assertEquals(0x00, h(ProtocolVariant.CKP))
    }

    @Test fun `powerful and quiet bits are swapped on CKP and RKR`() {
        fun p(v: ProtocolVariant, p: Profile) = encodeState(AcCommand(v, true, profile = p)).at(21)
        assertEquals(0x20, p(ProtocolVariant.DKE, Profile.POWERFUL))
        assertEquals(0x01, p(ProtocolVariant.DKE, Profile.QUIET))
        assertEquals(0x11, p(ProtocolVariant.CKP, Profile.POWERFUL))
        assertEquals(0x30, p(ProtocolVariant.CKP, Profile.QUIET))
        assertEquals(0x01, p(ProtocolVariant.RKR, Profile.POWERFUL))
    }

    @Test fun `variant signature bytes`() {
        fun b23(v: ProtocolVariant) = encodeState(AcCommand(v, true)).at(23)
        assertEquals(0x01, b23(ProtocolVariant.DKE))
        assertEquals(0x81, b23(ProtocolVariant.JKE))
        assertEquals(0x81, b23(ProtocolVariant.NKE))
        assertEquals(0x01, b23(ProtocolVariant.CKP))
        assertEquals(0x89, b23(ProtocolVariant.RKR))
        assertEquals(0x80, encodeState(AcCommand(ProtocolVariant.RKR, true, offTimer = 60)).at(23))
    }

    @Test fun `ion bit exists only on DKE`() {
        for (v in ProtocolVariant.entries) {
            val expected = if (v == ProtocolVariant.DKE) 1 else 0
            assertEquals(expected, encodeState(AcCommand(v, true, ion = true)).at(22))
        }
    }

    // --- Short frames ---

    @Test fun `short frames match captures`() {
        val head = "02 20 E0 04 00 00 00 06 02 20 E0 04 80 "
        assertEquals(head + "69 F2 E1", PanasonicIrEncoder.AUTO_COMFORT_ON.hex())
        assertEquals(head + "52 33 0B", PanasonicIrEncoder.AUTO_COMFORT_OFF.hex())
        assertEquals(head + "66 33 1F", PanasonicIrEncoder.ION_TOGGLE.hex())
        assertEquals(head + "9B 32 53", encodeShort(0x9B, 0x32).hex())
    }

    // --- Pulses ---

    @Test fun `pulse train decodes back to the same bytes`() {
        val frame = encodeState(dke().copy(clock = 1234, offTimer = 90))
        val p = toPulses(frame)
        assertEquals(439, p.size) // same length as the raw captures; odd, so it ends on a mark
        assertArrayEquals(intArrayOf(3456, 1728, 432, 432, 432, 1296), p.copyOf(6)) // 0x02, LSB first
        assertArrayEquals(intArrayOf(432, 10_000, 3456, 1728), p.copyOfRange(130, 134))
        assertEquals(432, p.last())
        val spaces = (3 until 131 step 2) + (135 until 439 step 2)
        val decoded = spaces.map { if (p[it] == 1296) 1 else 0 }.chunked(8)
            .map { bits -> bits.foldIndexed(0) { i, acc, b -> acc or (b shl i) }.toByte() }
        assertArrayEquals(frame, decoded.toByteArray())
        assertTrue("Android rejects patterns of 2 s or more", p.sum() < 2_000_000)
    }

    @Test fun `stretching lengthens marks without changing the rhythm`() {
        val frame = encodeState(dke())
        val normal = toPulses(frame)
        val long = toPulses(frame, stretch = 100)
        for (i in normal.indices) assertEquals(normal[i] + if (i % 2 == 0) 100 else -100, long[i])
        assertEquals(normal.sum() + 100, long.sum()) // one more mark than spaces
        assertTrue(toPulses(frame, PanasonicIrEncoder.MAX_STRETCH).all { it > 0 })
    }

    @Test fun `short frame pulse length matches the capture`() {
        assertEquals(263, toPulses(PanasonicIrEncoder.ION_TOGGLE).size)
    }
}
