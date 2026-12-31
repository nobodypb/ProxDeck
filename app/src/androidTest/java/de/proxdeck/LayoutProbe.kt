package de.proxdeck

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.lifecycle.ViewModelProvider
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import java.io.File
import kotlin.math.*

// Android-test-only fixtures. Render the sample content into the debug app's
// private cache. No system screenshots or network calls are needed.
internal fun Instrumentation.renderExamples(activity:MainActivity,zoom:Boolean,picker:Boolean,out:Bundle,roadmap:Boolean=false,health:Boolean=false,limits:Boolean=false,tools:Boolean=false) {
    lateinit var model:Deck
    val current=mutableStateOf("")
    val cfg=JSONObject("""{"name":"atlas","cores":4,"memory":4096,"onboot":1,"scsi0":"local-lvm:vm-103-disk-0,size=32G","net0":"virtio,bridge=vmbr0,tag=10","digest":"fixture"}""")
    val vm=JSONObject("""{"id":"qemu/103","type":"qemu","name":"atlas","node":"pve3","vmid":103,"cpu":0.16,"maxcpu":4,"mem":1664299827,"maxmem":4294967296,"status":"running"}""")
    val rows=listOf(vm,JSONObject("""{"id":"lxc/112","type":"lxc","name":"dns-lab","node":"pve2","vmid":112,"cpu":0.03,"status":"running"}"""),
        JSONObject("""{"id":"qemu/125","type":"qemu","name":"debian-test","node":"pve1","vmid":125,"status":"stopped"}"""))+
        (1..3).map {JSONObject("""{"id":"node/pve$it","type":"node","node":"pve$it","cpu":0.1$it,"mem":1000,"disk":240,"status":"online"}""")}+
        JSONObject("""{"id":"storage/pve2/local","type":"storage","node":"pve2","storage":"local","status":"available"}""")
    rows.filter {it.guest}.forEach {it.put("netin",145)}
    val api=Api(origin("pve.lab.invalid"),"sample@pve",OkHttpClient.Builder().addInterceptor { chain ->
        check(chain.request().method=="GET")
        val v=when(val path=chain.request().url.encodedPath) {
            "/api2/json/nodes/pve3/qemu/103/config"->cfg.toString()
            "/api2/json/nodes/pve3/qemu/103/status/current"->"""{"status":"running"}"""
            "/api2/json/nodes/pve3/qemu/103/pending"->"""[{"key":"memory","value":2048,"pending":4096}]"""
            "/api2/json/nodes/pve3/storage"->"""[{"storage":"local","active":1},{"storage":"pbs","active":1}]"""
            "/api2/json/nodes/pve3/storage/local/content"->"""[{"vmid":103,"volid":"local:backup/vzdump-qemu-103.vma.zst","size":3670016000,"ctime":1774000000,"notes":"Vor dem Update"}]"""
            "/api2/json/cluster/status"->"""[{"type":"cluster","name":"Homelab","quorate":1,"version":3},{"type":"node","name":"pve1","ip":"10.0.0.1","online":1}]"""
            "/api2/json/cluster/options"->"""{"description":"Testcluster"}"""
            "/api2/json/access/users"->"""[{"userid":"admin@pve","enable":1,"groups":["ops"]}]"""
            "/api2/json/nodes/pve3/status"->"""{"pveversion":"pve-manager/9.2","cpuinfo":{"model":"AMD EPYC","cpus":16,"sockets":1},"memory":{"used":12000000000,"total":34000000000},"uptime":147891}"""
            else -> if(path.endsWith("rrddata")) (0..59).joinToString(",","[","]"){i->
                JSONObject().put("time",1774000000+i*1440).put("cpu",.4+.2*sin(i*.36)+.1*sin(i*1.6)).put("memused",45+i/3+6*sin(i*.4)).put("memtotal",100).toString()
            } else "[]"
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body("""{"data":$v}""".toResponseBody()).build()
    })
    runOnMainSync {
        model=ViewModelProvider(activity)[Deck::class.java]
        check(model.initialized && model.api==null)
        if(zoom) check(model.profiles.isEmpty() && model.favorites.isEmpty() && model.shellSize==DEFAULT_SHELL_SIZE) {
            "Run the zoom test on a fresh debug install."
        }
        model.api=api
        model.cluster=listOf(JSONObject("""{"type":"cluster","name":"Homelab","quorate":1}"""))
        model.resources=rows
        model.favorites=setOf(model.favoriteKey(vm))
        model.warning=""
        model.tasks=emptyList()
        model.history=List(60) { i -> listOf(.24+sin(i*.28)*.14+sin(i*1.6)*.09,
            .54+cos(i*.22)*.07,.32+.002*i,.3+abs(cos(i*.43)*sin(i*.16))*3) }
        if(health) {
            rows[3].put("status","offline")
            rows[6].put("disk",89).put("maxdisk",100)
        }
        rows.filter {it.kind=="node"}.forEach {it.put("maxmem",2048).put("maxdisk",1024)}
        model.health=HealthTracker().sample(rows,model.cluster,model.tasks,SystemClock.elapsedRealtime(),System.currentTimeMillis())
        activity.setContent {
            val name=current.value
            val scheme=deckColors(if(name=="light" || name=="filtered")"Hell" else "Dunkel")
            MaterialTheme(colorScheme=scheme) {
                Surface(Modifier.fillMaxSize(),color=scheme.background) {
                    Box(Modifier.safeDrawingPadding()) {
                        if(name!="") key(name) {
                            when(name) {
                                "maintenance" -> Sheet { Panel { Maintenance(model,rows[5]) } }
                                "remote" -> Sheet { Panel {
                                    FileExplorer(model,vm)
                                    Spice(model,vm)
                                    MousePad {null}
                                } }
                                "watch" -> Sheet { WatchSettings(model) }
                                "chart" -> Sheet { History(api,vm) }
                                "cluster-admin" -> Sheet { Panel { ClusterAdmin(model) } }
                                "access" -> Sheet { AccessPanel(model) }
                                "history" -> Sheet { NodeStatus(api,rows[5],0) }
                                else -> ApplicationView(model)
                            }
                        }
                    }
                }
            }
        }
    }
    val examples=if(tools) listOf("maintenance","remote","watch","chart") else if(limits) listOf("systems","thresholds") else if(health) listOf("alerts","health") else if(roadmap) listOf("history","hardware","backups","access","cluster-admin") else if(picker) listOf("picker","sessions","filtered") else
        listOf("dashboard","inventory","hardware","guest","light","settings","shell")
    for(name in examples) {
        runOnMainSync {
            model.page=when(name) {"inventory","hardware","guest","backups"->1; "shell","picker","sessions","filtered"->2; "settings"->4; else->0}
            model.selected=if(name in setOf("hardware","guest","backups"))vm else null
            model.guestTabs["qemu/103"]=when(name) {"hardware"->1;"backups"->2;else->0}
            if(name=="sessions") {
                model.shells.add(Shell(rows[3],api).apply { ready=true; state="Verbunden" })
                model.shells.add(Shell(rows[1],api).apply { state="Getrennt" })
            } else if(name=="shell") {
                val shell=Shell(rows[3],api)
                model.active=shell
                model.shells.add(shell)
                shell.ready=true
            }
            current.value=name
        }
        waitForIdleSync()
        SystemClock.sleep(900)
        if(health) {
            runOnMainSync {
                model.health=HealthTracker().sample(rows,model.cluster,model.tasks,SystemClock.elapsedRealtime(),System.currentTimeMillis())
            }
            awaitLabel(activity,"1 kritisch · 1 Warnung")
            if(name=="health") {
                press("1 kritisch · 1 Warnung")
                awaitLabel(activity,"Systemzustand")
                awaitLabel(activity,"Speicher freigeben")
            }
        }
        if(limits) {
            if(name=="systems") {
                press("Mehr")
                press("Warnschwellen")
                awaitLabel(activity,"pve1")
            } else {
                press("pve1")
                awaitLabel(activity,"3 Messwerte in Folge")
                editPercent(activity,0,"70")
                editPercent(activity,1,"60")
                awaitLabel(activity,"Kritisch muss")
                editPercent(activity,1,"95")
            }
        }
        when(name) {
            "maintenance" -> {press("Ausfall simulieren");awaitLabel(activity,"Freier RAM")}
            "remote" -> {
                press("Dateien ansehen");press("Schließen")
                press("SPICE");press("Abbrechen")
                press("Ziehen");press("Loslassen")
            }
            "watch" -> {press("Hintergrundprüfung");awaitLabel(activity,"Token-ID")}
            "chart" -> {
                awaitLabel(activity,"Max.")
                press("Vergrößern");awaitLabel(activity,"Verkleinern")
            }
        }
        if(name=="access") press("Zugriffsverwaltung")
        if(name=="cluster-admin") press("Cluster verwalten")
        if(name=="history") {press("Tag");press("RAM")}
        if(name=="backups") {press("Hardware");press("Sicherung")}
        if(roadmap) {
            val label=when(name) {
                "access" -> "admin@pve"
                "cluster-admin" -> "Testcluster"
                "history" -> "Max."
                "hardware" -> "2 GiB → 4 GiB"
                else -> "Vor dem Update"
            }
            awaitLabel(activity,label)
        }
        if(name=="filtered") press("Nur Favoriten")
        if(name=="shell") runOnMainSync {
            model.active!!.term.writeInput(("Linux pve1 6.8.12-pve x86_64\r\n\r\nroot@pve1:~# pct list\r\n"+
                "VMID      Status     Lock  Name\r\n112       running          dns-lab\r\nroot@pve1:~# ").toByteArray())
        }
        waitForIdleSync()
        SystemClock.sleep(800)
        lateinit var bitmap:Bitmap
        runOnMainSync {
            val view=activity.findViewById<View>(android.R.id.content)
            check(current.value==name && model.api===api)
            bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        File(targetContext.cacheDir,"layout-$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    try {
        if(limits) {
            press("Speichern")
            awaitLabel(activity,"Eigene Werte")
            check(model.thresholds.get("node/pve1",Metric.CPU)==Limits(70,95))
            check(model.thresholds.get("node/pve2",Metric.CPU)==Metric.CPU.defaults)
            press("pve1")
            press("Alle zurücksetzen")
            press("Speichern")
            awaitLabel(activity,"pve1")
            check(model.thresholds.entries.isEmpty())
            out.putString("Limits","Profile list, validation, per-node save and reset passed")
        }
        else if(health) {
            press("pve1 · Offline")
            waitForIdleSync()
            check(model.selected===rows[3] && !model.healthOpen)
            runOnMainSync {
                model.selected=null
                rows[3].put("status","online")
                rows[6].put("disk",30)
                model.health=HealthTracker().sample(rows,model.cluster,model.tasks,SystemClock.elapsedRealtime(),System.currentTimeMillis())
            }
            awaitLabel(activity,"Keine Auffälligkeiten")
            runOnMainSync { model.health=model.health.copy(sampled=SystemClock.elapsedRealtime()-31000) }
            awaitLabel(activity,"Stand veraltet")
            out.putString("Health","Alert summary, details, node navigation, recovery and stale state passed")
        }
        else if(tools) out.putString("Tools","Capacity, file and SPICE dialogs, drag toggle, monitoring settings and chart zoom passed")
        else if(roadmap) out.putString("Roadmap","History, hardware, backups, access and cluster passed")
        else if(picker) {
            press("LXC")
            press("Filter zurücksetzen")
            val original=model.shells.first()
            press("pve1")
            press("Neue Sitzung")
            press("dns-lab")
            press("Neue Sitzung")
            press("pve1")
            waitForIdleSync()
            check(model.shells.size==2 && model.active===original)
            out.putString("Picker","Favorites, LXC filter, reset and session switching passed")
        } else if(zoom) {
            runOnMainSync { model.favorites=emptySet() }
            testZoom(model,out)
        }
    } finally { runOnMainSync { model.logout() } }
}

private fun Instrumentation.awaitLabel(activity:MainActivity,label:String) {
    fun contains(node:SemanticsNode):Boolean =
        (!node.boundsInRoot.isEmpty && node.config.getOrNull(SemanticsProperties.Text)?.any {label in it.text}==true) ||
            node.children.any {contains(it)}
    fun visible(view:View):Boolean {
        if(view is RootForTest) return contains(view.semanticsOwner.rootSemanticsNode)
        return view is ViewGroup && (0 until view.childCount).any {visible(view.getChildAt(it))}
    }
    repeat(35) {
        waitForIdleSync()
        var shown=false
        runOnMainSync {shown=visible(activity.window.decorView)}
        if(shown) return
        SystemClock.sleep(300)
    }
    error("Beispieldaten fehlen · $label")
}

private fun Instrumentation.press(label:String) {
    fun click(node:SemanticsNode,label:String):Boolean {
        val config=node.config
        val matches=config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith(label) }==true ||
            config.getOrNull(SemanticsProperties.Text)?.any { it.text==label }==true
        if(matches && !node.boundsInRoot.isEmpty && config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()==true) return true
        return node.children.any { click(it,label) }
    }
    fun find(view:View,label:String):Boolean {
        if(view is RootForTest) return click(view.semanticsOwner.rootSemanticsNode,label)
        if(view is ViewGroup) for(i in 0 until view.childCount) if(find(view.getChildAt(i),label)) return true
        return false
    }
    repeat(15) {
        SystemClock.sleep(350)
        var pressed=false
        // DropdownMenu lives in a separate popup window inside this process.
        runOnMainSync { pressed=WindowInspector.getGlobalWindowViews().any { find(it,label) } }
        if(pressed) return
    }
    error("Unavailable action $label")
}

private fun Instrumentation.testZoom(model:Deck,out:Bundle) {
    val term=checkNotNull(model.active).term
    val rows=mutableListOf<Int>()
    fun columns(size:Int):Int {
        waitForIdleSync()
        SystemClock.sleep(850)
        check(model.shellSize==size)
        rows.add(term.dimensions.rows)
        return term.dimensions.columns
    }
    try {
        val start=columns(DEFAULT_SHELL_SIZE)
        press("Schriftgröße")
        press("Schrift verkleinern")
        val small=columns(DEFAULT_SHELL_SIZE-1)
        // Adjacent sizes can have the same advance after rounding to device pixels.
        repeat(2) { press("Schrift vergrößern") }
        val previous=columns(DEFAULT_SHELL_SIZE+1)
        repeat(2) { press("Schrift vergrößern") }
        val big=columns(DEFAULT_SHELL_SIZE+3)
        press("Standard")
        val restored=columns(DEFAULT_SHELL_SIZE)
        press("Fertig")
        out.putString("Zoom","columns $start -> $small -> $previous -> $big -> $restored")
        out.putString("Rows",rows.joinToString(" -> "))
        check(small>=start && start>=previous && previous>=big && small>big)
        check(rows[1]>rows[3] && rows.first()==rows.last())
        check(restored==start && model.active?.term===term)
    } finally {
        runOnMainSync { if(model.shellSize!=DEFAULT_SHELL_SIZE) model.resizeShell(DEFAULT_SHELL_SIZE) }
    }
}


private fun Instrumentation.editPercent(activity:MainActivity,index:Int,value:String) {
    waitForIdleSync()
    runOnMainSync {
        val fields=mutableListOf<SemanticsNode>()
        fun walk(node:SemanticsNode) {
            if(node.config.getOrNull(SemanticsActions.SetText)!=null) fields.add(node)
            node.children.forEach(::walk)
        }
        fun visit(v:View) {
            if(v is RootForTest) walk(v.semanticsOwner.rootSemanticsNode)
            else if(v is ViewGroup) for(i in 0 until v.childCount) visit(v.getChildAt(i))
        }
        visit(activity.window.decorView)
        val edit=fields[index].config[SemanticsActions.SetText].action
        check(edit?.invoke(androidx.compose.ui.text.AnnotatedString(value))==true)
    }
    waitForIdleSync()
    SystemClock.sleep(350)
}

// The optional live mode uses a short-lived ticket and a pinned emulator port
// supplied in the debug application's private cache. No secret goes into an APK.
internal fun Instrumentation.checkShellReturn(activity:MainActivity,live:Boolean,out:Bundle) {
    val model=ViewModelProvider(activity)[Deck::class.java]
    val api=if(live) {
        val temp=File(targetContext.cacheDir,"test-connection")
        val params=try {JSONObject(temp.readText())} finally {temp.delete()}
        val host=origin(params.getString("origin"))
        val pin=params.getString("pin")
        val client=Api(host,params.getString("user"),pinnedClient(host,pin)
            .dns(object:Dns { override fun lookup(hostname:String)=listOf(java.net.InetAddress.getByName("127.0.0.1")) }).proxy(java.net.Proxy.NO_PROXY),pin)
        kotlinx.coroutines.runBlocking {client.login(params.getString("ticket"))}
        client
    } else Api(origin("demo.invalid"),"sample@pve")
    val rows=if(live)kotlinx.coroutines.runBlocking {api.request("/cluster/resources").rows()}
        else listOf(JSONObject("""{"id":"node/demo","node":"demo","type":"node","status":"online"}"""))
    val node=rows.first {it.kind=="node" && it.node==api.host.host.substringBefore('.')}
    lateinit var shell:Shell
    try {
        runOnMainSync {
            check(model.initialized && model.api==null)
            model.api=api
            model.resources=rows
            model.page=2
            if(live) model.open(node) else {
                model.active=Shell(node,api).also {it.ready=true;it.state="Verbunden";model.shells.add(it)}
            }
            shell=checkNotNull(model.active)
            activity.setContent {MaterialTheme(colorScheme=deckColors("Dunkel")) {Surface(Modifier.fillMaxSize()) {ApplicationView(model)}}}
        }
        val end=SystemClock.elapsedRealtime()+90000
        while(!shell.ready && SystemClock.elapsedRealtime()<end && shell.state=="Verbinde …") SystemClock.sleep(300)
        check(shell.ready) {"Shell not ready"}
        waitForIdleSync()
        SystemClock.sleep(1200)
        fun resume() {
            awaitLabel(activity,"Sitzungen")
            check(model.active==null && model.shells.single()===shell && shell.ready)
            press(node.node)
            waitForIdleSync()
            check(model.active===shell && shell.ready)
        }
        press("Zur Sitzungsliste")
        resume()
        press("Werkzeuge")
        press("Sitzung minimieren")
        resume()
        repeat(2) {
            if(model.active===shell) {
                sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                waitForIdleSync()
                SystemClock.sleep(600)
            }
        }
        resume()
        out.putString("ShellReturn","Arrow, menu, Android back and resume passed. Live="+live)
    } finally {runOnMainSync {model.logout()}}
}
