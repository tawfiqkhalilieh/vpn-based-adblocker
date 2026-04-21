package com.taw.rootadblocker

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateListOf

data class TrafficLog(
    val timestamp: Long,
    val url: String,
    val isBlocked: Boolean,
    val protocol: String
)

object BlocklistRepository {
    var blockedUrls: Set<String> = emptySet()
    var isLoggingEnabled: Boolean = false
    val logs = mutableStateListOf<TrafficLog>()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun addLog(url: String, isBlocked: Boolean, protocol: String) {
        if (!isLoggingEnabled) return
        
        try {
            // Post to main thread because 'logs' is a Compose state object
            mainHandler.post {
                try {
                    if (logs.size > 100) {
                        logs.removeAt(0)
                    }
                    logs.add(TrafficLog(System.currentTimeMillis(), url, isBlocked, protocol))
                } catch (e: Exception) {
                    Log.e("BlocklistRepo", "Error updating logs on main thread", e)
                }
            }
        } catch (e: Exception) {
            Log.e("BlocklistRepo", "Error posting log update to main thread", e)
        }
    }

    fun isUrlBlocked(url: String): Boolean {
        return try {
            blockedUrls.any { url.contains(it, ignoreCase = true) }
        } catch (e: Exception) {
            Log.e("BlocklistRepo", "Error checking blocklist", e)
            false
        }
    }
}
