package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.*

private val commands=mapOf("backup" to "Backup","start" to "Start","shutdown" to "Herunterfahren","reboot" to "Neustart")
internal fun batchEligible(r:JSONObject,op:String)=r.guest && !r.flag("template") && r.str("lock").isBlank() &&
    when(op) {
        "backup"->r.str("status") in setOf("running","stopped")
        "start"->r.str("status")=="stopped"
        "shutdown","reboot"->r.str("status")=="running"
        else->false
    }

internal suspend fun submitGuest(api:Api,target:JSONObject,op:String,store:String):String {
    val r=api.request("/cluster/resources").rows().singleOrNull {it.str("id")==target.str("id")}
    check(r!=null && r.node==target.node && r.title()==target.title() && batchEligible(r,op)) {"Ziel oder Zustand geändert"}
    val result=if(op=="backup") {
        require(store.isNotBlank())
        api.request("/nodes/${r.node.segment()}/vzdump","POST",
            mapOf("vmid" to r.str("vmid"),"storage" to store,"mode" to "snapshot","compress" to "zstd"))
    } else api.request(r.base+"/status/$op","POST")
    return taskPath(result) ?: error("Ergebnis offen · Tasks prüfen")
}

@Composable internal fun BatchDialog(d:Deck,source:List<JSONObject>,close:()->Unit) {
    var op by remember { mutableStateOf("backup") }
    var store by remember { mutableStateOf("") }
    val chosen=remember {mutableStateMapOf<String,JSONObject>()}
    val results=remember {mutableStateMapOf<String,String>()}
    var review by remember {mutableStateOf(false)}
    var running by remember {mutableStateOf(false)}
    var stop by remember {mutableStateOf(false)}
    val api=checkNotNull(d.api)
    val rows=if(review)chosen.values.sortedBy {it.title()} else source.filter {batchEligible(it,op)}
    AlertDialog(onDismissRequest={if(!running)close()},title={Heading(if(review)"${commands[op]} · ${rows.size} Gäste" else "Sammelaktion")},text={
        Column {
            if(!review) Choices(op,commands) {op=it;chosen.clear()}
            if(op=="backup") {
                if(!review)Field("Ziel-Storage",store){store=it.trim()}
                else Text("Snapshot · Zstd · $store")
            }
            if(review) Muted("${api.host.host} · Aufträge laufen nacheinander. Beim ersten Fehler wird die Reihe angehalten.")
            if(rows.isEmpty()) Muted("Keine passenden Gäste im aktuellen Filter.")
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState())) {
                for(r in rows) {
                    val id=r.str("id")
                    Row((if(review) Modifier else Modifier.toggleable(id in chosen) {
                        if(it) chosen[id]=r else chosen.remove(id)
                    }).fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                        if(!review)Checkbox(id in chosen,null)
                        Column {
                            Text(r.title())
                            Muted(r.node+" · "+(results[id] ?: r.str("status").statusLabel()))
                        }
                    }
                }
            }
        }
    },confirmButton={
        when {
            !review -> TextButton({review=true},enabled=chosen.isNotEmpty() && (op!="backup" || store.isNotBlank())) {Text("Auswahl prüfen")}
            running -> TextButton({stop=true},enabled=!stop) {Text("Nach diesem Gast anhalten")}
            results.isNotEmpty() -> TextButton({close();d.page=3;d.selected=null;d.runningOnly=false}) {Text("Tasks öffnen")}
            else -> TextButton({
                d.runAction {
                    running=true
                    try {
                        for(r in rows) {
                            if(stop) break
                            val id=r.str("id")
                            results[id]="Wird geprüft …"
                            try {
                                val path=submitGuest(api,r,op,store)
                                results[id]="Auftrag läuft"
                                val end=withTimeoutOrNull(600000L) {
                                    var status:JSONObject
                                    do {delay(2500);status=api.request("$path/status") as JSONObject}
                                    while(status.str("status")=="running")
                                    status.str("exitstatus")
                                }.orEmpty()
                                results[id]=end.ifEmpty {"Ergebnis offen · Tasks prüfen"}
                                if(end!="OK") break
                            } catch(e:CancellationException){throw e}
                            catch(e:Exception){results[id]="${e.message} · Tasks prüfen";break}
                        }
                    } finally { running=false }
                }
            },enabled=!d.busy) {Text("Ausführen")}
        }
    },dismissButton={if(!running)TextButton({if(review && results.isEmpty())review=false else close()}) {Text(if(review && results.isEmpty())"Zurück" else "Schließen")}})
}

@Composable internal fun GuestNetwork(api:Api,r:JSONObject) {
    var show by remember {mutableStateOf(false)}
    OptionRow("IP-Adressen",if(show)"Einklappen" else if(r.kind=="qemu")"Guest Agent" else "Netzwerkschnittstellen"){show=!show}
    if(show)Fetch(r.base,{
        val data=api.request(r.base+if(r.kind=="qemu")"/agent/network-get-interfaces" else "/interfaces")
        val interfaces=if(data is JSONObject)data.optJSONArray("result").rows() else data.rows()
        interfaces.flatMap {nic->
            nic.optJSONArray("ip-addresses").rows().map {it.str("ip-address")}+
                listOf(nic.str("inet"),nic.str("inet6"))
        }.map {it.substringBefore('/')}.filter {it.isNotBlank() && it!="::1" && !it.startsWith("127.")}.distinct()
    }) {ips->
        if(ips.isEmpty())Muted("Keine Adressen gemeldet.")
        val context=androidx.compose.ui.platform.LocalContext.current
        ips.forEach {ip->TextButton({
            context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("IP",ip))
        }) {Text("$ip · Kopieren")}}
    }
}
