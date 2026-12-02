package com.fourteenzones.serveeasy.core.data.config

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Runtime environment configuration supplied by the `:app` module per build variant (`mock` vs `staging`).
 *
 * In the `mock` flavor, [MockApiServer] binds to an ephemeral localhost port on startup and updates
 * [setRuntimeBaseUrls] so both Retrofit/OkHttp and the embedded Flutter module talk to the exact
 * same local HTTP + WebSocket server.
 */
class EnvironmentConfig(
    initialBaseUrl: String,
    initialWebSocketUrl: String,
    val isMockBuild: Boolean,
    val isDebugBuild: Boolean,
) {
    private val baseUrlRef = AtomicReference(ensureTrailingSlash(initialBaseUrl))
    private val wsUrlRef = AtomicReference(initialWebSocketUrl)
    private val runtimeReadyLatch = CountDownLatch(if (isMockBuild) 1 else 0)

    val baseUrl: String
        get() = baseUrlRef.get()

    val webSocketUrl: String
        get() = wsUrlRef.get()

    fun setRuntimeBaseUrls(
        httpBaseUrl: String,
        webSocketUrl: String,
    ) {
        baseUrlRef.set(ensureTrailingSlash(httpBaseUrl))
        wsUrlRef.set(webSocketUrl)
        runtimeReadyLatch.countDown()
    }

    /**
     * Suspends/waits on background network threads until [MockApiServer] has bound its port
     * on cold start, preventing premature connection failures on app restart.
     */
    fun awaitRuntimeReady(timeoutMillis: Long = 3_000L) {
        if (runtimeReadyLatch.count > 0) {
            runCatching { runtimeReadyLatch.await(timeoutMillis, TimeUnit.MILLISECONDS) }
        }
    }

    private fun ensureTrailingSlash(url: String): String = if (url.endsWith("/")) url else "$url/"
}
