package com.example.vpn.ssh

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress

data class DetectedDnsResult(
  val dnsIp: String?,
  val transportLabel: String = "",
)

object SystemDnsDetector {

  fun detectSystemDns(context: Context): DetectedDnsResult {
    return runCatching {
        val cm =
          context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return DetectedDnsResult(null)

        val candidates = buildList {
          cm.activeNetwork?.let { add(it) }
          @Suppress("DEPRECATION")
          cm.allNetworks.forEach { network ->
            if (network !in this) add(network)
          }
        }

        // First pass: prefer active/non-VPN physical networks (SIM cellular, Wi-Fi, Ethernet)
        for (network in candidates) {
          val caps = cm.getNetworkCapabilities(network) ?: continue
          if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
          if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
          val props = cm.getLinkProperties(network) ?: continue
          val bestIp = selectPreferredDnsIp(props.dnsServers)
          if (bestIp != null) {
            val label =
              when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "SIM"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "System"
              }
            return DetectedDnsResult(dnsIp = bestIp, transportLabel = label)
          }
        }

        // Second pass: non-VPN networks even if NET_CAPABILITY_INTERNET isn't reported
        for (network in candidates) {
          val caps = cm.getNetworkCapabilities(network)
          if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) continue
          val props = cm.getLinkProperties(network) ?: continue
          val bestIp = selectPreferredDnsIp(props.dnsServers)
          if (bestIp != null) {
            return DetectedDnsResult(dnsIp = bestIp, transportLabel = "System")
          }
        }

        DetectedDnsResult(null)
      }
      .getOrDefault(DetectedDnsResult(null))
  }

  fun selectPreferredDnsIp(dnsServers: List<InetAddress>): String? {
    val cleanAddresses =
      dnsServers.mapNotNull { addr ->
        val raw = addr.hostAddress?.substringBefore('%')?.trim().orEmpty()
        if (raw.isEmpty() || raw == "0.0.0.0" || raw == "::") null else (addr to raw)
      }
    val ipv4 = cleanAddresses.firstOrNull { (addr, _) -> addr is Inet4Address }?.second
    return ipv4 ?: cleanAddresses.firstOrNull()?.second
  }
}
