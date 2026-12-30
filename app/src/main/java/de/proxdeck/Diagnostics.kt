package de.proxdeck

import okhttp3.*
import java.io.*
import java.net.*
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.time.Instant
import java.util.concurrent.Executors
import javax.net.ssl.*
import kotlinx.coroutines.*

internal fun failureType(error: Throwable): String {
    val causes = generateSequence(error) { it.cause }.take(12).toList()
    val review = error.review()
    return when {
        review != null -> if (review.previous == null) "CERT_REVIEW" else "CERT_CHANGED"
        causes.any { it is CertificateExpiredException } -> "CERT_EXPIRED"
        causes.any { it is CertificateNotYetValidException } -> "CERT_NOT_YET_VALID"
        causes.any { it is SSLPeerUnverifiedException } -> "TLS_IDENTITY"
        causes.any { it is UnknownHostException } -> "DNS"
        causes.any { it is SocketTimeoutException } -> "TIMEOUT"
        causes.any { it is NoRouteToHostException } -> "NO_ROUTE"
        causes.any { it is ConnectException } -> "CONNECT"
        causes.any { it is EOFException } -> "EOF"
        causes.any { it is SSLException } -> "TLS"
        causes.any { it is SocketException } -> "SOCKET"
        error is ApiError -> "HTTP_${error.code}"
        error is ProtocolException -> "PROTOCOL"
        error is InterruptedIOException -> "INTERRUPTED"
        error is IOException -> "IO"
        error is CancellationException -> "CANCELLED"
        else -> "INVALID_RESPONSE"
    }
}

// Never write raw request paths, headers, payloads, exception messages or terminal data.
internal fun operationName(path: String) = when (path) {
    "/access/ticket" -> "AUTH"
    "/cluster/status" -> "CLUSTER"
    "/cluster/resources" -> "RESOURCES"
    "/cluster/tasks" -> "TASKS"
    else -> when {
        path.endsWith("/termproxy") -> "TERM_PROXY"
        path.endsWith("/upload") -> "UPLOAD"
        path.startsWith("/nodes/") -> "NODE_API"
        path.startsWith("/cluster/") -> "CLUSTER_API"
        else -> "OTHER_API"
    }
}

internal class TransportTrace(private val requestId:Long,private val attempt:Int) : EventListener() {
    private class State(val id:Long,var users:Int=0,var released:Long=0)
    companion object {
        private val counter=java.util.concurrent.atomic.AtomicLong()
        private val connections=java.util.WeakHashMap<Connection,State>()
        fun nextId()=counter.incrementAndGet()
    }
    private var connectionId=0L
    private var idleMillis=-1L
    private var protocol="unknown"
    fun uncertainWrite(error:Exception) = phase in setOf("WAIT","BODY") &&
        (error is ApiError && error.code in setOf(502,503,504,596) ||
            error is IOException && error !is ApiError && error !is SSLException)
    fun staleRead(error:Exception) = mode=="pooled" && phase=="WAIT" &&
        failureType(error)=="EOF" && error is IOException && error !is javax.net.ssl.SSLException

    private val start = System.nanoTime()
    private var phase = "START"
    private var mode = "unknown"
    override fun dnsStart(call: Call, domainName: String) { phase = "DNS" }
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        phase = "TCP"
        mode = if (inetSocketAddress.address is Inet6Address) "new6" else "new4"
    }
    override fun secureConnectStart(call: Call) { phase = "TLS" }
    override fun connectionAcquired(call: Call, connection: Connection) {
        synchronized(connections) {
            val state=connections.getOrPut(connection) { State(nextId()) }
            connectionId=state.id
            if (state.users==0 && state.released!=0L) idleMillis=(System.nanoTime()-state.released)/1_000_000
            state.users++
        }
        protocol=connection.protocol().toString()
        if (mode == "unknown") mode = "pooled"
        phase = "SEND"
    }
    override fun connectionReleased(call:Call,connection:Connection) {
        synchronized(connections) {
            connections[connection]?.let {
                it.users--
                if (it.users==0) it.released=System.nanoTime()
            }
        }
    }
    override fun requestHeadersEnd(call: Call, request: Request) { phase = "WAIT" }
    override fun requestBodyEnd(call: Call, byteCount: Long) { phase = "WAIT" }
    override fun responseHeadersEnd(call: Call, response: Response) { phase = "BODY" }
    fun summary() = "$phase $mode ${(System.nanoTime()-start)/1_000_000}ms req=$requestId try=$attempt conn=$connectionId idleMs=$idleMillis protocol=$protocol"
}

internal class LogBuffer(private val capacity: Int = 600) {
    private val rows = ArrayDeque<String>()
    fun add(line: String) {
        if (rows.size >= capacity) rows.removeFirst()
        rows.addLast(line)
    }
    fun snapshot() = rows.joinToString("\n")
    fun clear() = rows.clear()
}

internal object Diagnostics {
    private val io = Executors.newSingleThreadExecutor { Thread(it,"diagnostics").apply { isDaemon=true } }
        .asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val log = LogBuffer()
    private var file: File? = null
    private var previous: File? = null
    private var diskError = false

    fun init(dir: File, sdk: Int, version: String) {
        scope.launch {
            if (file != null) return@launch
            previous = File(dir,"connections.old")
            file = File(dir,"connections.log")
            runCatching {
                listOfNotNull(previous,file).filter { it.isFile }.forEach { it.forEachLine { row -> log.add(row) } }
            }.onFailure { diskError=true }
            append("APP $version Android_API=$sdk")
        }
    }
    private fun append(event: String) {
        val row = "${Instant.now()} $event"
        log.add(row)
        val current = file ?: return
        runCatching {
            if (current.length() >= 65536) {
                val old = checkNotNull(previous)
                if (old.exists()) check(old.delete())
                if (!current.renameTo(old)) current.writeText("")
            }
            current.appendText(row+"\n")
        }.onFailure { diskError=true }
    }
    fun event(event: String) { scope.launch { append(event) } }
    suspend fun report() = withContext(io) {
        "ProxDeck · UTC\n" + (if(diskError) "Lokaler Speicherfehler\n" else "") + log.snapshot()
    }
    suspend fun clear() = withContext(io) {
        log.clear()
        diskError=false
        listOfNotNull(previous,file).forEach { if(it.exists() && !it.delete()) diskError=true }
        !diskError
    }
}
