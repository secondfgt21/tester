package com.ephs.overlay

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

data class OverlayState(
    val isRunning: Boolean = false,
    val isExpanded: Boolean = false,
    val lastError: String? = null
)

object OverlayStateStore {
    private const val FILE_NAME = "overlay_state_v1.json"

    private val _state = MutableStateFlow(OverlayState())
    val state: StateFlow<OverlayState> = _state.asStateFlow()

    fun loadPersisted(context: Context): OverlayState {
        val file = File(context.filesDir, FILE_NAME)
        val loaded = if (file.exists()) {
            runCatching {
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                OverlayState(
                    isRunning = obj.optBoolean("isRunning", false),
                    isExpanded = obj.optBoolean("isExpanded", false),
                    lastError = obj.optString("lastError", "").ifBlank { null }
                )
            }.getOrDefault(OverlayState())
        } else {
            OverlayState()
        }
        _state.value = loaded
        return loaded
    }

    fun update(context: Context, transform: (OverlayState) -> OverlayState): OverlayState {
        val next = transform(_state.value)
        _state.value = next
        persist(context, next)
        return next
    }

    fun markProcessDeadOnBoot(context: Context) {
        val current = loadPersisted(context)
        if (current.isRunning) {
            update(context) {
                it.copy(
                    isRunning = false,
                    isExpanded = false,
                    lastError = it.lastError ?: "Previous service process ended; waiting for restart"
                )
            }
        }
    }

    private fun persist(context: Context, value: OverlayState) {
        val file = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        val obj = JSONObject()
            .put("isRunning", value.isRunning)
            .put("isExpanded", value.isExpanded)
            .put("lastError", value.lastError ?: JSONObject.NULL)
        runCatching {
            tmp.writeText(obj.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(obj.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
