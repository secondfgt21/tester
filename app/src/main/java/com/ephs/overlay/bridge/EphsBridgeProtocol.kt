package com.ephs.overlay.bridge

import android.os.Bundle

/**
 * Wire contract for authorized cross-process Messenger IPC between EPHS Mod Menu
 * and an authorized offline/test build of Oopsie Croco.
 */
object EphsBridgeProtocol {
    const val PROTOCOL_VERSION = 1

    // Client -> Game requests
    const val MSG_HELLO = 1
    const val MSG_SET_ONE_HIT_DAMAGE = 2
    const val MSG_SET_GAME_SPEED = 3
    const val MSG_RESET_GAME_SPEED = 4
    const val MSG_QUERY_STATE = 5
    const val MSG_TEST_ONE_HIT_DAMAGE = 6

    // Game -> Client responses
    const val MSG_HELLO_ACK = 101
    const val MSG_OPERATION_RESULT = 102

    // Bundle keys
    const val KEY_REQUEST_ID = "request_id"
    const val KEY_PROTOCOL_VERSION = "protocol_version"
    const val KEY_OK = "ok"
    const val KEY_MESSAGE = "message"
    const val KEY_BUILD_TAG = "build_tag"
    const val KEY_SUPPORTS_ONE_HIT = "supports_one_hit"
    const val KEY_SUPPORTS_GAME_SPEED = "supports_game_speed"
    const val KEY_MAX_STABLE_SPEED = "max_stable_speed"
    const val KEY_ENABLED = "enabled"
    const val KEY_DAMAGE_MODE = "damage_mode"
    const val KEY_DAMAGE_VALUE = "damage_value"
    const val KEY_TARGET_SCOPE = "target_scope"
    const val KEY_SPEED_MULTIPLIER = "speed_multiplier"
    const val KEY_CURRENT_ONE_HIT = "current_one_hit"
    const val KEY_CURRENT_SPEED = "current_speed"

    const val UNSET_SPEED = -1.0f

    data class HandshakePayload(
        val ok: Boolean,
        val protocolVersion: Int,
        val supportsOneHitDamage: Boolean,
        val supportsGameSpeed: Boolean,
        val maxStableSpeedMultiplier: Float?,
        val currentOneHitEnabled: Boolean,
        val currentSpeedMultiplier: Float?,
        val buildTag: String?,
        val message: String
    )

    data class OperationPayload(
        val ok: Boolean,
        val currentOneHitEnabled: Boolean?,
        val currentSpeedMultiplier: Float?,
        val maxStableSpeedMultiplier: Float?,
        val message: String
    )

    fun parseVerifiedSpeed(raw: Float): Float? {
        return if (raw.isFinite() && raw >= 1.0f) raw else null
    }

    fun decodeHandshake(bundle: Bundle?): HandshakePayload {
        if (bundle == null) {
            return HandshakePayload(
                ok = false,
                protocolVersion = 0,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                maxStableSpeedMultiplier = null,
                currentOneHitEnabled = false,
                currentSpeedMultiplier = null,
                buildTag = null,
                message = "Empty handshake payload"
            )
        }
        val ok = bundle.getBoolean(KEY_OK, false)
        val version = bundle.getInt(KEY_PROTOCOL_VERSION, 0)
        val maxSpeed = parseVerifiedSpeed(bundle.getFloat(KEY_MAX_STABLE_SPEED, UNSET_SPEED))
        val curSpeed = parseVerifiedSpeed(bundle.getFloat(KEY_CURRENT_SPEED, UNSET_SPEED))
        return HandshakePayload(
            ok = ok && version == PROTOCOL_VERSION,
            protocolVersion = version,
            supportsOneHitDamage = bundle.getBoolean(KEY_SUPPORTS_ONE_HIT, false),
            supportsGameSpeed = bundle.getBoolean(KEY_SUPPORTS_GAME_SPEED, false),
            maxStableSpeedMultiplier = maxSpeed,
            currentOneHitEnabled = bundle.getBoolean(KEY_CURRENT_ONE_HIT, false),
            currentSpeedMultiplier = curSpeed,
            buildTag = bundle.getString(KEY_BUILD_TAG)?.ifBlank { null },
            message = bundle.getString(KEY_MESSAGE).orEmpty().ifBlank {
                if (version != PROTOCOL_VERSION) {
                    "Protocol version mismatch (remote=$version, expected=$PROTOCOL_VERSION)"
                } else {
                    "Handshake complete"
                }
            }
        )
    }

    fun decodeOperationResult(bundle: Bundle?): OperationPayload {
        if (bundle == null) {
            return OperationPayload(
                ok = false,
                currentOneHitEnabled = null,
                currentSpeedMultiplier = null,
                maxStableSpeedMultiplier = null,
                message = "Empty operation response"
            )
        }
        val ok = bundle.getBoolean(KEY_OK, false)
        val oneHit = if (bundle.containsKey(KEY_CURRENT_ONE_HIT)) {
            bundle.getBoolean(KEY_CURRENT_ONE_HIT, false)
        } else {
            null
        }
        val speed = if (bundle.containsKey(KEY_CURRENT_SPEED)) {
            parseVerifiedSpeed(bundle.getFloat(KEY_CURRENT_SPEED, UNSET_SPEED))
        } else {
            null
        }
        val maxSpeed = if (bundle.containsKey(KEY_MAX_STABLE_SPEED)) {
            parseVerifiedSpeed(bundle.getFloat(KEY_MAX_STABLE_SPEED, UNSET_SPEED))
        } else {
            null
        }
        return OperationPayload(
            ok = ok,
            currentOneHitEnabled = oneHit,
            currentSpeedMultiplier = speed,
            maxStableSpeedMultiplier = maxSpeed,
            message = bundle.getString(KEY_MESSAGE).orEmpty().ifBlank {
                if (ok) "Applied" else "Operation rejected by target"
            }
        )
    }
}
