package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.signin.PinControl

/**
 * The proxy holds one pin per router address. Two sessions may sign in to the same address at once,
 * so the pin goes only when the last of them is done.
 */
class SharedPin(private val proxy: PinControl) : PinControl {
    private val armed = HashMap<Pair<String, Int>, Int>()

    override fun arm(ip: String, port: Int, certSha256: ByteArray) {
        proxy.arm(ip, port, certSha256)
        armed[ip to port] = (armed[ip to port] ?: 0) + 1
    }

    override fun disarm(ip: String, port: Int) {
        val left = (armed[ip to port] ?: 0) - 1
        if (left > 0) {
            armed[ip to port] = left
        } else {
            armed.remove(ip to port)
            proxy.disarm(ip, port)
        }
    }
}
