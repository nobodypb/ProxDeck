package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.*

internal fun JSONObject.flag(key:String,default:Boolean=false)=
    if(isNull(key)) default else str(key) in listOf("1","true","yes","on")

internal fun guestMode(s:JSONObject)=when {
    s.str("lock")=="suspended" || s.str("status")=="suspended" -> "suspended"
    s.str("qmpstatus") in listOf("paused","prelaunch") -> "paused"
    else -> s.str("status")
}

internal fun vmPower(r:JSONObject,mode:String):List<Action> {
    val p=r.base+"/status"
    if(r.kind!="qemu") return emptyList()
    return when(mode) {
        "paused" -> listOf(Action("Fortsetzen","$p/resume"))
        "suspended" -> listOf(Action("Aus Ruhezustand starten","$p/start"))
        "running" -> listOf(Action("Pausieren","$p/suspend"),
            Action("Ruhezustand","$p/suspend",fixed=mapOf("todisk" to "1"),
                target="RAM auf dem Storage sichern und die VM anhalten. Genügend freien Speicher vorab prüfen."),
            Action("Hardware-Reset","$p/reset",target="Die VM wird sofort zurückgesetzt."))
        else -> emptyList()
    }
}

@Composable internal fun Power(d:Deck,r:JSONObject,select:(Action)->Unit) {
    var count by remember {mutableIntStateOf(0)}
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)){Heading("Betrieb")}
        TextButton({count++}) {Text("Status prüfen")}
    }
    Fetch(Triple(r.base,d.taskRevision,count),{checkNotNull(d.api).request(r.base+"/status/current") as JSONObject}) {s->
        val mode=guestMode(s)
        val p=r.base+"/status"
        when(mode) {
            "paused" -> Muted("VM pausiert")
            "suspended" -> Muted("VM im Ruhezustand")
            "running" -> {
                OptionRow("Herunterfahren","Betriebssystem geordnet beenden"){select(Action("Herunterfahren","$p/shutdown"))}
                OptionRow("Neu starten"){select(Action("Neu starten","$p/reboot"))}
            }
            "stopped" -> OptionRow("Starten"){select(Action("Starten","$p/start"))}
            else -> Muted("Status unklar · $mode")
        }
        vmPower(r,mode).forEach {a->OptionRow(a.title,danger=a.path.endsWith("/reset")){select(a)}}
        if(mode in setOf("running","paused")) OptionRow("Sofort stoppen",danger=true){select(Action("Sofort stoppen","$p/stop"))}
    }
}

internal fun pendingChanges(data:Any?)=data.rows().filter {
    it.str("key").isNotBlank() && (!it.isNull("pending") || it.optInt("delete")>0)
}

@Composable internal fun Pending(d:Deck,r:JSONObject,config:JSONObject,reload:()->Unit) {
    var undo by remember(config) {mutableStateOf<Action?>(null)}
    Panel {
        Heading("Ausstehend auf dem Server")
        Fetch(config to d.taskRevision,{pendingChanges(checkNotNull(d.api).request(r.base+"/pending"))}) {list->
            if(list.isEmpty()) Muted("Keine ausstehenden Änderungen")
            else Muted("Wird beim nächsten vollständigen Start wirksam.")
            list.forEach {row->
                val key=row.str("key")
                val next=if(row.optInt("delete")>0) "Entfernen" else row.str("pending")
                val value=row.str("value").ifBlank {"Standard"}
                val changes=differences(key,Edit(value,next))
                val label=changes.singleOrNull()?.first ?: key
                val summary=changes.joinToString(" · ") {(name,old,new)->
                    (if(changes.size>1) "$name " else "")+"$old → $new"
                }
                val edit=d.drafts[r.base]?.edits?.get(key)
                if(edit!=null) {
                    val draft=differences(key,edit).joinToString(" · ") {it.third}
                    Text("$label · Entwurf $draft",color=MaterialTheme.colorScheme.primary)
                }
                OptionRow(label+" · Aktiv → vorgemerkt",summary) {
                    undo=Action("Änderung zurücknehmen",r.base+"/config","PUT",
                        mapOf("revert" to key,"digest" to config.str("digest")),target="$label · Vorgemerkte Änderung verwerfen?\n$summary")
                }
            }
        }
    }
    undo?.let {a-> Confirm(d,a,r.title()) {undo=null;reload()} }
}

