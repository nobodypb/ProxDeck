package de.proxdeck

import android.app.*
import android.content.Intent
import android.os.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.connectbot.terminal.*
import org.json.JSONObject

class ShellService : Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val channel = "terminals"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel,"Terminals",NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this,0,Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        startForeground(17,Notification.Builder(this,channel).setSmallIcon(R.drawable.logo)
            .setContentTitle("ProxDeck · Terminal geöffnet").setContentIntent(open).setOngoing(true).build())
        return START_NOT_STICKY
    }
}

fun frame(data: ByteArray) = "0:${data.size}:".toByteArray() + data
fun modified(data: ByteArray, ctrl: Boolean, alt: Boolean, shift: Boolean): ByteArray {
    val c = data.singleOrNull()?.toInt()?.toChar()
    val key = when {
        c == null -> data
        ctrl && c == ' ' -> byteArrayOf(0)
        ctrl && c.uppercaseChar() in '@'..'_' -> byteArrayOf((c.uppercaseChar().code and 31).toByte())
        shift -> c.uppercaseChar().toString().toByteArray()
        else -> data
    }
    return if (alt) byteArrayOf(27) + key else key
}

class Shell(val target: JSONObject, private val api: Api) {
    val title = if (target.guest) target.str("vmid") else target.node
    var state by mutableStateOf("Verbinde …")
    var ready by mutableStateOf(false)
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    var shift by mutableStateOf(false)
    private var socket: WebSocket? = null
    private var job: Job? = null
    val term = TerminalEmulatorFactory.create(
        onKeyboardInput = { send(it) },
        onResize = { resize(it) }
    )
    private fun resize(size: TerminalDimensions) {
        if (ready) socket?.send("1:${size.columns}:${size.rows}:")
    }
    fun send(data: ByteArray) {
        if (!ready) return
        val input = modified(data,ctrl,alt,shift)
        alt = false
        ctrl = false
        shift = false
        if (socket?.send(frame(input).toByteString()) != true) close()
    }
    fun connect(scope: CoroutineScope) {
        close()
        state = "Verbinde …"
        job = scope.launch {
            val current = this
            try {
                val proxy = api.request(target.base + "/termproxy","POST") as JSONObject
                val ticket = proxy.getString("ticket")
                val url = api.url(target.base + "/vncwebsocket",
                    mapOf("port" to proxy.getString("port"), "vncticket" to ticket))
                val request = Request.Builder().url(url).header("Cookie",api.cookie)
                    .header("Sec-WebSocket-Protocol","binary").build()
                socket = api.client.newWebSocket(request, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send(proxy.optString("user",api.user) + ":" + ticket + "\n")
                    }
                    override fun onMessage(webSocket: WebSocket, text: String) =
                        onMessage(webSocket,text.toByteArray().toByteString())
                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        current.launch {
                            if (socket !== webSocket) return@launch
                            var data = bytes.toByteArray()
                            if (!ready) {
                                if (data.size < 2 || data[0] != 79.toByte() || data[1] != 75.toByte()) {
                                    close()
                                    state = "Terminalanmeldung fehlgeschlagen"
                                    return@launch
                                }
                                ready = true
                                state = "Verbunden"
                                resize(term.dimensions)
                                data = data.copyOfRange(2,data.size)
                            }
                            if (data.isNotEmpty()) term.writeInput(data)
                        }
                    }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        current.launch { if (socket === webSocket) close() }
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        current.launch {
                            if (socket === webSocket) {
                                close()
                                state = "Verbindung verloren · ${response?.code ?: t.javaClass.simpleName}"
                            }
                        }
                    }
                })
                while (isActive) {
                    delay(15000)
                    if (ready) socket?.send("2") else { close(); state = "Zeitüberschreitung" }
                }
            } catch (e: Exception) {
                if (isActive) state = e.message ?: "Keine Verbindung"
            }
        }
    }
    fun close() {
        ready = false
        state = "Getrennt"
        job?.cancel()
        socket?.cancel()
        socket = null
    }
}
