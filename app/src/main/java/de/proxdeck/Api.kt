package de.proxdeck

import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.*
import java.io.IOException
import java.util.concurrent.TimeUnit

fun origin(input: String): HttpUrl {
    val raw = input.trim()
    val address = (if ("://" in raw) raw else "https://$raw").toHttpUrl()
    require(address.isHttps && address.encodedPath == "/" && address.query == null &&
        address.fragment == null && address.username.isEmpty() && address.password.isEmpty()) {
        "Nur HTTPS und Hostname mit optionalem Port, ohne Pfad oder Anmeldedaten."
    }
    return if (address.port == 443 && !raw.trimEnd('/').endsWith(":443"))
        address.newBuilder().port(8006).build() else address
}

fun String.segment() = HttpUrl.Builder().scheme("https").host("localhost")
    .addPathSegment(this).build().encodedPath.drop(1).replace(":", "%3A")
fun Any?.rows() = (this as? JSONArray)?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()
fun JSONObject.str(key: String) = if (isNull(key)) "" else optString(key)
val JSONObject.node get() = str("node")
val JSONObject.kind get() = str("type")
val JSONObject.guest get() = kind in listOf("lxc","qemu")
val JSONObject.base get() = "/nodes/${node.segment()}" + when {
    guest -> "/$kind/${getInt("vmid")}"
    kind == "storage" -> "/storage/${str("storage").segment()}"
    else -> ""
}
class ApiError(val code: Int, message: String): IOException(message)
data class Auth(val ticket: String, val csrf: String)
class Api(val host: HttpUrl, val user: String, builder: OkHttpClient.Builder? = null, val fingerprint: String? = null) {
    val client = (builder ?: pinnedClient(host,fingerprint)).followRedirects(false).followSslRedirects(false)
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(45,TimeUnit.SECONDS)
        .eventListenerFactory { it.request().tag(TransportTrace::class.java) ?: EventListener.NONE }
        .retryOnConnectionFailure(false).pingInterval(20,TimeUnit.SECONDS).build()
    @Volatile private var auth: Auth? = null
    val cookie get() = "PVEAuthCookie=" + checkNotNull(auth).ticket
    fun url(path: String, params: Map<String,String> = emptyMap()): HttpUrl {
        require(path.startsWith('/'))
        return host.newBuilder().encodedPath("/api2/json$path").apply {
            params.forEach { (k,v) -> addQueryParameter(k,v) }
        }.build()
    }

    suspend fun login(password: String, otp: String = "") {
        val fields = mapOf("username" to user, "password" to password)
        var data = request("/access/ticket","POST",fields) as JSONObject
        if (data.getString("ticket").startsWith("PVE:!tfa!")) {
            require(otp.matches(Regex("[0-9]{6,8}"))) { "Aktuellen TOTP-Code eingeben." }
            data = request("/access/ticket","POST",fields + mapOf(
                "password" to "totp:$otp", "tfa-challenge" to data.getString("ticket"))) as JSONObject
        }
        val ticket = data.getString("ticket")
        require(ticket.startsWith("PVE:") && !ticket.startsWith("PVE:!tfa!")) { "Anmeldung unvollständig" }
        auth = Auth(ticket, data.getString("CSRFPreventionToken"))
    }
    suspend fun renew() = login(checkNotNull(auth).ticket)

    suspend fun request(path: String, method: String = "GET", fields: Map<String,String> = emptyMap(),
                        upload: RequestBody? = null): Any? = withContext(Dispatchers.IO) {
        val form = method in listOf("POST","PUT")
        val body = if (form) upload ?: FormBody.Builder().apply {
            fields.forEach { (k,v) -> add(k,v) }
        }.build() else null
        val req = Request.Builder().url(url(path,if (form) emptyMap() else fields)).method(method,body)
        auth?.let {
            req.header("Cookie","PVEAuthCookie=" + it.ticket)
            if (method != "GET") req.header("CSRFPreventionToken",it.csrf)
        }
        val trace = TransportTrace()
        val operation = operationName(path)
        req.tag(TransportTrace::class.java,trace)
        try {
            client.newCall(req.build()).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!res.isSuccessful) throw ApiError(res.code,
                    "HTTP ${res.code} ${res.message} " + (json?.optJSONObject("errors")?.toString()
                        ?: json?.optString("message").orEmpty()).take(500))
                require(json != null && json.has("data")) { "Ungültige Proxmox-Antwort" }
                Diagnostics.event("$method $operation HTTP_${res.code} ${trace.summary()}")
                json.opt("data")
            }
        } catch (e: Exception) {
            Diagnostics.event("$method $operation ${failureType(e)} ${trace.summary()}")
            throw e
        }
    }
    fun close() {
        auth = null
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }
}
