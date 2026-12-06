/*
 * Copyright 2026 RethinkDNS and its authors
 * Modifications Copyright 2026 hidefbi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_CONNECTION

class NetworkLifecycleObserver(
    private val context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onNetworkEvent(network: Network, eventType: EventType)
    }

    enum class EventType {
        NETWORK_ADDED,
        NETWORK_LOST,
        CAPABILITY_CHANGE,
        LINK_PROPERTY_CHANGE
    }

    // transports inside one NetworkRequest are ANDed, so wifi and cellular need separate requests
    private val wifiNetworkRequest: NetworkRequest =
        NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

    private val cellularNetworkRequest: NetworkRequest =
        NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .build()

    @Volatile
    private var connectivityManager: ConnectivityManager? = null
    @Volatile
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var cellularCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var stopped: Boolean = false

    private fun createCallback(transport: String): ConnectivityManager.NetworkCallback {
        Logger.d(LOG_TAG_CONNECTION, "$TAG; createCallback($transport)")
        return object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) =
                dispatch(network, EventType.NETWORK_ADDED, transport)

            override fun onLost(network: Network) =
                dispatch(network, EventType.NETWORK_LOST, transport)

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities
            ) = dispatch(network, EventType.CAPABILITY_CHANGE, transport)

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: LinkProperties
            ) = dispatch(network, EventType.LINK_PROPERTY_CHANGE, transport)
        }
    }

    private fun dispatch(network: Network, eventType: EventType, transport: String) {
        if (stopped) return
        Logger.d(
            LOG_TAG_CONNECTION,
            "$TAG; ${eventType.name}, transport: $transport, nwHandle: ${network.networkHandle}"
        )
        listener.onNetworkEvent(network, eventType)
    }

    fun start(): Boolean {
        if (wifiCallback != null || cellularCallback != null) {
            Logger.d(LOG_TAG_CONNECTION, "$TAG; already started, ignoring start()")
            return true
        }
        Logger.i(LOG_TAG_CONNECTION, "$TAG; start()")
        val manager = connectivityManager
            ?: (context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? ConnectivityManager)?.also { connectivityManager = it }
        if (manager == null) {
            Logger.w(LOG_TAG_CONNECTION, "$TAG; ConnectivityManager unavailable")
            return false
        }
        // enable forwarding before registering, or the new callbacks get dropped
        stopped = false
        // wifi failing should not block cellular, but undo wifi if cellular fails
        val wifiCb = createCallback(TRANSPORT_WIFI)
        var wifiRegistered = false
        try {
            manager.registerNetworkCallback(wifiNetworkRequest, wifiCb)
            wifiCallback = wifiCb
            wifiRegistered = true
            Logger.i(LOG_TAG_CONNECTION, "$TAG; wifi callback registered")
        } catch (e: Exception) {
            Logger.w(LOG_TAG_CONNECTION, "$TAG; err registering wifi callback", e)
        }

        val cellCb = createCallback(TRANSPORT_CELLULAR)
        try {
            manager.registerNetworkCallback(cellularNetworkRequest, cellCb)
            cellularCallback = cellCb
            Logger.i(LOG_TAG_CONNECTION, "$TAG; cellular callback registered")
        } catch (e: Exception) {
            if (wifiRegistered) {
                // keep start() atomic
                Logger.w(LOG_TAG_CONNECTION, "$TAG; err registering cellular callback, rolling back wifi", e)
                wifiCallback = null
                try {
                    manager.unregisterNetworkCallback(wifiCb)
                } catch (e2: Exception) {
                    Logger.w(LOG_TAG_CONNECTION, "$TAG; err rolling back wifi callback", e2)
                }
            } else {
                Logger.w(LOG_TAG_CONNECTION, "$TAG; err registering cellular callback", e)
            }
            return false
        }

        Logger.i(LOG_TAG_CONNECTION, "$TAG; start() ok, wifi? $wifiRegistered, cellular? true")
        return true
    }

    fun stop() {
        // framework may still deliver queued callbacks after unregister, the guard drops them
        stopped = true
        val manager = connectivityManager
        val cbs = listOfNotNull(wifiCallback, cellularCallback)
        wifiCallback = null
        cellularCallback = null
        if (cbs.isEmpty()) {
            Logger.d(LOG_TAG_CONNECTION, "$TAG; stop() no-op, not started")
            return
        }
        Logger.i(LOG_TAG_CONNECTION, "$TAG; stop(), unregistering ${cbs.size} callback/s")
        for (cb in cbs) {
            try {
                manager?.unregisterNetworkCallback(cb)
            } catch (e: Exception) {
                Logger.w(LOG_TAG_CONNECTION, "$TAG; err unregistering callback", e)
            }
        }
        // not clearing connectivityManager on purpose, it's an app-wide singleton
    }

    companion object {
        private const val TAG = "NetworkLifecycleObserver"
        private const val TRANSPORT_WIFI = "wifi"
        private const val TRANSPORT_CELLULAR = "cellular"
    }
}
