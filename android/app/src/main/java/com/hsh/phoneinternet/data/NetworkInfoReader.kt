package com.hsh.phoneinternet.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat

/**
 * 기기의 실제 회선을 읽는다(안드로이드 프레임워크 쪽).
 *
 * 판단 규칙 자체는 [NetworkWatch] 에 있고 여기서는 값만 옮긴다.
 * VPN(`TRANSPORT_VPN`)은 목록에서 빠지므로, 터널이 켜져 있어도 Wi-Fi/모바일을 본다.
 */
object NetworkInfoReader {

    /** `NetworkCapabilities` → [PhysicalNetwork]. 값이 없으면 null. */
    fun snapshot(capabilities: NetworkCapabilities?): PhysicalNetwork? {
        if (capabilities == null) return null
        val wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val cellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        return PhysicalNetwork(
            wifi = wifi,
            cellular = cellular,
            other = !wifi && !cellular,
            hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            vpn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
        )
    }

    /** 지금 방화벽이 봐야 할 회선. */
    fun read(context: Context): NetworkInfo {
        val cm = ContextCompat.getSystemService(context, ConnectivityManager::class.java)
            ?: return NetworkInfo.NONE
        return NetworkWatch.kindOf(physicalNetworks(cm).map { it.second })
    }

    /**
     * VPN을 뺀 실제 인터넷 회선들. 앞쪽이 우선순위(Wi-Fi 먼저).
     * `setUnderlyingNetworks` 에도 이 목록을 그대로 넘긴다.
     */
    fun physicalNetworks(cm: ConnectivityManager): List<Pair<Network, PhysicalNetwork>> {
        val networks = runCatching { cm.allNetworks }.getOrElse { emptyArray() }
        val found = networks.mapNotNull { network ->
            val snapshot = runCatching { snapshot(cm.getNetworkCapabilities(network)) }.getOrNull()
            if (snapshot == null || !NetworkWatch.isPhysicalInternet(snapshot)) {
                null
            } else {
                network to snapshot
            }
        }
        return found.sortedBy { if (it.second.wifi) 0 else 1 }
    }
}
