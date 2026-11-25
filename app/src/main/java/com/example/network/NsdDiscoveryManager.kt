package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Zero-configuration mDNS / DNS-SD peer discovery using Android's native [NsdManager].
 * Works reliably across Wi-Fi networks, hotspots, and routers that drop UDP 255.255.255.255 broadcasts.
 */
class NsdDiscoveryManager(context: Context) {

    private val nsdManager: NsdManager? = try {
        context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    } catch (_: Exception) {
        null
    }

    private val resolveExecutor = Executors.newSingleThreadExecutor()
    private val activeInfoCallbacks = CopyOnWriteArrayList<Any>()
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    @Volatile
    private var registeredServiceName: String? = null

    private val _nsdStatus = MutableStateFlow("IDLE")
    val nsdStatus: StateFlow<String> = _nsdStatus.asStateFlow()

    fun start(
        myName: String,
        port: Int,
        publicKeyBase64: String,
        onPeerResolved: (ip: String, name: String, pubKey: String?) -> Unit
    ) {
        val manager = nsdManager ?: return
        stop()

        val cleanName = myName.replace(Regex("[^A-Za-z0-9_\\- ]"), "").take(24).ifBlank { "Peer" }
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "P2P_$cleanName"
            serviceType = SERVICE_TYPE
            setPort(port)
            try {
                setAttribute("name", cleanName)
                if (publicKeyBase64.isNotBlank()) {
                    setAttribute("pub", publicKeyBase64)
                }
            } catch (_: Exception) {
                // TXT attributes best-effort on older devices
            }
        }

        val regListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredServiceName = info.serviceName
                _nsdStatus.value = "ACTIVE"
                Log.d(TAG, "mDNS service registered: ${info.serviceName}")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                _nsdStatus.value = "REG_ERROR_$errorCode"
                Log.w(TAG, "mDNS registration failed: $errorCode")
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {
                registeredServiceName = null
            }

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "mDNS unregistration failed: $errorCode")
            }
        }
        registrationListener = regListener

        try {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, regListener)
        } catch (e: Exception) {
            Log.w(TAG, "Could not register NSD service", e)
        }

        val discListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                Log.d(TAG, "mDNS discovery started for $regType")
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType != SERVICE_TYPE && !service.serviceType.startsWith(SERVICE_TYPE_PREFIX)) return
                if (service.serviceName == registeredServiceName) return
                resolvePeerService(manager, service, onPeerResolved)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                Log.d(TAG, "mDNS service lost: ${service.serviceName}")
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Log.d(TAG, "mDNS discovery stopped")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "mDNS start discovery failed: $errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "mDNS stop discovery failed: $errorCode")
            }
        }
        discoveryListener = discListener

        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discListener)
        } catch (e: Exception) {
            Log.w(TAG, "Could not start NSD discovery", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolvePeerService(
        manager: NsdManager,
        service: NsdServiceInfo,
        onPeerResolved: (ip: String, name: String, pubKey: String?) -> Unit
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                if (resolveExecutor.isShutdown) return
                val cb = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        activeInfoCallbacks.remove(this)
                    }

                    override fun onServiceUpdated(info: NsdServiceInfo) {
                        val ip = info.hostAddresses.firstOrNull { addr ->
                            val host = addr.hostAddress ?: return@firstOrNull false
                            !addr.isLoopbackAddress && host.indexOf(':') < 0
                        }?.hostAddress ?: return
                        val nameAttr = info.attributes["name"]?.let { String(it, Charsets.UTF_8) }
                        val pubAttr = info.attributes["pub"]?.let { String(it, Charsets.UTF_8) }
                        val peerName = nameAttr?.ifBlank { null } ?: info.serviceName.removePrefix("P2P_")
                        onPeerResolved(ip, peerName, pubAttr)
                        activeInfoCallbacks.remove(this)
                        try {
                            manager.unregisterServiceInfoCallback(this)
                        } catch (_: Exception) {}
                    }

                    override fun onServiceLost() {}
                    override fun onServiceInfoCallbackUnregistered() {
                        activeInfoCallbacks.remove(this)
                    }
                }
                activeInfoCallbacks.add(cb)
                manager.registerServiceInfoCallback(service, resolveExecutor, cb)
            } else {
                manager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        Log.w(TAG, "mDNS resolve failed for ${info.serviceName}: $errorCode")
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val ip = info.host?.hostAddress ?: return
                        val nameAttr = info.attributes["name"]?.let { String(it, Charsets.UTF_8) }
                        val pubAttr = info.attributes["pub"]?.let { String(it, Charsets.UTF_8) }
                        val peerName = nameAttr?.ifBlank { null } ?: info.serviceName.removePrefix("P2P_")
                        onPeerResolved(ip, peerName, pubAttr)
                    }
                })
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error resolving NSD service", e)
        }
    }

    fun stop() {
        val manager = nsdManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val callbacks = activeInfoCallbacks.toList()
            activeInfoCallbacks.clear()
            for (cb in callbacks) {
                if (cb is NsdManager.ServiceInfoCallback) {
                    try {
                        manager.unregisterServiceInfoCallback(cb)
                    } catch (_: Exception) {}
                }
            }
        }
        discoveryListener?.let {
            try {
                manager.stopServiceDiscovery(it)
            } catch (_: Exception) {}
        }
        discoveryListener = null

        registrationListener?.let {
            try {
                manager.unregisterService(it)
            } catch (_: Exception) {}
        }
        registrationListener = null
        registeredServiceName = null
        _nsdStatus.value = "IDLE"
    }

    fun shutdown() {
        stop()
        try {
            resolveExecutor.shutdownNow()
        } catch (_: Exception) {}
    }

    companion object {
        private const val TAG = "NsdDiscoveryManager"
        private const val SERVICE_TYPE = "_p2pconnect._tcp."
        private const val SERVICE_TYPE_PREFIX = "_p2pconnect._tcp"
    }
}
