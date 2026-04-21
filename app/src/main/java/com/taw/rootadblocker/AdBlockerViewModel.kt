package com.taw.rootadblocker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AdBlockerViewModel(
    private val networkManager: NetworkManager
) : ViewModel() {

    var status by mutableStateOf("Ready to start")
        private set

    var isVpnActive by mutableStateOf(false)
        private set

    var isLoading by mutableStateOf(false)
        private set

    var isLoggingEnabled by mutableStateOf(false)
        private set

    fun fetchBlocklist(onComplete: (Boolean) -> Unit) {
        isLoading = true
        status = "Fetching blocklist..."
        viewModelScope.launch(Dispatchers.IO) {
            val domains = networkManager.fetchBlockedDomains()
            withContext(Dispatchers.Main) {
                BlocklistRepository.blockedUrls = domains.toSet()
                isLoading = false
                if (domains.isNotEmpty()) {
                    status = "Blocklist updated (${domains.size} items)"
                    onComplete(true)
                } else {
                    status = "Failed to fetch blocklist"
                    onComplete(false)
                }
            }
        }
    }

    fun setVpnState(active: Boolean) {
        isVpnActive = active
        status = if (active) "Ad-Blocker Active" else "Ad-Blocker Stopped"
    }

    fun toggleLogging(enabled: Boolean) {
        isLoggingEnabled = enabled
        BlocklistRepository.isLoggingEnabled = enabled
    }

    fun clearLogs() {
        BlocklistRepository.logs.clear()
    }
}
