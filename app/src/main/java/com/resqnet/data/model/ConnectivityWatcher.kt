package com.resqnet.data.model

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Observes the default network so the dashboard can show a truthful offline indicator. */
@Singleton
class ConnectivityWatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    scope: CoroutineScope
) {
    private val _state = MutableStateFlow(ConnectivityProbe.snapshot(context))
    val state: StateFlow<ConnectivitySnapshot> = _state.asStateFlow()

    init {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (manager != null) {
            scope.launch {
                runCatching {
                    manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            _state.value = ConnectivityProbe.snapshot(context)
                        }

                        override fun onLost(network: Network) {
                            _state.value = ConnectivityProbe.snapshot(context)
                        }

                        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                            _state.value = ConnectivityProbe.snapshot(context)
                        }
                    })
                }
            }
        }
    }
}
