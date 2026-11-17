package com.moviznow.app.data.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NetworkMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val prefs =
        appContext.getSharedPreferences("moviznow_network_prefs", Context.MODE_PRIVATE)

    private val _isOnline = MutableStateFlow(checkInitialConnectivity())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _lastOnlineTime = MutableStateFlow(prefs.getLong("last_online_timestamp", 0L))
    val lastOnlineTime: StateFlow<Long> = _lastOnlineTime.asStateFlow()

    private fun recordOnlineTimestamp(now: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("last_online_timestamp", now).apply()
        _lastOnlineTime.value = now
    }

    fun recordOnlineIfConnected() {
        val onlineNow = checkInitialConnectivity()
        _isOnline.value = onlineNow
        if (onlineNow) {
            recordOnlineTimestamp()
        }
    }

    private fun checkInitialConnectivity(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isOnline.value = true
            recordOnlineTimestamp()
        }

        override fun onLost(network: Network) {
            val wasOnline = _isOnline.value
            val stillOnline = checkInitialConnectivity()
            _isOnline.value = stillOnline
            if (wasOnline || stillOnline) {
                recordOnlineTimestamp()
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            _isOnline.value = hasInternet
            if (hasInternet) {
                recordOnlineTimestamp()
            }
        }
    }

    init {
        if (_isOnline.value) {
            recordOnlineTimestamp()
        }
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
        } catch (e: Exception) {
            _isOnline.value = true
            recordOnlineTimestamp()
        }
    }

    companion object {
        @Volatile
        private var instance: NetworkMonitor? = null

        fun getInstance(context: Context): NetworkMonitor {
            return instance ?: synchronized(this) {
                instance ?: NetworkMonitor(context).also { instance = it }
            }
        }
    }
}
