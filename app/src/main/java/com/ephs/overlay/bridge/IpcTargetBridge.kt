package com.ephs.overlay.bridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.ephs.overlay.utils.DeviceCompatibility
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Production Android Messenger IPC client for binding to an authorized offline/test build
 * of Oopsie Croco exposing [GameCompatibility.AUTHORIZED_BRIDGE_ACTION].
 *
 * When the target package is absent or does not export the authorized service, every
 * operation returns [BridgeOperationResult.Unavailable] without faking state.
 */
class IpcTargetBridge(
    private val context: Context
) : TargetBridge {

    companion object {
        private const val IPC_TIMEOUT_MS = 2_000L
    }

    private data class PendingCall(
        val latch: CountDownLatch = CountDownLatch(1),
        @Volatile var responseWhat: Int = -1,
        @Volatile var responseBundle: Bundle? = null
    )

    private val appContext = context.applicationContext
    private val requestSeq = AtomicInteger(1)
    private val pendingCalls = ConcurrentHashMap<Int, PendingCall>()
    private val bindLock = Any()

    @Volatile
    private var bound = false
    @Volatile
    private var remoteMessenger: Messenger? = null
    @Volatile
    private var verifiedMaxSpeed: Float? = null

    private var replyThread: HandlerThread? = null
    private var replyMessenger: Messenger? = null

    private val _compatibilityState = MutableStateFlow(buildUnboundReport())
    override val compatibilityState: StateFlow<TargetCompatibilityReport> =
        _compatibilityState.asStateFlow()

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service == null) {
                handleDisconnect("Target bridge returned a null binder")
                return
            }
            remoteMessenger = Messenger(service)
            // Run handshake on the reply thread so Main is never blocked.
            val thread = replyThread
            if (thread != null && thread.isAlive) {
                Handler(thread.looper).post { performHandshake() }
            } else {
                handleDisconnect("IPC reply thread not active")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleDisconnect("Target bridge disconnected")
        }

        override fun onBindingDied(name: ComponentName?) {
            handleDisconnect("Target bridge process died")
        }

        override fun onNullBinding(name: ComponentName?) {
            handleDisconnect("Target bridge rejected binding (null binder)")
        }
    }

    override fun connect() {
        synchronized(bindLock) {
            val pkg = DeviceCompatibility.inspectPackage(appContext, GameCompatibility.TARGET_PACKAGE)
            if (!pkg.installed) {
                _compatibilityState.value = buildUnboundReport()
                return
            }
            val component = resolveAuthorizedServiceComponent()
            if (component == null) {
                _compatibilityState.value = buildUnboundReport()
                return
            }
            if (bound && remoteMessenger?.binder?.isBinderAlive == true) {
                return
            }

            ensureReplyThread()
            val intent = Intent(GameCompatibility.AUTHORIZED_BRIDGE_ACTION).apply {
                this.component = component
            }

            _compatibilityState.value = TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = true,
                targetVersionName = pkg.versionName,
                targetVersionCode = pkg.versionCode,
                bridgeStatus = BridgeStatus.CONNECTING,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                supportedMaxSpeedMultiplier = null,
                statusDetail = "Binding to authorized bridge service (${component.shortClassName})...",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )

            val bindStarted = runCatching {
                appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            }.getOrElse { err ->
                _compatibilityState.value = _compatibilityState.value.copy(
                    bridgeStatus = BridgeStatus.ERROR,
                    statusDetail = "Failed to bind authorized bridge: ${err.message ?: err.javaClass.simpleName}"
                )
                false
            }

            if (bindStarted) {
                bound = true
            } else if (_compatibilityState.value.bridgeStatus == BridgeStatus.CONNECTING) {
                _compatibilityState.value = _compatibilityState.value.copy(
                    bridgeStatus = BridgeStatus.AUTHORIZED_INTERFACE_UNAVAILABLE,
                    statusDetail = "Android declined binding to ${GameCompatibility.AUTHORIZED_BRIDGE_ACTION}."
                )
            }
        }
    }

    override fun disconnect() {
        synchronized(bindLock) {
            if (bound) {
                runCatching { appContext.unbindService(serviceConnection) }
                bound = false
            }
            remoteMessenger = null
            verifiedMaxSpeed = null
            failAllPending()
            replyThread?.quitSafely()
            replyThread = null
            replyMessenger = null
            _compatibilityState.value = buildUnboundReport()
        }
    }

    override fun inspectCompatibility(): TargetCompatibilityReport {
        val current = _compatibilityState.value
        if (current.bridgeStatus == BridgeStatus.CONNECTED &&
            remoteMessenger?.binder?.isBinderAlive == true
        ) {
            return current
        }
        val fresh = buildUnboundReport()
        if (current.bridgeStatus != BridgeStatus.CONNECTING) {
            _compatibilityState.value = fresh
        }
        return _compatibilityState.value
    }

    override fun setOneHitDamage(enabled: Boolean): BridgeOperationResult {
        val report = inspectCompatibility()
        if (report.bridgeStatus != BridgeStatus.CONNECTED || !report.supportsOneHitDamage) {
            return BridgeOperationResult.Unavailable(report.statusDetail)
        }
        val payload = Bundle().apply {
            putBoolean(EphsBridgeProtocol.KEY_ENABLED, enabled)
        }
        val response = sendRequestSync(EphsBridgeProtocol.MSG_SET_ONE_HIT_DAMAGE, payload)
            ?: return BridgeOperationResult.Error("Timed out waiting for One Hit Damage response")

        val decoded = EphsBridgeProtocol.decodeOperationResult(response.second)
        if (!decoded.ok) {
            return BridgeOperationResult.Error(decoded.message)
        }

        val confirmed = decoded.currentOneHitEnabled ?: enabled
        _compatibilityState.value = _compatibilityState.value.copy(
            currentOneHitEnabled = confirmed
        )
        return BridgeOperationResult.Success(
            detail = decoded.message,
            actualOneHitEnabled = confirmed
        )
    }

    override fun setGameSpeed(multiplier: Float): BridgeOperationResult {
        if (!multiplier.isFinite() || multiplier < 1.0f) {
            return BridgeOperationResult.Error("Invalid speed multiplier: $multiplier")
        }
        val report = inspectCompatibility()
        if (report.bridgeStatus != BridgeStatus.CONNECTED || !report.supportsGameSpeed) {
            return BridgeOperationResult.Unavailable(report.statusDetail)
        }
        val payload = Bundle().apply {
            putFloat(EphsBridgeProtocol.KEY_SPEED_MULTIPLIER, multiplier)
        }
        val response = sendRequestSync(EphsBridgeProtocol.MSG_SET_GAME_SPEED, payload)
            ?: return BridgeOperationResult.Error("Timed out waiting for Game Speed response")

        val decoded = EphsBridgeProtocol.decodeOperationResult(response.second)
        if (!decoded.ok) {
            return BridgeOperationResult.Error(decoded.message)
        }

        val confirmedSpeed = decoded.currentSpeedMultiplier ?: multiplier
        val maxSpeed = decoded.maxStableSpeedMultiplier ?: verifiedMaxSpeed
        verifiedMaxSpeed = maxSpeed
        _compatibilityState.value = _compatibilityState.value.copy(
            currentSpeedMultiplier = confirmedSpeed,
            supportedMaxSpeedMultiplier = maxSpeed
        )
        return BridgeOperationResult.Success(
            detail = decoded.message,
            actualSpeedMultiplier = confirmedSpeed,
            verifiedMaxSpeedMultiplier = maxSpeed
        )
    }

    override fun resetGameSpeed(): BridgeOperationResult {
        val report = inspectCompatibility()
        if (report.bridgeStatus != BridgeStatus.CONNECTED || !report.supportsGameSpeed) {
            return BridgeOperationResult.Unavailable(report.statusDetail)
        }
        val response = sendRequestSync(EphsBridgeProtocol.MSG_RESET_GAME_SPEED, Bundle())
            ?: return BridgeOperationResult.Error("Timed out waiting for Game Speed reset")

        val decoded = EphsBridgeProtocol.decodeOperationResult(response.second)
        if (!decoded.ok) {
            return BridgeOperationResult.Error(decoded.message)
        }

        val confirmedSpeed = decoded.currentSpeedMultiplier ?: 1.0f
        _compatibilityState.value = _compatibilityState.value.copy(
            currentSpeedMultiplier = confirmedSpeed
        )
        return BridgeOperationResult.Success(
            detail = decoded.message,
            actualSpeedMultiplier = confirmedSpeed,
            verifiedMaxSpeedMultiplier = verifiedMaxSpeed
        )
    }

    override fun getMaxStableSpeedMultiplier(): Float? {
        return if (_compatibilityState.value.bridgeStatus == BridgeStatus.CONNECTED) {
            verifiedMaxSpeed
        } else {
            null
        }
    }

    private fun performHandshake() {
        val pkg = DeviceCompatibility.inspectPackage(appContext, GameCompatibility.TARGET_PACKAGE)
        val reqBundle = Bundle().apply {
            putInt(EphsBridgeProtocol.KEY_PROTOCOL_VERSION, EphsBridgeProtocol.PROTOCOL_VERSION)
        }
        val response = sendRequestSync(EphsBridgeProtocol.MSG_HELLO, reqBundle)
        if (response == null) {
            _compatibilityState.value = TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = pkg.installed,
                targetVersionName = pkg.versionName,
                targetVersionCode = pkg.versionCode,
                bridgeStatus = BridgeStatus.ERROR,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                supportedMaxSpeedMultiplier = null,
                statusDetail = "Authorized bridge service bound, but handshake timed out.",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
            return
        }

        val handshake = EphsBridgeProtocol.decodeHandshake(response.second)
        if (!handshake.ok) {
            _compatibilityState.value = TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = pkg.installed,
                targetVersionName = pkg.versionName,
                targetVersionCode = pkg.versionCode,
                bridgeStatus = BridgeStatus.ERROR,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                supportedMaxSpeedMultiplier = null,
                statusDetail = "Handshake rejected: ${handshake.message}",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
            return
        }

        verifiedMaxSpeed = handshake.maxStableSpeedMultiplier
        _compatibilityState.value = TargetCompatibilityReport(
            targetGameName = GameCompatibility.TARGET_GAME_NAME,
            targetPackage = GameCompatibility.TARGET_PACKAGE,
            targetInstalled = pkg.installed,
            targetVersionName = pkg.versionName,
            targetVersionCode = pkg.versionCode,
            bridgeStatus = BridgeStatus.CONNECTED,
            supportsOneHitDamage = handshake.supportsOneHitDamage,
            supportsGameSpeed = handshake.supportsGameSpeed,
            supportedMaxSpeedMultiplier = handshake.maxStableSpeedMultiplier,
            currentOneHitEnabled = handshake.currentOneHitEnabled,
            currentSpeedMultiplier = handshake.currentSpeedMultiplier,
            connectedBuildTag = handshake.buildTag,
            statusDetail = "Connected to authorized test build (${handshake.buildTag ?: "unknown build"}): ${handshake.message}",
            requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
        )
    }

    private fun sendRequestSync(what: Int, data: Bundle): Pair<Int, Bundle?>? {
        val remote = remoteMessenger ?: return null
        val reply = replyMessenger ?: return null
        val reqId = requestSeq.getAndIncrement()
        val pending = PendingCall()
        pendingCalls[reqId] = pending

        val msg = Message.obtain(null, what).apply {
            replyTo = reply
            this.data = Bundle(data).apply {
                putInt(EphsBridgeProtocol.KEY_REQUEST_ID, reqId)
            }
        }

        return try {
            remote.send(msg)
            val completed = pending.latch.await(IPC_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!completed) {
                null
            } else {
                pending.responseWhat to pending.responseBundle
            }
        } catch (re: RemoteException) {
            handleDisconnect("RemoteException during IPC: ${re.message ?: "dead object"}")
            null
        } finally {
            pendingCalls.remove(reqId)
        }
    }

    private fun ensureReplyThread() {
        if (replyThread?.isAlive == true && replyMessenger != null) return
        val thread = HandlerThread("ephs-ipc-bridge").apply { start() }
        val handler = Handler(thread.looper) { msg ->
            val bundle = msg.data
            val reqId = bundle.getInt(EphsBridgeProtocol.KEY_REQUEST_ID, -1)
            val pending = pendingCalls[reqId]
            if (pending != null) {
                pending.responseWhat = msg.what
                pending.responseBundle = Bundle(bundle)
                pending.latch.countDown()
            }
            true
        }
        replyThread = thread
        replyMessenger = Messenger(handler)
    }

    private fun handleDisconnect(reason: String) {
        remoteMessenger = null
        verifiedMaxSpeed = null
        failAllPending()
        val pkg = DeviceCompatibility.inspectPackage(appContext, GameCompatibility.TARGET_PACKAGE)
        _compatibilityState.value = TargetCompatibilityReport(
            targetGameName = GameCompatibility.TARGET_GAME_NAME,
            targetPackage = GameCompatibility.TARGET_PACKAGE,
            targetInstalled = pkg.installed,
            targetVersionName = pkg.versionName,
            targetVersionCode = pkg.versionCode,
            bridgeStatus = if (pkg.installed) {
                BridgeStatus.AUTHORIZED_INTERFACE_UNAVAILABLE
            } else {
                BridgeStatus.TARGET_NOT_INSTALLED
            },
            supportsOneHitDamage = false,
            supportsGameSpeed = false,
            supportedMaxSpeedMultiplier = null,
            statusDetail = reason,
            requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
        )
    }

    private fun failAllPending() {
        pendingCalls.values.forEach { it.latch.countDown() }
        pendingCalls.clear()
    }

    private fun buildUnboundReport(): TargetCompatibilityReport {
        val pkg = DeviceCompatibility.inspectPackage(appContext, GameCompatibility.TARGET_PACKAGE)
        if (!pkg.installed) {
            return TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = false,
                targetVersionName = null,
                targetVersionCode = null,
                bridgeStatus = BridgeStatus.TARGET_NOT_INSTALLED,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                supportedMaxSpeedMultiplier = null,
                statusDetail = "${GameCompatibility.TARGET_GAME_NAME} is not installed on this device.",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
        }

        val component = resolveAuthorizedServiceComponent()
        return if (component == null) {
            TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = true,
                targetVersionName = pkg.versionName,
                targetVersionCode = pkg.versionCode,
                bridgeStatus = BridgeStatus.AUTHORIZED_INTERFACE_UNAVAILABLE,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                supportedMaxSpeedMultiplier = null,
                statusDetail = "Installed retail build does not export ${GameCompatibility.AUTHORIZED_BRIDGE_ACTION}. " +
                    "Gameplay modifiers remain locked until an authorized test build is installed.",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
        } else {
            TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = true,
                targetVersionName = pkg.versionName,
                targetVersionCode = pkg.versionCode,
                bridgeStatus = BridgeStatus.AUTHORIZED_INTERFACE_UNAVAILABLE,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                supportedMaxSpeedMultiplier = null,
                statusDetail = "Authorized bridge service found (${component.shortClassName}); ready to bind.",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
        }
    }

    private fun resolveAuthorizedServiceComponent(): ComponentName? {
        val intent = Intent(GameCompatibility.AUTHORIZED_BRIDGE_ACTION)
            .setPackage(GameCompatibility.TARGET_PACKAGE)
        val services = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.queryIntentServices(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.queryIntentServices(intent, 0)
            }
        }.getOrDefault(emptyList())

        val info = services.firstOrNull { it.serviceInfo?.exported == true }?.serviceInfo ?: return null
        return ComponentName(info.packageName, info.name)
    }
}
