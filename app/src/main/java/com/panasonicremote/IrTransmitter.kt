package com.panasonicremote

import android.content.Context
import android.hardware.ConsumerIrManager

sealed interface IrResult {
    data object Sent : IrResult
    data object NoEmitter : IrResult
    data class Failed(val reason: String) : IrResult
}

/** Thin wrapper around [ConsumerIrManager]. */
class IrTransmitter(context: Context) {
    private val manager = context.getSystemService(ConsumerIrManager::class.java)

    val hasEmitter: Boolean get() = manager?.hasIrEmitter() == true

    /**
     * Whether the hardware lists [hz] as supported, or null if it does not say. Informational only:
     * some drivers list a few fixed frequencies yet transmit on others, so sending is still tried.
     */
    fun listsCarrier(hz: Int): Boolean? {
        if (!hasEmitter) return null
        val ranges = runCatching { manager?.carrierFrequencies }.getOrNull()
        if (ranges.isNullOrEmpty()) return null
        return ranges.any { hz in it.minFrequency..it.maxFrequency }
    }

    /** Sends one frame. Blocks for the length of the burst (about 0.25 s): call off the main thread. */
    fun transmit(carrierHz: Int, frame: ByteArray, stretch: Int): IrResult {
        val ir = manager?.takeIf { hasEmitter } ?: return IrResult.NoEmitter
        return try {
            ir.transmit(carrierHz, PanasonicIrEncoder.toPulses(frame, stretch))
            IrResult.Sent
        } catch (e: RuntimeException) {
            // Unsupported carrier, missing permission, or an error from the vendor's IR driver.
            IrResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }
}
