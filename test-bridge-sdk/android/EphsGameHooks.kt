package com.oopsie.croco.ephsbridge

import java.util.concurrent.atomic.AtomicReference

/**
 * Implement this interface inside an authorized offline/test build of Oopsie Croco
 * and register it with [EphsGameHooksRegistry.register].
 */
interface EphsGameHooks {
    val buildTag: String
    val supportsOneHitDamage: Boolean
    val supportsGameSpeed: Boolean

    /**
     * Highest speed multiplier verified as stable on this build, or null if not verified.
     * Never hardcode an untested value.
     */
    fun getVerifiedMaxStableSpeed(): Float?

    fun isOneHitDamageEnabled(): Boolean
    fun getCurrentGameSpeed(): Float

    /** Returns the confirmed One Hit Damage state after applying. */
    fun setOneHitDamage(enabled: Boolean): Boolean

    /** Applies requested multiplier and returns the actual confirmed multiplier. */
    fun setGameSpeed(multiplier: Float): Float

    /** Restores 1.0x normal speed and returns the confirmed multiplier (1.0f). */
    fun resetGameSpeed(): Float
}

object EphsGameHooksRegistry {
    private val activeHooks = AtomicReference<EphsGameHooks?>(null)

    fun register(hooks: EphsGameHooks) {
        activeHooks.set(hooks)
    }

    fun unregister(hooks: EphsGameHooks) {
        activeHooks.compareAndSet(hooks, null)
    }

    fun current(): EphsGameHooks? = activeHooks.get()
}