internal fun optionsFor(vm:Boolean)=mapOf("protection" to "Löschschutz")+
    if(vm) mapOf("tablet" to "USB-Tablet","acpi" to "ACPI","kvm" to "KVM-Beschleunigung",
        "freeze" to "Pausiert starten","localtime" to "Lokale Hardwarezeit")
    else mapOf("console" to "Konsole unter /dev/console")

@Composable internal fun SystemFlags(vm:Boolean,cfg:JSONObject,config:JSONObject,draft:HardwareDraft) {
    var show by remember {mutableStateOf(false)}
    OptionRow("Systemoptionen",if(show) "Einklappen" else if(vm) "Löschschutz, ACPI, Tablet, KVM und Uhr" else "Löschschutz und Konsole") {show=!show}
    if(show) optionsFor(vm).forEach { (k,label)->
        val auto=k in setOf("tablet","acpi","kvm","console") || (k=="localtime" && cfg.str("ostype").startsWith("w"))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f))
            Switch(cfg.flag(k,auto),{v->
                draft.put(config,k,if(!config.has(k) && v==auto) "" else if(v)"1" else "0")
            })
        }
    }
}

internal data class MigrationCheck(val notes:List<String>,val problems:List<String>)
internal fun assessMigration(pre:JSONObject,target:String,live:Boolean,withDisks:Boolean):MigrationCheck {
    val notes=mutableListOf<String>()
    val problems=mutableListOf<String>()
    val denied=pre.optJSONObject("not_allowed_nodes") ?: pre.optJSONObject("not-allowed-nodes")
    val allowed=pre.optJSONArray("allowed_nodes") ?: pre.optJSONArray("allowed-nodes")
    if(denied?.has(target)==true || (allowed!=null && (0 until allowed.length()).none {allowed.optString(it)==target}))
        problems.add("Proxmox lässt das Ziel $target nicht zu. "+denied?.opt(target).toString().removePrefix("null"))
    val local=pre.optJSONArray("local_resources")
    if(local!=null && local.length()>0) problems.add("Lokale Ressourcen prüfen · "+local.join(", "))
    pre.optJSONArray("local_disks").rows().forEach {
        notes.add("${it.str("volid")} · ${sizeText(it.optDouble("size"))}")
        if(it.flag("cdrom")) problems.add("Lokales Medium vor der Migration auswerfen.")
        else if(live && !withDisks) problems.add("Lokale Disks für die Live-Migration mitnehmen.")
    }
    return MigrationCheck(notes,problems.distinct())
}

internal suspend fun migrationCheck(api:Api,r:JSONObject,fields:Map<String,String>):MigrationCheck {
    val target=fields.getValue("target")
    require(target!=r.node && target.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9.-]*"))) {"Anderen Zielknoten auswählen."}
    val nodes=api.request("/nodes").rows()
    require(nodes.any {it.node==target && it.str("status")=="online"}) {"Zielknoten ist nicht online."}
    val live=fields["online"]=="1"
    val pre=try {
        api.request(r.base+"/migrate",fields=mapOf("target" to target)) as JSONObject
    } catch(e:ApiError) {
        if(r.kind!="lxc" || e.code!=501) throw e
        val s=api.request(r.base+"/status/current") as JSONObject
        JSONObject().put("running",s.str("status")=="running").put("fallback",true)
    }
    val result=assessMigration(pre,target,live,fields["with-local-disks"]=="1")
    if(r.kind=="qemu") {
        require(!pre.flag("running") || live) {"Laufende VM benötigt eine Live-Migration."}
        return result
    }
    val needsStop=pre.flag("running")
    require(!needsStop || fields["restart"]=="1") {"Laufender Container benötigt Stopp und Neustart."}
    return result.copy(notes=result.notes+listOf(if(needsStop) "Unterbrechung durch Neustart" else "Container gestoppt",
        if(pre.flag("fallback")) "Server ohne LXC-Vorprüfung. Zielstatus geprüft. Mountpoints und Storage separat prüfen."
        else "Mountpoints und Storage vorab prüfen."))
}
