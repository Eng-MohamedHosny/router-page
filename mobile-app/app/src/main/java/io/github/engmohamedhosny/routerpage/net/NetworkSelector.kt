package io.github.engmohamedhosny.routerpage.net

import java.net.Inet6Address
import java.net.InetAddress

/**
 * Which network a target is dialled on (plan §3.5):
 *
 * 1. the one whose own prefix contains the target (the most specific wins);
 * 2. otherwise the one with a default route, for modems on a routed private subnet behind the
 *    router (192.168.100.1 behind 192.168.1.0/24);
 * 3. otherwise none: "no Wi-Fi/Ethernet".
 */
fun selectNetwork(target: InetAddress, networks: List<LanNetwork>): LanNetwork? {
    val onLink = networks.mapNotNull { network ->
        network.addresses.filter { it.contains(target) }.maxOfOrNull { it.length }?.let { network to it }
    }.maxByOrNull { it.second }
    if (onLink != null) return onLink.first
    return networks.firstOrNull { it.hasDefaultRoute(target is Inet6Address) }
}
