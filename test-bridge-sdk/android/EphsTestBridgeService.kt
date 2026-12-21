package com.oopsie.croco.ephsbridge

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger

/**
 * Drop-in Android Messenger IPC service for authorized offline/test builds of Oopsie Croco.
 * Speaks EPHS Bridge Protocol v1 with com.ephs.overlay.bridge.IpcTargetBridge.
 *
 * Only include in authorized debug/offline builds — never ship exported in online retail builds.
 */
class EphsTestBridgeService : Service() {

    companion object {
        const val PROTOCOL_VERSION = 1

        private const val MSG_HELLO = 1
        private const val MSG_SET_ONE_HIT_DAMAGE = 2
        private const val MSG_SET_GAME_SPEED = 3
        private const val MSG_RESET_GAME_SPEED = 4
        private const val MSG_QUERY_STATE = 5

        private const val MSG_HELLO_ACK = 101
        private const val MSG_OPERATION_RESULT = 102

        private const val KEY_REQUEST_ID = "request_id"
        private const val KEY_PROTOCOL_VERSION = "protocol_version"
        private const val KEY_OK = "ok"
        private const val KEY_MESSAGE = "message"
        private const val KEY_BUILD_TAG = "build_tag"
        private const val KEY_SUPPORTS_ONE_HIT = "supports_one_hit"
        private const val KEY_SUPPORTS_GAME_SPEED = "supports_game_speed"
        private const val KEY_MAX_STABLE_SPEED = "max_stable_speed"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_SPEED_MULTIPLIER = "speed_multiplier"
        private const val KEY_CURRENT_ONE_HIT = "current_one_hit"
        private const val KEY_CURRENT_SPEED = "current_speed"

        private const val UNSET_SPEED = -1.0f
    }

    private val incomingHandler = Handler(Looper.getMainLooper()) { msg ->
        handleIncomingMessage(msg)
        true
    }

    private val serviceMessenger = Messenger(incomingHandler)

