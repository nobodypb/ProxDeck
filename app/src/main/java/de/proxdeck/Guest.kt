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
import androidx.compose.ui.graphics.Color

@Composable internal fun OptionRow(label: String, description: String="", danger: Boolean=false, select: ()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=select).heightIn(min=48.dp).padding(vertical=5.dp),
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

@Composable private fun RowScope.Usage(name:String, fraction:Double, subtitle:String,limits:Limits) {
    val value=fraction.toFloat().coerceIn(0f,1f)
    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Muted(name)
        Text("%.0f %%".format(100*value),style=MaterialTheme.typography.headlineSmall)
        LinearProgressIndicator(progress={value},modifier=Modifier.fillMaxWidth(),
            color=healthColor(limits.level(fraction)))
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
    val memory=config.str("memory").ifEmpty { (r.optLong("maxmem")/1048576).toString() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp).background(
            MaterialTheme.colorScheme.surfaceContainer,RoundedCornerShape(13.dp)).padding(3.dp)) {
            listOf("Übersicht","Hardware","Sicherung").forEachIndexed { i,text ->
                val selected=tab==i
                Surface(onClick={d.guestTabs[r.str("id")]=i},modifier=Modifier.weight(1f),
                    shape=RoundedCornerShape(10.dp),color=if(selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent) {
                    Box(Modifier.heightIn(min=42.dp),contentAlignment=Alignment.Center) {
                        Text(text,fontSize=13.sp,fontWeight=if(selected) FontWeight.Bold else FontWeight.Medium,
                            color=if(selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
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
                                Usage("CPU",r.optDouble("cpu",0.0),"${r.optInt("maxcpu")} vCPU",d.thresholds.get(r.str("id"),Metric.CPU))
                                Usage("Arbeitsspeicher",r.optDouble("mem",0.0)/r.optLong("maxmem").coerceAtLeast(1),"$memory MiB",d.thresholds.get(r.str("id"),Metric.RAM))
                            }
                            Button({if(vm) d.vnc(r) else d.open(r)},Modifier.fillMaxWidth(),enabled=running) {
                                Text(if(vm) "Grafische Konsole" else "Shell öffnen")
                            }
                            if(vm && running) TextButton({d.open(r)},Modifier.fillMaxWidth()) {Text("Serielle Konsole")}
                        }
                        Panel {
                            if(!template) SingleGuestSpace(d,r)
                            if(!template) Power(d,r,select)
                            if(running) {
                                HorizontalDivider()
                                Heading("Zugriff")
                                GuestNetwork(checkNotNull(d.api),r)
                                FileExplorer(d,r)
                                if(vm) Spice(d,r)
                            }
                            HorizontalDivider()
                            Heading("Verwaltung")
                            if(!template) ThresholdLink(d,r)
                            OptionRow("Migrieren","Von ${r.node} auf einen anderen Node") {choose("$b/migrate")}
                            OptionRow("Klonen","Vollständige Kopie erstellen") {choose("$b/clone")}
                        }
                        History(checkNotNull(d.api),r)
                        Panel {
                            Reports(d,listOf("Konfiguration" to "$b/config","Status" to "$b/status/current"))
                            if(!template && !running) OptionRow("In Template umwandeln",danger=true) {choose("$b/template")}
                            OptionRow("Gast löschen",danger=true) {choose(b)}
                        }
                    }
                    1 -> if(config.length()==0) {
                        if(error.isBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        Pending(d,r,config,reload)
                        Hardware(d,r,config,select)
                        FirewallPanel(d,r)
                        TextButton(reload) {Text("Konfiguration aktualisieren")}
                    }
                    2 -> {
                        Panel {
                            Heading("Datensicherung")
                            OptionRow("Backup erstellen","Ziel, Modus, Kompression und Benachrichtigung") {choose("/nodes/${r.node.segment()}/vzdump")}
                            OptionRow("Snapshot erstellen") {choose("$b/snapshot")}
                        }
                        BackupBrowser(d,r)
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
