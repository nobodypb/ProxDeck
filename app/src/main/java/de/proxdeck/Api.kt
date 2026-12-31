package de.proxdeck

import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.*
import java.io.IOException
import java.util.concurrent.TimeUnit

fun origin(input: String): HttpUrl = serviceOrigin(input,8006)
internal fun backupOrigin(input:String):HttpUrl = serviceOrigin(input,8007)
private fun serviceOrigin(input:String,defaultPort:Int):HttpUrl {
    val raw = input.trim()
    val address = (if ("://" in raw) raw else "https://$raw").toHttpUrl()
    require(address.isHttps && address.encodedPath == "/" && address.query == null &&
        address.fragment == null && address.username.isEmpty() && address.password.isEmpty()) {
        "Nur HTTPS und Hostname mit optionalem Port, ohne Pfad oder Anmeldedaten."
    }
    return if (address.port == 443 && !raw.trimEnd('/').endsWith(":443"))
        address.newBuilder().port(defaultPort).build() else address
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
class Api @JvmOverloads constructor(val host: HttpUrl, val user: String, builder: OkHttpClient.Builder? = null, val fingerprint: String? = null, val pbs:Boolean=false) {
    val client = (builder ?: pinnedClient(host,fingerprint)).followRedirects(false).followSslRedirects(false)
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(45,TimeUnit.SECONDS)
        .eventListenerFactory { it.request().tag(TransportTrace::class.java) ?: EventListener.NONE }
        .retryOnConnectionFailure(false).pingInterval(20,TimeUnit.SECONDS).build()
    // Writes cannot safely be retried. Never reuse an idle
    // API socket for mutations, login or a terminal WebSocket upgrade.
    internal val writeClient by lazy {
        client.newBuilder().connectionPool(ConnectionPool(0,1,TimeUnit.SECONDS)).build()
    }
    @Volatile private var auth: Auth? = null
    @Volatile internal var stale=false
    @Volatile private var token:String?=null
    val tokenMode get()=token!=null
    internal fun setToken(secret:String) {
        require(user.matches(Regex("[^ @!:=]+@[^ @!:=]+![a-zA-Z0-9._-]+")) && secret.isNotBlank() &&
            (user+secret).all { it.code in 33..126 }) {"Token-ID und Geheimnis prüfen."}
        token=if(pbs)"PBSAPIToken=$user:$secret" else "PVEAPIToken=$user=$secret"
    }
    private fun cookieHeader(ticket:String)=if(pbs)"PBSAuthCookie="+java.net.URLEncoder.encode(ticket,"UTF-8") else "PVEAuthCookie=$ticket"
    val cookie get() = cookieHeader(checkNotNull(auth).ticket)
    fun url(path: String, params: Map<String,String> = emptyMap()): HttpUrl {
        require(path.startsWith('/'))
        return host.newBuilder().encodedPath("/api2/json$path").apply {
            params.forEach { (k,v) -> addQueryParameter(k,v) }
        }.build()
    }

    suspend fun login(password: String, otp: String = "") = loginWithFactor(password,otp,"totp")
    suspend fun loginWithFactor(password:String,otp:String,method:String) {
        val prefix=if(pbs)"PBS:" else "PVE:"
        val fields = mapOf("username" to user, "password" to password)
        var data = request("/access/ticket","POST",fields) as JSONObject
        if (data.getString("ticket").startsWith(prefix+"!tfa!")) {
            data = request("/access/ticket","POST",fields + mapOf(
                "password" to secondFactor(method,otp), "tfa-challenge" to data.getString("ticket"))) as JSONObject
        }
        val ticket = data.getString("ticket")
        require(ticket.startsWith(prefix) && !ticket.startsWith(prefix+"!tfa!")) { "Anmeldung unvollständig" }
        auth = Auth(ticket, data.getString("CSRFPreventionToken"))
    }
    suspend fun renew() { if(!tokenMode) login(checkNotNull(auth).ticket) }
    internal fun peer(url:HttpUrl,pin:String)=Api(url,user,fingerprint=pin,pbs=pbs).also {
        it.auth=auth
        it.token=token
    }
    internal fun authorize(req:Request.Builder):Request.Builder=token?.let {req.header("Authorization",it)} ?: req.header("Cookie",cookie)

    suspend fun request(path: String, method: String = "GET", fields: Map<String,String> = emptyMap(),
                        upload: RequestBody? = null): Any? = exchange(path,method,fields,upload,false)

    internal suspend fun network(path:String)=exchange(path,"GET",emptyMap(),null,true) as JSONObject

    private suspend fun exchange(path:String,method:String,fields:Map<String,String>,upload:RequestBody?,envelope:Boolean):Any? =
        withContext(Dispatchers.IO) {
        check(!stale || method=="GET" || path=="/access/ticket") {"Keine aktuellen Clusterdaten. Bitte Verbindung abwarten."}
        val form = method in listOf("POST","PUT")
        val body = if (form) upload ?: FormBody.Builder().apply {
            fields.forEach { (k,v) -> add(k,v) }
        }.build() else null
        val req = Request.Builder().url(url(path,if (form) emptyMap() else fields)).method(method,body)
        token?.let {req.header("Authorization",it)}
        auth?.let {
            req.header("Cookie",cookieHeader(it.ticket))
            if (method != "GET") req.header("CSRFPreventionToken",it.csrf)
        }
        val id=TransportTrace.nextId()
        val operation=operationName(path)
        val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(55)
        var attempt=1
        while (true) {
            ensureActive()
            val trace=TransportTrace(id,attempt)
            req.tag(TransportTrace::class.java,trace)
            val transport=when {
                method!="GET" -> writeClient
                attempt==1 -> client
                else -> client.newBuilder().connectionPool(ConnectionPool(0,1,TimeUnit.SECONDS)).build()
            }
            val call=transport.newCall(req.build())
            if (method=="GET") call.timeout().deadlineNanoTime(deadline)
            try {
                val value=call.execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (!res.isSuccessful) throw ApiError(res.code,
                        "HTTP ${res.code} ${res.message} " + (json?.optJSONObject("errors")?.toString()
                            ?: json?.optString("message").orEmpty()).take(500))
                    require(json != null && json.has("data")) { "Ungültige Proxmox-Antwort" }
                    Diagnostics.event("$method $operation HTTP_${res.code} ${trace.summary()}")
                    if(envelope) json else json.opt("data")
                }
                return@withContext value
            } catch (e: Exception) {
                val retry=attempt==1 && method=="GET" && trace.staleRead(e) && isActive &&
                    !call.isCanceled() && System.nanoTime()<deadline
                Diagnostics.event("$method $operation ${failureType(e)} ${trace.summary()} retry=$retry")
                if (method!="GET" && operation !in setOf("AUTH","TERM_PROXY") && trace.uncertainWrite(e)) {
                    throw IOException("Ergebnis unklar (${failureType(e)}). Vor erneutem Ausführen Tasks und aktuellen Zustand prüfen.", e)
                }
                if (!retry) throw e
                attempt++
            }
        }
    }
    fun close() {
        token=null
        auth = null
        // Conscrypt can write a TLS close_notify even on an idle socket.
        // Cleanup must outlive the UI scope that initiated logout.
        Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable {
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
        })
    }
}
