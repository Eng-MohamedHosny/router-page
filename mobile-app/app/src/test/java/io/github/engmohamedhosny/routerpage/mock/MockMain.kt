package io.github.engmohamedhosny.routerpage.mock

/**
 * Runs the mock routers on the dev PC. They bind 127.0.0.1 only; an emulator reaches them at
 * 10.0.2.2, which is why the pages build their links from the Host header.
 *
 *   ./gradlew mockRouter        (ports 18080 http, 18443 https, 18444 TLS 1.0, 18445 3DES)
 */
fun main() {
    val router = MockRouter(MockPorts(http = 18080, https = 18443, tls = 18444, tripleDes = 18445), log = ::println)
    println("mock routers up: ${router.ports}")
    Thread.currentThread().join()
}
