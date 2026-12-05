package com.alphatunnel.app.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogEntry(val time: String, val tag: String, val message: String)

/**
 * In-app log store (design doc: logs system). Secrets are never logged —
 * callers pass event text only, never credentials.
 */
object LogStore {
    private const val MAX_ENTRIES = 500
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun log(tag: String, message: String) {
        val entry = LogEntry(clock.format(Date()), tag, message)
        _entries.value = (_entries.value + entry).takeLast(MAX_ENTRIES)
    }

    fun clear() {
        _entries.value = emptyList()
    }

    fun exportText(): String = _entries.value.joinToString("\n") { "${it.time} [${it.tag}] ${it.message}" }
}
