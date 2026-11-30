package com.example.vpn.service

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object VpnDebugLogStore {

  private const val MAX_LOG_LINES = 250
  private val lock = Any()
  private val buffer = ArrayList<String>(MAX_LOG_LINES)
  private val _logs = MutableStateFlow<List<String>>(emptyList())
  val logs: StateFlow<List<String>> = _logs.asStateFlow()

  fun append(tag: String, message: String) {
    val cleanMsg = message.trim()
    if (cleanMsg.isEmpty()) return
    val timestamp =
      SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(System.currentTimeMillis()))
    val entry = "[$timestamp][$tag] $cleanMsg"
    synchronized(lock) {
      if (buffer.size >= MAX_LOG_LINES) {
        buffer.removeAt(0)
      }
      buffer.add(entry)
      _logs.value = buffer.toList()
    }
  }

  fun clear() {
    synchronized(lock) {
      buffer.clear()
      _logs.value = emptyList()
    }
  }
}
