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
class ShellModifiers : ModifierManager {
    var once by mutableIntStateOf(0)
        private set
    var locked by mutableIntStateOf(0)
        private set
    val mask get() = once or locked
    fun tap(bit: Int) {
        if (locked and bit != 0) locked = locked and bit.inv()
        else once = once xor bit
    }
    fun hold(bit: Int) {
        once = once and bit.inv()
        locked = locked xor bit
    }
    override fun isCtrlActive() = mask and 4 != 0
    override fun isAltActive() = mask and 2 != 0
    override fun isShiftActive() = mask and 1 != 0
    override fun clearTransients() { once=0 }
    fun reset() { once=0; locked=0 }
}

class Shell(val target: JSONObject, private val api: Api) {
    var suggestion=""
    val title = target.title()
    val destination = if (target.guest) "$title · ${target.node}" else title
    var state by mutableStateOf("Verbinde …")
    var ready by mutableStateOf(false)
    val mods = ShellModifiers()
    private var socket: WebSocket? = null
    private var job: Job? = null
    val term = TerminalEmulatorFactory.create(
        defaultBackground=androidx.compose.ui.graphics.Color(0xFF073642),
        onKeyboardInput = { send(it) },
        onResize = { resize(it) }
    )
    private fun resize(size: TerminalDimensions) {
        if (ready) socket?.send("1:${size.columns}:${size.rows}:")
    }
    fun send(data: ByteArray) {
        if (!ready) return
        if (socket?.send(frame(data).toByteString()) != true) close()
    }
    fun special(code: Int) {
        if (!ready) return
        term.dispatchKey(mods.mask,code)
        mods.clearTransients()
    }
    fun symbol(char: Char) {
        if (!ready) return
        term.dispatchCharacter(mods.mask,char)
        mods.clearTransients()
    }
    fun connect(scope: CoroutineScope) {
        close()
        Diagnostics.event("WS connecting")
        state = "Verbinde …"
        job = scope.launch {
            val current = this
            try {
                val proxy = api.request(target.base + "/termproxy","POST") as JSONObject
                val ticket = proxy.getString("ticket")
                val url = api.url(target.base + "/vncwebsocket",
                    mapOf("port" to proxy.getString("port"), "vncticket" to ticket))
                val request = api.authorize(Request.Builder().url(url))
                    .header("Sec-WebSocket-Protocol","binary").build()
                socket = api.writeClient.newWebSocket(request, object : WebSocketListener() {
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
                                    Diagnostics.event("WS auth_failed")
                                    state = "Terminalanmeldung fehlgeschlagen"
                                    return@launch
                                }
                                Diagnostics.event("WS connected")
                                ready = true
                                state = "Verbunden"
                                resize(term.dimensions)
                                data = data.copyOfRange(2,data.size)
                            }
                            if (data.isNotEmpty()) term.writeInput(data)
                        }
                    }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        current.launch { if (socket === webSocket) { Diagnostics.event("WS closing code=$code"); close() } }
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        current.launch {
                            if (socket === webSocket) {
                                close()
                                Diagnostics.event("WS failed HTTP=${response?.code ?: 0} ${failureType(t)}")
                                state = "Verbindung verloren · ${response?.code ?: t.javaClass.simpleName}"
                            }
                        }
                    }
                })
                while (isActive) {
                    delay(15000)
                    if (ready) socket?.send("2") else { close(); Diagnostics.event("WS timeout"); state = "Zeitüberschreitung" }
                }
            } catch (e: Exception) {
                if (isActive) state = e.message ?: "Keine Verbindung"
            }
        }
    }
    fun close() {
        mods.reset()
        if (ready) Diagnostics.event("WS disconnected")
        ready = false
        state = "Getrennt"
        job?.cancel()
        socket?.cancel()
        socket = null
    }
}
