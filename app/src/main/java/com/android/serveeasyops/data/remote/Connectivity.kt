package com.android.serveeasyops.data.remote

import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

internal fun ConnectivityManager.observeConnectivity() = callbackFlow {
    fun publish() { trySend(activeNetwork != null) }
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = publish()
        override fun onLost(network: Network) = publish()
    }
    registerDefaultNetworkCallback(callback)
    publish()
    awaitClose { unregisterNetworkCallback(callback) }
}.distinctUntilChanged()