    override fun onBind(intent: Intent?): IBinder = serviceMessenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        restoreSafeDefaults()
        return false
    }

    override fun onDestroy() {
        restoreSafeDefaults()
        super.onDestroy()
    }

    private fun handleIncomingMessage(msg: Message) {
        val replyTo = msg.replyTo ?: return
        val reqData = msg.data ?: Bundle.EMPTY
        val reqId = reqData.getInt(KEY_REQUEST_ID, -1)
        val hooks = EphsGameHooksRegistry.current()

        when (msg.what) {
            MSG_HELLO, MSG_QUERY_STATE -> {
                val clientVersion = reqData.getInt(KEY_PROTOCOL_VERSION, PROTOCOL_VERSION)
                if (msg.what == MSG_HELLO && clientVersion != PROTOCOL_VERSION) {
                    sendReply(replyTo, MSG_HELLO_ACK, reqId) {
                        putBoolean(KEY_OK, false)
                        putInt(KEY_PROTOCOL_VERSION, PROTOCOL_VERSION)
                        putString(KEY_MESSAGE, "Unsupported client protocol $clientVersion")
                    }
                    return
                }
                if (hooks == null) {
                    sendReply(replyTo, MSG_HELLO_ACK, reqId) {
                        putBoolean(KEY_OK, true)
                        putInt(KEY_PROTOCOL_VERSION, PROTOCOL_VERSION)
                        putBoolean(KEY_SUPPORTS_ONE_HIT, false)
                        putBoolean(KEY_SUPPORTS_GAME_SPEED, false)
                        putFloat(KEY_MAX_STABLE_SPEED, UNSET_SPEED)
                        putBoolean(KEY_CURRENT_ONE_HIT, false)
                        putFloat(KEY_CURRENT_SPEED, 1.0f)
                        putString(KEY_BUILD_TAG, "uninitialized-game-hooks")
                        putString(KEY_MESSAGE, "Service bound, waiting for game hooks registration")
                    }
                    return
                }
                val maxSpeed = hooks.getVerifiedMaxStableSpeed()
                    ?.takeIf { it.isFinite() && it >= 1.0f } ?: UNSET_SPEED
                sendReply(replyTo, MSG_HELLO_ACK, reqId) {
                    putBoolean(KEY_OK, true)
                    putInt(KEY_PROTOCOL_VERSION, PROTOCOL_VERSION)
                    putBoolean(KEY_SUPPORTS_ONE_HIT, hooks.supportsOneHitDamage)
                    putBoolean(KEY_SUPPORTS_GAME_SPEED, hooks.supportsGameSpeed)
                    putFloat(KEY_MAX_STABLE_SPEED, maxSpeed)
                    putBoolean(KEY_CURRENT_ONE_HIT, hooks.isOneHitDamageEnabled())
                    putFloat(KEY_CURRENT_SPEED, hooks.getCurrentGameSpeed())
                    putString(KEY_BUILD_TAG, hooks.buildTag)
                    putString(KEY_MESSAGE, "Authorized offline/test hooks active")
                }
            }

            MSG_SET_ONE_HIT_DAMAGE -> {
                if (hooks == null || !hooks.supportsOneHitDamage) {
                    sendError(replyTo, reqId, "One Hit Damage hook not registered")
                    return
                }
                val requested = reqData.getBoolean(KEY_ENABLED, false)
                val confirmed = hooks.setOneHitDamage(requested)
                sendReply(replyTo, MSG_OPERATION_RESULT, reqId) {
                    putBoolean(KEY_OK, true)
                    putBoolean(KEY_CURRENT_ONE_HIT, confirmed)
                    putString(KEY_MESSAGE, if (confirmed) "One Hit Damage ON" else "One Hit Damage OFF")
                }
            }

            MSG_SET_GAME_SPEED -> {
                if (hooks == null || !hooks.supportsGameSpeed) {
                    sendError(replyTo, reqId, "Game Speed hook not registered")
                    return
                }
                val requested = reqData.getFloat(KEY_SPEED_MULTIPLIER, 1.0f)
                val maxStable = hooks.getVerifiedMaxStableSpeed()
                    ?.takeIf { it.isFinite() && it >= 1.0f }
                if (!requested.isFinite() || requested < 1.0f) {
                    sendError(replyTo, reqId, "Invalid speed multiplier: $requested")
                    return
                }
                val clamped = if (maxStable != null) requested.coerceAtMost(maxStable) else requested
                val confirmed = hooks.setGameSpeed(clamped)
                sendReply(replyTo, MSG_OPERATION_RESULT, reqId) {
                    putBoolean(KEY_OK, true)
                    putFloat(KEY_CURRENT_SPEED, confirmed)
                    putFloat(KEY_MAX_STABLE_SPEED, maxStable ?: UNSET_SPEED)
                    putString(KEY_MESSAGE, "Game speed set to ${confirmed}x")
                }
            }

            MSG_RESET_GAME_SPEED -> {
                if (hooks == null || !hooks.supportsGameSpeed) {
                    sendError(replyTo, reqId, "Game Speed hook not registered")
                    return
                }
                val confirmed = hooks.resetGameSpeed()
                sendReply(replyTo, MSG_OPERATION_RESULT, reqId) {
                    putBoolean(KEY_OK, true)
                    putFloat(KEY_CURRENT_SPEED, confirmed)
                    putString(KEY_MESSAGE, "Game speed restored to ${confirmed}x")
                }
            }

            else -> sendError(replyTo, reqId, "Unknown message type: ${msg.what}")
        }
    }

    private fun restoreSafeDefaults() {
        val hooks = EphsGameHooksRegistry.current() ?: return
        if (hooks.supportsOneHitDamage && hooks.isOneHitDamageEnabled()) {
            runCatching { hooks.setOneHitDamage(false) }
        }
        if (hooks.supportsGameSpeed && hooks.getCurrentGameSpeed() != 1.0f) {
            runCatching { hooks.resetGameSpeed() }
        }
    }

    private fun sendError(replyTo: Messenger, reqId: Int, message: String) {
        sendReply(replyTo, MSG_OPERATION_RESULT, reqId) {
            putBoolean(KEY_OK, false)
            putString(KEY_MESSAGE, message)
        }
    }

    private fun sendReply(
        replyTo: Messenger,
        what: Int,
        reqId: Int,
        populate: Bundle.() -> Unit
    ) {
        val out = Message.obtain(null, what).apply {
            data = Bundle().apply {
                putInt(KEY_REQUEST_ID, reqId)
                populate()
            }
        }
        runCatching { replyTo.send(out) }
    }
}
