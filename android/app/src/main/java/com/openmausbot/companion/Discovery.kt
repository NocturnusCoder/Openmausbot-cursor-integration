package com.openmausbot.companion

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.openmausbot.companion.core.Connection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class Discovery(context: Context) {
    data class Found(
        val name: String,
        val host: String,
        val port: Int,
    ) {
        val id: String get() = "$name|$host|$port"
        fun toConnection(): Connection = Connection(name = name, host = host, port = port)
    }

    data class Snapshot(
        val found: List<Found> = emptyList(),
        val browsing: Boolean = false,
        val failure: String? = null,
    )

    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    private var listening = false
    private val resolving = mutableSetOf<String>()

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {
            _snapshot.update { it.copy(browsing = true, failure = null) }
        }

        override fun onDiscoveryStopped(serviceType: String) {
            _snapshot.update { it.copy(browsing = false) }
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            _snapshot.update {
                it.copy(
                    browsing = false,
                    failure = "Could not look for computers on this network (error $errorCode).",
                )
            }
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            val key = serviceInfo.serviceName
            if (!resolving.add(key)) return
            nsd.resolveService(
                serviceInfo,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        resolving.remove(serviceInfo.serviceName)
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        resolving.remove(resolved.serviceName)
                        val host = resolved.host?.hostAddress ?: return
                        val found = Found(resolved.serviceName, host, resolved.port)
                        _snapshot.update { snap ->
                            val next = snap.found.filterNot { it.id == found.id } + found
                            snap.copy(found = next.sortedBy { it.name })
                        }
                    }
                },
            )
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            _snapshot.update { snap ->
                snap.copy(found = snap.found.filterNot { it.name == serviceInfo.serviceName })
            }
        }
    }

    fun start() {
        if (listening) return
        listening = true
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stop() {
        if (!listening) return
        listening = false
        runCatching { nsd.stopServiceDiscovery(listener) }
        _snapshot.value = Snapshot()
    }

    companion object {
        const val SERVICE_TYPE = "_openmausbot._tcp."
    }
}
