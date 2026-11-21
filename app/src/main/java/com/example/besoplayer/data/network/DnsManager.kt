package com.example.besoplayer.data.network

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DnsManager @Inject constructor(
    private val settingsManager: DnsSettingsManager
) : Dns {

    private var currentDns: Dns = Dns.SYSTEM
    private var lastProviderId: String? = null
    
    private val _isUsingFallback = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isUsingFallback: kotlinx.coroutines.flow.StateFlow<Boolean> = _isUsingFallback.asStateFlow()

    private val bootstrapClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .build()

    // Recherche chiffrée : adresses gardées 5 min, et en secours 1 h si le service ne répond pas
    // (util/MemoireAdresses, mesure du 21/11/2026 : une question à Cloudflare à chaque ouverture de vidéo).
    // Déclarée AVANT init : le réglage du service, lu en arrière-plan dès init, la vide.
    private val memoireAdresses = com.example.besoplayer.util.MemoireAdresses<InetAddress>()

    // Scope pour observer les changements de paramètres sans bloquer le thread de lookup
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())

    init {
        scope.launch {
            kotlinx.coroutines.flow.combine(
                settingsManager.selectedProvider,
                settingsManager.customProviders
            ) { providerId, customProviders ->
                updateDnsProvider(providerId, customProviders)
            }.collect {}
        }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        return try {
            val dns = currentDns
            val result = if (dns === Dns.SYSTEM) dns.lookup(hostname) else memoireAdresses.chercher(hostname) { dns.lookup(it) }
            _isUsingFallback.value = false
            // Sur TV, on préfère souvent l'IPv4 car l'IPv6 peut être capricieux sur certains réseaux/box
            result.filter { it is java.net.Inet4Address }.ifEmpty { result }
        } catch (e: Exception) {
            if (lastProviderId != DnsProvider.SYSTEM.name) {
                _isUsingFallback.value = true
            }
            // Fallback système en cas d'échec du DoH
            Dns.SYSTEM.lookup(hostname).filter { it is java.net.Inet4Address }.ifEmpty { Dns.SYSTEM.lookup(hostname) }
        }
    }

    private fun updateDnsProvider(providerId: String, customProviders: Set<String>) {
        if (providerId == lastProviderId) return
        
        android.util.Log.d("DnsManager", "Updating DNS provider to: $providerId")
        lastProviderId = providerId
        memoireAdresses.vider()

        if (providerId == DnsProvider.SYSTEM.name) {
            currentDns = Dns.SYSTEM
            return
        }

        var url: String? = null
        var ips: List<String> = emptyList()

        try {
            val provider = DnsProvider.valueOf(providerId)
            url = provider.url
            ips = when (provider) {
                DnsProvider.CLOUDFLARE -> listOf("1.1.1.1", "1.0.0.1")
                DnsProvider.GOOGLE -> listOf("8.8.8.8", "8.8.4.4")
                DnsProvider.DNSSB -> listOf("185.222.222.222", "45.11.45.11")
                DnsProvider.MULLVAD -> listOf("194.242.2.2", "193.19.225.248")
                DnsProvider.DNSFORGE -> listOf("176.9.93.198", "176.9.1.117")
                DnsProvider.BORTZMEYER -> listOf("193.0.0.198")
                else -> emptyList()
            }
        } catch (e: Exception) {
            if (customProviders.contains(providerId)) {
                url = when (providerId) {
                    "dot.sb" -> "https://doh.dns.sb/dns-query"
                    "dnsforge.de" -> "https://dnsforge.de/dns-query"
                    else -> "https://$providerId/dns-query"
                }
            }
        }

        if (url.isNullOrBlank()) {
            currentDns = Dns.SYSTEM
            return
        }

        currentDns = try {
            val builder = DnsOverHttps.Builder()
                .client(bootstrapClient)
                .url(url.toHttpUrl())
                .includeIPv6(false)
            
            if (ips.isNotEmpty()) {
                builder.bootstrapDnsHosts(ips.map { InetAddress.getByName(it) })
            }
            
            builder.build()
        } catch (e: Exception) {
            android.util.Log.e("DnsManager", "Failed to build DoH client", e)
            Dns.SYSTEM
        }
    }
}
