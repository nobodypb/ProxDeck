package de.proxdeck

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

fun X509Certificate.sha256(): String =
    MessageDigest.getInstance("SHA-256").digest(encoded).joinToString(":") { "%02X".format(it) }

class ReviewCertificate(val server: HttpUrl, val leaf: X509Certificate, val previous: String?) :
    CertificateException("Serverzertifikat prüfen")

// Each client belongs to one origin. Keep OkHttp's default hostname verifier enabled.
// The first handshake fails before any HTTP request, including the login form, can be sent.
private class ServerTrust(private val server: HttpUrl, private val expected: String?) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException("Serverzertifikat fehlt")
        leaf.checkValidity()
        if (leaf.sha256() != expected) throw ReviewCertificate(server,leaf,expected)
    }
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
        throw CertificateException("Keine Clientzertifikate")
    }
    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
}

fun pinnedClient(server: HttpUrl, expected: String?): OkHttpClient.Builder {
    val trust = ServerTrust(server,expected)
    val context = SSLContext.getInstance("TLS").apply { init(null,arrayOf(trust),null) }
    return OkHttpClient.Builder().sslSocketFactory(context.socketFactory,trust)
        .addInterceptor { chain ->
            val url = chain.request().url
            check(url.isHttps && url.host == server.host && url.port == server.port) { "Fremder Server" }
            chain.proceed(chain.request())
        }
}

fun Throwable.review(): ReviewCertificate? =
    generateSequence(this) { it.cause }.take(12).filterIsInstance<ReviewCertificate>().firstOrNull()
