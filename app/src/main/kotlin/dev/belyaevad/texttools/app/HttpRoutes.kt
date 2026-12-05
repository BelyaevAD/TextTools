package dev.belyaevad.texttools.app

import dev.belyaevad.texttools.domain.AppException
import dev.belyaevad.texttools.domain.ErrorReason
import dev.belyaevad.texttools.domain.isLoopback
import dev.belyaevad.texttools.domain.normalizeProxy
import dev.belyaevad.texttools.platform.win.SecretSlot
import dev.belyaevad.texttools.platform.win.SecretStoreException
import dev.belyaevad.texttools.platform.win.UserSecrets
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Duration

// shortcut: 180s with no response bytes, raise when a slow model still times out.
private val CHAT_READ_TIMEOUT: Duration = Duration.ofSeconds(180)

// Port 0 is refused by OkHttp before any DNS lookup or connect.
private val DEAD_ROUTE = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("localhost", 0))

internal fun directClient(secrets: UserSecrets): HttpClient =
    HttpClient(OkHttp) {
        engine {
            config {
                guardRoutes(this, { readProxy(secrets) }, direct = true)
                readTimeout(CHAT_READ_TIMEOUT)
            }
        }
    }

/** [proxyText] is read when a call is made. The value is not logged. [dns] is replaced only by tests. */
internal fun proxiedClient(
    proxyText: () -> String,
    dns: Dns = Dns.SYSTEM,
): HttpClient =
    HttpClient(OkHttp) {
        engine {
            config {
                dns(dns)
                guardRoutes(this, proxyText, direct = false)
                proxyAuthenticator(SecretProxyAuthenticator(proxyText))
                readTimeout(CHAT_READ_TIMEOUT)
            }
        }
    }

/**
 * Both clients choose their route here, so no caller can reach the network around an unreadable or bad proxy.
 * [proxyText] returns the stored proxy text and throws [AppException] when it cannot be read.
 */
internal fun guardRoutes(
    builder: OkHttpClient.Builder,
    proxyText: () -> String,
    direct: Boolean,
) {
    builder.addInterceptor(RouteGuard(proxyText, direct))
    builder.proxySelector(GuardedProxySelector(proxyText, direct))
}

/** Fails the call at once with the reason in the cause chain, before OkHttp plans any route. */
private class RouteGuard(
    private val proxyText: () -> String,
    private val direct: Boolean,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val uri = chain.request().url.toUri()
        // OkHttp skips the ProxySelector and connects directly when java.net.URI cannot read the host (e.g. "my_host").
        if (!direct && uri.host == null) throw IOException("proxy route refused", AppException(ErrorReason.INVALID_URL))
        try {
            route(proxyText, direct, uri)
        } catch (e: IllegalArgumentException) {
            throw IOException("proxy route refused", e as? AppException ?: AppException(ErrorReason.INVALID_PROXY, cause = e))
        }
        return chain.proceed(chain.request())
    }
}

/**
 * Backstop behind [RouteGuard]. select() must not throw: OkHttp reads an IllegalArgumentException as "no proxy",
 * and any other throw makes it retry route planning forever. A refused route is a proxy that cannot connect.
 */
private class GuardedProxySelector(
    private val proxyText: () -> String,
    private val direct: Boolean,
) : ProxySelector() {
    override fun select(uri: URI?): List<Proxy> =
        try {
            listOf(route(proxyText, direct, uri))
        } catch (_: IllegalArgumentException) {
            listOf(DEAD_ROUTE)
        }

    override fun connectFailed(
        uri: URI?,
        sa: SocketAddress?,
        ioe: IOException?,
    ) = Unit
}

private class SecretProxyAuthenticator(
    private val proxyText: () -> String,
) : Authenticator {
    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        val endpoint = if (response.request.header("Proxy-Authorization") == null) proxyEndpoint(proxyText()) else null
        val username = endpoint?.username
        val password = endpoint?.password
        return if (username != null && password != null) {
            val credential = Credentials.basic(username, password, StandardCharsets.UTF_8)
            response.request
                .newBuilder()
                .header("Proxy-Authorization", credential)
                .build()
        } else {
            null
        }
    }
}

private class ProxyEndpoint(
    val proxy: Proxy,
    val username: String?,
    val password: String?,
)

/** The stored proxy text. A proxy file that cannot be decrypted is an error, never "no proxy". */
internal fun readProxy(secrets: UserSecrets): String =
    try {
        secrets.get(SecretSlot.ProxyUrl)?.trim().orEmpty()
    } catch (e: SecretStoreException) {
        throw AppException(ErrorReason.SECRET_STORE_UNAVAILABLE, cause = e)
    }

/** A direct route is refused while a saved proxy cannot be read. Loopback never leaves the machine. */
private fun route(
    proxyText: () -> String,
    direct: Boolean,
    uri: URI?,
): Proxy {
    if (!direct) {
        val proxy = proxyEndpoint(proxyText()).proxy
        // Callers pick this client only while a proxy is in force, so an empty one must not mean "direct".
        if (proxy == Proxy.NO_PROXY) badProxy()
        return proxy
    }
    if (uri == null || !isLoopback(uri.toString())) proxyText()
    return Proxy.NO_PROXY
}

private fun proxyEndpoint(raw: String): ProxyEndpoint {
    val value =
        if (raw.isEmpty()) {
            ""
        } else {
            try {
                normalizeProxy(raw)
            } catch (_: IllegalArgumentException) {
                badProxy()
            }
        }
    return if (value.isEmpty()) {
        ProxyEndpoint(Proxy.NO_PROXY, null, null)
    } else {
        buildProxyEndpoint(value)
    }
}

private fun buildProxyEndpoint(value: String): ProxyEndpoint {
    val uri =
        try {
            URI.create(value)
        } catch (_: IllegalArgumentException) {
            badProxy()
        }
    val host = uri.host ?: badProxy()
    val scheme = uri.scheme?.lowercase().orEmpty()
    val port = if (uri.port != -1) uri.port else defaultProxyPort(scheme)
    if (port == -1) badProxy()
    val type = if (scheme.startsWith("socks")) Proxy.Type.SOCKS else Proxy.Type.HTTP
    val proxy = Proxy(type, InetSocketAddress.createUnresolved(host, port))
    val decoded = decodeUserInfo(uri.rawUserInfo)
    return ProxyEndpoint(proxy, decoded?.first, decoded?.second)
}

private fun badProxy(): Nothing = throw AppException(ErrorReason.INVALID_PROXY)

private fun decodeUserInfo(info: String?): Pair<String, String>? {
    if (info.isNullOrEmpty()) return null
    val separator = info.indexOf(':')
    val user = if (separator < 0) info else info.substring(0, separator)
    val password = if (separator < 0) "" else info.substring(separator + 1)
    return try {
        URLDecoder.decode(user, StandardCharsets.UTF_8) to URLDecoder.decode(password, StandardCharsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun defaultProxyPort(scheme: String): Int =
    when (scheme) {
        "http" -> 80
        "https" -> 443
        "socks", "socks4", "socks4a", "socks5", "socks5h" -> 1080
        else -> -1
    }
