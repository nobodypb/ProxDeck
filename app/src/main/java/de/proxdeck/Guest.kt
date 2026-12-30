package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

@Composable internal fun OptionRow(label: String, description: String="", danger: Boolean=false, select: ()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=select).padding(vertical=9.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(label,fontWeight=FontWeight.Medium,
                color=if(danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if(description.isNotEmpty()) Text(description,style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        Text("›",Modifier.padding(start=10.dp),fontSize=24.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun RowScope.Usage(name:String, fraction:Double, subtitle:String) {
    val value=fraction.toFloat().coerceIn(0f,1f)
    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Muted(name)
        Text("%.0f %%".format(100*value),style=MaterialTheme.typography.headlineSmall)
        LinearProgressIndicator(progress={value},modifier=Modifier.fillMaxWidth(),
            color=if(value>0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
        Muted(subtitle)
    }
}

@Composable fun Guest(d: Deck,r: JSONObject,config: JSONObject,snapshots: List<JSONObject>,
                      error:String,reload:()->Unit,select:(Action)->Unit) {
    val vm=r.kind=="qemu"
    val running=r.str("status")=="running"
    val template=listOf(config,r).any { it.str("template") in setOf("1","true") }
    val b=r.base
    val items=actions(r,config)
    fun choose(path:String)=select(items.first {it.path==path})
    val tab=d.guestTabs[r.str("id")] ?: 0
    val nameKey=if(vm) "name" else "hostname"
    val name=config.str(nameKey).ifBlank {r.str("name")}
    val memory=config.str("memory").ifEmpty { (r.optLong("maxmem")/1048576).toString() }
    val title=if(vm) "VM" else "LXC"
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Muted("$title  ${r.str("vmid")}   /   ${r.node}")
                Text(name.ifBlank {title},style=MaterialTheme.typography.headlineSmall,
                    fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            val color=if(running) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
            Surface(color=color.copy(alpha=.12f),shape=RoundedCornerShape(24.dp)) {
                Text(when(r.str("status")) {"running"->"●  Aktiv";"stopped"->"○  Aus";else->r.str("status")},
                    Modifier.padding(horizontal=12.dp,vertical=7.dp),color=color,fontSize=13.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp)) {
            listOf("Übersicht","Hardware","Sicherung").forEachIndexed { i,text ->
                Surface(onClick={d.guestTabs[r.str("id")]=i},modifier=Modifier.weight(1f).padding(2.dp),shape=RoundedCornerShape(12.dp),
                    color=if(tab==i) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                    Box(Modifier.padding(vertical=12.dp),contentAlignment=Alignment.Center) {
                        Text(text,fontSize=13.sp,fontWeight=if(tab==i) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) { key(tab) {
            Sheet {
                if(error.isNotBlank()) Panel {
                    Text(error,color=MaterialTheme.colorScheme.error)
                    TextButton(reload) {Text("Erneut laden")}
                }
                when(tab) {
                    0 -> {
                        Panel {
                            Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) {
                                Usage("CPU",r.optDouble("cpu",0.0),"${r.optInt("maxcpu")} vCPU")
                                Usage("Arbeitsspeicher",r.optDouble("mem",0.0)/r.optLong("maxmem").coerceAtLeast(1),"$memory MiB")
                            }
                            Button({if(vm) d.vnc(r) else d.open(r)},Modifier.fillMaxWidth(),enabled=running) {
                                Text(if(vm) "Grafische Konsole" else "Shell öffnen")
                            }
                            if(vm && running) TextButton({d.open(r)},Modifier.fillMaxWidth()) {Text("Serielle Konsole")}
                        }
                        Panel {
                            Heading("Betrieb")
                            if(running) {
                                OptionRow("Herunterfahren","Betriebssystem geordnet beenden") {choose("$b/status/shutdown")}
                                OptionRow("Neu starten") {choose("$b/status/reboot")}
                            } else if(!template) OptionRow("Starten") {choose("$b/status/start")}
                            OptionRow("Migrieren","Von ${r.node} auf einen anderen Node") {choose("$b/migrate")}
                            OptionRow("Klonen","Vollständige Kopie erstellen") {choose("$b/clone")}
                        }
                        Panel {
                            Reports(d,listOf("Konfiguration" to "$b/config","Status" to "$b/status/current"))
                            if(!template && !running) OptionRow("In Template umwandeln",danger=true) {choose("$b/template")}
                            if(running) OptionRow("Sofort stoppen",danger=true) {choose("$b/status/stop")}
                            OptionRow("Gast löschen",danger=true) {choose(b)}
                        }
                    }
                    1 -> if(config.length()==0) {
                        if(error.isBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        Hardware(d,r,config,select)
                        TextButton(reload) {Text("Konfiguration aktualisieren")}
                    }
                    2 -> {
                        Panel {
                            Heading("Datensicherung")
                            OptionRow("Backup erstellen","Wiederherstellung über Inventar → Storage") {choose("/nodes/${r.node.segment()}/vzdump")}
                            OptionRow("Snapshot erstellen") {choose("$b/snapshot")}
                        }
                        Panel {
                            Heading("Snapshots")
                            if(snapshots.isEmpty()) Muted("Keine sichtbaren Snapshots")
                            snapshots.forEach { snap ->
                                val id=snap.str("name")
                                val path="$b/snapshot/${id.segment()}"
                                Text(id,fontWeight=FontWeight.Bold)
                                Strip {
                                    TextButton({select(Action("Zurücksetzen","$path/rollback",target=id))}) {Text("Rollback")}
                                    TextButton({select(Action("Snapshot löschen",path,"DELETE",target=id))}) {Text("Löschen")}
                                }
                            }
                            TextButton(reload) {Text("Aktualisieren")}
                        }
                    }
                }
            }
        } }
        if(tab==1 && config.length()>0) DraftBar(d,r,config,reload)
    }
}
