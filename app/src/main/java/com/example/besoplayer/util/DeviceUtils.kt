package com.example.besoplayer.util

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration

object DeviceUtils {
    fun isTv(context: Context, tvModeOverride: String = "system"): Boolean {
        if (tvModeOverride == "forced_tv") return true
        if (tvModeOverride == "forced_mobile") return false
        
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        val isTvMode = uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        
        // Détection alternative pour les box Android qui se déclarent comme mobiles
        val hasLeanback = context.packageManager.hasSystemFeature("android.software.leanback")
        val isAndroidTv = context.packageManager.hasSystemFeature("android.hardware.type.television")
        
        // Si l'appareil n'a pas d'écran tactile, c'est probablement une TV/Box
        val noTouch = !context.packageManager.hasSystemFeature("android.hardware.touchscreen")

        // Détection par le modèle ou le fabricant (utile pour Sony, Philips, etc.)
        val model = android.os.Build.MODEL.lowercase()
        val manufacturer = android.os.Build.MANUFACTURER.lowercase()
        val brand = android.os.Build.BRAND.lowercase()
        val isTvBrand = manufacturer.contains("sony") || manufacturer.contains("philips") || 
                        brand.contains("sony") || model.contains("tv") || model.contains("bravia")

        val result = isTvMode || hasLeanback || isAndroidTv || noTouch || isTvBrand
        
        android.util.Log.d("DeviceUtils", "isTv check: mode=$isTvMode, leanback=$hasLeanback, noTouch=$noTouch, brand=$isTvBrand -> RESULT=$result")
        
        return result
    }

    fun getMacAddressFromIp(ipAddress: String): String? {
        var br: java.io.BufferedReader? = null
        try {
            br = java.io.BufferedReader(java.io.FileReader("/proc/net/arp"))
            br.readLine() // skip header
            var line = br.readLine()
            while (line != null) {
                val parts = line.split("\\s+".toRegex())
                if (parts.size >= 4) {
                    val ip = parts[0]
                    val mac = parts[3]
                    if (ip == ipAddress && mac.matches("..:..:..:..:..:..".toRegex()) && mac != "00:00:00:00:00:00") {
                        return mac.uppercase()
                    }
                }
                line = br.readLine()
            }
        } catch (e: Exception) {
            android.util.Log.e("DeviceUtils", "Erreur lecture ARP: ${e.message}")
        } finally {
            try {
                br?.close()
            } catch (e: Exception) {}
        }
        return null
    }

    fun getLocalIpAddress(): String? {
        try {
            val interfaces = java.net.NetworkInterface.getNetworkInterfaces()
            val list = mutableListOf<String>()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                // Ignorer les interfaces virtuelles de VPN ou docker si possible
                if (networkInterface.isLoopback || !networkInterface.isUp) continue
                
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is java.net.Inet4Address) {
                        val ip = address.hostAddress ?: continue
                        // Priorité absolue au Wi-Fi et Ethernet
                        if (networkInterface.name.contains("wlan") || networkInterface.name.contains("eth")) {
                            android.util.Log.d("DeviceUtils", "Selected IP: $ip (Interface: ${networkInterface.name})")
                            return ip
                        }
                        list.add(ip)
                    }
                }
            }
            // Si wlan/eth non trouvé, on prend le premier de la liste (souvent le cas sur les box)
            return list.firstOrNull()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    fun getLocalMacAddress(): String? {
        // Tentative 1 : Via les interfaces réseau classiques
        try {
            val interfaces = java.net.NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (nif.name.contains("wlan") || nif.name.contains("eth")) {
                    val macBytes = nif.hardwareAddress
                    if (macBytes != null && macBytes.isNotEmpty()) {
                        val mac = macBytes.joinToString(":") { String.format("%02X", it) }
                        if (mac != "02:00:00:00:00:00") return mac
                    }
                }
            }
        } catch (e: Exception) {}

        // Tentative 2 : Lecture directe dans le système (plus robuste sur Android TV)
        val files = listOf("/sys/class/net/wlan0/address", "/sys/class/net/eth0/address", "/sys/class/net/eth1/address")
        for (path in files) {
            try {
                val mac = java.io.File(path).readText().trim().uppercase()
                if (mac.matches("..:..:..:..:..:..".toRegex()) && mac != "02:00:00:00:00:00") {
                    return mac
                }
            } catch (e: Exception) {}
        }
        return null
    }

    fun sendWakeOnLan(macAddress: String, ipAddress: String = "255.255.255.255") {
        try {
            val cleanMac = macAddress.replace(":", "").replace("-", "")
            val macBytes = ByteArray(6)
            for (i in 0 until 6) {
                macBytes[i] = cleanMac.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }

            val bytes = ByteArray(6 + 16 * 6)
            for (i in 0 until 6) bytes[i] = 0xff.toByte()
            for (i in 1 until 17) System.arraycopy(macBytes, 0, bytes, i * 6, 6)

            val socket = java.net.DatagramSocket()
            socket.broadcast = true
            
            // Envoyer 3 fois sur les ports 7 et 9 pour maximiser les chances de réveil
            val targetIps = listOf(ipAddress, "255.255.255.255")
            val targetPorts = listOf(7, 9)
            
            for (ip in targetIps) {
                val address = java.net.InetAddress.getByName(ip)
                for (port in targetPorts) {
                    val packet = java.net.DatagramPacket(bytes, bytes.size, address, port)
                    repeat(3) { 
                        socket.send(packet)
                        Thread.sleep(20) 
                    }
                }
            }
            socket.close()
            android.util.Log.d("DeviceUtils", "Wake-on-LAN multi-port envoyé avec succès à $macAddress")
        } catch (e: Exception) {
            android.util.Log.e("DeviceUtils", "Erreur envoi Magic Packet WOL: ${e.message}")
        }
    }
}
