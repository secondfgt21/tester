package com.ephs.overlay

import com.ephs.overlay.bridge.EphsBridgeProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class EphsBridgeProtocolTest {

    @Test
    fun parseVerifiedSpeed_rejectsUnsetNonFiniteAndSubNormalValues() {
        assertNull(EphsBridgeProtocol.parseVerifiedSpeed(EphsBridgeProtocol.UNSET_SPEED))
        assertNull(EphsBridgeProtocol.parseVerifiedSpeed(0.0f))
        assertNull(EphsBridgeProtocol.parseVerifiedSpeed(0.5f))
        assertNull(EphsBridgeProtocol.parseVerifiedSpeed(Float.NaN))
        assertNull(EphsBridgeProtocol.parseVerifiedSpeed(Float.POSITIVE_INFINITY))
        assertNull(EphsBridgeProtocol.parseVerifiedSpeed(Float.NEGATIVE_INFINITY))
    }

    @Test
    fun parseVerifiedSpeed_acceptsValidMultipliers() {
        assertEquals(1.0f, EphsBridgeProtocol.parseVerifiedSpeed(1.0f))
        assertEquals(2.0f, EphsBridgeProtocol.parseVerifiedSpeed(2.0f))
        assertEquals(4.0f, EphsBridgeProtocol.parseVerifiedSpeed(4.0f))
        assertEquals(6.5f, EphsBridgeProtocol.parseVerifiedSpeed(6.5f))
    }

    @Test
    fun decodeNullPayloads_failClosed() {
        val handshake = EphsBridgeProtocol.decodeHandshake(null)
        assertFalse(handshake.ok)
        assertFalse(handshake.supportsOneHitDamage)
        assertFalse(handshake.supportsGameSpeed)
        assertNull(handshake.maxStableSpeedMultiplier)

        val op = EphsBridgeProtocol.decodeOperationResult(null)
        assertFalse(op.ok)
        assertNull(op.currentOneHitEnabled)
        assertNull(op.currentSpeedMultiplier)
    }
}
