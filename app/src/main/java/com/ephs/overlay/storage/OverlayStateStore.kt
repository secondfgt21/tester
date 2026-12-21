package com.ephs.overlay.storage

import android.content.Context
import com.ephs.overlay.menu.MenuTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class ServiceLifecycleStatus(val label: String) {
    LIVE("LIVE"),
    STOPPED("STOPPED"),
    UNCONFIRMED("UNCONFIRMED")
}

data class OverlayRuntimeState(
    val serviceStatus: ServiceLifecycleStatus = ServiceLifecycleStatus.STOPPED,
    val isExpanded: Boolean = false,
    val activeTab: MenuTab = MenuTab.HOME,
    val lastError: String? = null,
    val sessionToken: String? = null
)

/**
 * Tracks live in-process OverlayService status separately from persisted disk state.
 *
 * LIVE is only reported when an active OverlayService instance in the current process
 * holds the registered session token. If disk state claims the service was running
 * prior to process restart and no in-process instance is active, status is reported
 * as UNCONFIRMED rather than LIVE or silently assuming STOPPED.
 */
object OverlayStateStore {
    private const val FILE_NAME = "overlay_state_v2.json"
    private const val KEY_DISK_STATE = "diskState"
    private const val KEY_IS_EXPANDED = "isExpanded"
    private const val KEY_LAST_ERROR = "lastError"
    private const val KEY_SESSION_TOKEN = "sessionToken"

    private const val DISK_RUNNING = "RUNNING_WHEN_LAST_WRITTEN"
    private const val DISK_STOPPED = "STOPPED"

    private val lock = Any()
    @Volatile
    private var initialized = false
    @Volatile
    private var activeLiveToken: String? = null

    private val _state = MutableStateFlow(OverlayRuntimeState())
    val state: StateFlow<OverlayRuntimeState> = _state.asStateFlow()

    fun ensureInitialized(context: Context): OverlayRuntimeState {
        synchronized(lock) {
            if (initialized) {
                return _state.value
            }
            val loaded = readPersisted(context.applicationContext)
            val resolvedStatus = when {
                activeLiveToken != null -> ServiceLifecycleStatus.LIVE
                loaded.diskState == DISK_RUNNING -> ServiceLifecycleStatus.UNCONFIRMED
                else -> ServiceLifecycleStatus.STOPPED
            }
            val next = OverlayRuntimeState(
                serviceStatus = resolvedStatus,
                isExpanded = if (resolvedStatus == ServiceLifecycleStatus.LIVE) loaded.isExpanded else false,
                activeTab = MenuTab.HOME,
                lastError = loaded.lastError,
                sessionToken = activeLiveToken
            )
            _state.value = next
            initialized = true
            return next
        }
    }

    fun isServiceLiveInProcess(): Boolean = activeLiveToken != null

    fun markServiceLive(context: Context, expanded: Boolean): String {
        synchronized(lock) {
            val token = activeLiveToken ?: UUID.randomUUID().toString()
            activeLiveToken = token
            initialized = true
            val next = _state.value.copy(
                serviceStatus = ServiceLifecycleStatus.LIVE,
                isExpanded = expanded,
                lastError = null,
                sessionToken = token
            )
            _state.value = next
            persist(context.applicationContext, DISK_RUNNING, next)
            return token
        }
    }

    fun markServiceStopped(context: Context, token: String? = null, error: String? = null) {
        synchronized(lock) {
            if (token != null && activeLiveToken != null && activeLiveToken != token) {
                // Ignore stale stop callback from a replaced service instance.
                return
            }
            activeLiveToken = null
            initialized = true
            val next = _state.value.copy(
                serviceStatus = ServiceLifecycleStatus.STOPPED,
                isExpanded = false,
                lastError = error,
                sessionToken = null
            )
            _state.value = next
            persist(context.applicationContext, DISK_STOPPED, next)
        }
    }

    fun setExpanded(context: Context, expanded: Boolean) {
        synchronized(lock) {
            val next = _state.value.copy(isExpanded = expanded)
            _state.value = next
            val diskState = if (activeLiveToken != null) DISK_RUNNING else DISK_STOPPED
            persist(context.applicationContext, diskState, next)
        }
    }

    fun setActiveTab(tab: MenuTab) {
        synchronized(lock) {
            _state.value = _state.value.copy(activeTab = tab)
        }
    }

    fun recordError(context: Context, message: String?) {
        synchronized(lock) {
            val next = _state.value.copy(lastError = message)
            _state.value = next
            val diskState = if (activeLiveToken != null) DISK_RUNNING else DISK_STOPPED
            persist(context.applicationContext, diskState, next)
        }
    }

    fun clearUnconfirmedIfStopped(context: Context) {
        synchronized(lock) {
            if (activeLiveToken == null && _state.value.serviceStatus == ServiceLifecycleStatus.UNCONFIRMED) {
                val next = _state.value.copy(
                    serviceStatus = ServiceLifecycleStatus.STOPPED,
                    isExpanded = false,
                    sessionToken = null
                )
                _state.value = next
                persist(context.applicationContext, DISK_STOPPED, next)
            }
        }
    }

    internal fun resetForTesting() {
        synchronized(lock) {
            initialized = false
            activeLiveToken = null
            _state.value = OverlayRuntimeState()
        }
    }

    private data class PersistedSnapshot(
        val diskState: String,
        val isExpanded: Boolean,
        val lastError: String?
    )

    private fun readPersisted(context: Context): PersistedSnapshot {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) {
            return PersistedSnapshot(DISK_STOPPED, false, null)
        }
        return runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            PersistedSnapshot(
                diskState = obj.optString(KEY_DISK_STATE, DISK_STOPPED),
                isExpanded = obj.optBoolean(KEY_IS_EXPANDED, false),
                lastError = obj.optString(KEY_LAST_ERROR, "").ifBlank { null }
            )
        }.getOrDefault(PersistedSnapshot(DISK_STOPPED, false, null))
    }

    private fun persist(context: Context, diskState: String, value: OverlayRuntimeState) {
        val file = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        val obj = JSONObject()
            .put(KEY_DISK_STATE, diskState)
            .put(KEY_IS_EXPANDED, value.isExpanded)
            .put(KEY_LAST_ERROR, value.lastError ?: JSONObject.NULL)
            .put(KEY_SESSION_TOKEN, value.sessionToken ?: JSONObject.NULL)

        runCatching {
            tmp.writeText(obj.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(obj.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
