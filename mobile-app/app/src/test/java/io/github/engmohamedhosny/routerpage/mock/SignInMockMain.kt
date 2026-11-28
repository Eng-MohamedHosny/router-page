package io.github.engmohamedhosny.routerpage.mock

/**
 * Runs only the sign-in mocks, for the instrumented tests (`tools`-free, no gradle task needed):
 *
 *   java -cp <build/mock-router/classpath.txt> io.github.engmohamedhosny.routerpage.mock.SignInMockMainKt
 */
fun main() {
    val mocks = SignInMocks(log = ::println)
    println("sign-in mocks up: control ${mocks.controlPort}")
    Thread.currentThread().join()
}
