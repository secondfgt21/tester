package com.ephs.overlay.bridge

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class EventSeverity(val tag: String) {
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERROR")
}

data class BridgeEventEntry(
    val timestampMs: Long,
    val severity: EventSeverity,
    val source: String,
    val message: String
) {
    fun formatLine(): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))
        return "[$time] [${severity.tag}] $source: $message"
    }
}

/**
 * Thread-safe bounded ring buffer for bridge, module, and diagnostic events.
 * Keeps memory footprint tiny while giving accurate error visibility on-device.
 */
object BridgeEventLog {
    private const val MAX_ENTRIES = 25
    private val lock = Any()
    private val entries = ArrayDeque<BridgeEventEntry>(MAX_ENTRIES)

    fun record(
        severity: EventSeverity,
        source: String,
        message: String,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(
                BridgeEventEntry(
                    timestampMs = timestampMs,
                    severity = severity,
                    source = source,
                    message = message
                )
            )
        }
    }

    fun snapshot(): List<BridgeEventEntry> = synchronized(lock) { entries.toList() }

    fun clear() = synchronized(lock) { entries.clear() }
}
