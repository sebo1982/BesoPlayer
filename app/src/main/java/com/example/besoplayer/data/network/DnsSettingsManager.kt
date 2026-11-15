package com.example.besoplayer.data.network

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "dns_settings")

enum class DnsProvider(val displayName: String, val url: String?) {
    SYSTEM("Système (Défaut)", null),
    CLOUDFLARE("Cloudflare", "https://cloudflare-dns.com/dns-query"),
    GOOGLE("Google DNS", "https://dns.google/dns-query"),
    DNSSB("DNS.SB", "https://doh.dns.sb/dns-query"),
    DNSFORGE("DNSForge.de", "https://dnsforge.de/dns-query"),
    BORTZMEYER("Bortzmeyer", "https://doh.bortzmeyer.fr/dns-query"),
    MULLVAD("Mullvad", "https://dns.mullvad.net/dns-query")
}

@Singleton
class DnsSettingsManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val SELECTED_PROVIDER_KEY = stringPreferencesKey("selected_provider")
    private val CUSTOM_PROVIDERS_KEY = stringSetPreferencesKey("custom_providers")
    private val HIDDEN_PROVIDERS_KEY = stringSetPreferencesKey("hidden_providers")

    val selectedProvider: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[SELECTED_PROVIDER_KEY] ?: DnsProvider.SYSTEM.name
    }

    val customProviders: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[CUSTOM_PROVIDERS_KEY] ?: emptySet()
    }

    val hiddenProviders: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[HIDDEN_PROVIDERS_KEY] ?: emptySet()
    }

    suspend fun setSelectedProvider(id: String) {
        context.dataStore.edit { it[SELECTED_PROVIDER_KEY] = id }
    }

    suspend fun addCustomProvider(hostname: String) {
        val cleanHostname = hostname.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore("/")
        if (cleanHostname.isNotBlank()) {
            context.dataStore.edit { prefs ->
                val current = prefs[CUSTOM_PROVIDERS_KEY] ?: emptySet()
                prefs[CUSTOM_PROVIDERS_KEY] = current + cleanHostname
                
                // Si on ajoute un hostname qui était caché (ex: Cloudflare), on le réaffiche
                val hidden = prefs[HIDDEN_PROVIDERS_KEY] ?: emptySet()
                if (hidden.contains(cleanHostname)) {
                    prefs[HIDDEN_PROVIDERS_KEY] = hidden - cleanHostname
                }
            }
        }
    }

    suspend fun removeCustomProvider(id: String) {
        context.dataStore.edit { prefs ->
            // 1. Retirer des custom si présent
            val currentCustom = prefs[CUSTOM_PROVIDERS_KEY] ?: emptySet()
            if (currentCustom.contains(id)) {
                prefs[CUSTOM_PROVIDERS_KEY] = currentCustom - id
            } else {
                // 2. Sinon c'est un provider par défaut, on le cache
                val currentHidden = prefs[HIDDEN_PROVIDERS_KEY] ?: emptySet()
                prefs[HIDDEN_PROVIDERS_KEY] = currentHidden + id
            }

            // Si c'était le sélectionné, on repasse en SYSTEM
            if (prefs[SELECTED_PROVIDER_KEY] == id) {
                prefs[SELECTED_PROVIDER_KEY] = DnsProvider.SYSTEM.name
            }
        }
    }

    suspend fun resetDnsToDefaults() {
        context.dataStore.edit { prefs ->
            prefs[HIDDEN_PROVIDERS_KEY] = emptySet()
            prefs[CUSTOM_PROVIDERS_KEY] = emptySet()
            prefs[SELECTED_PROVIDER_KEY] = DnsProvider.SYSTEM.name
        }
    }
}
