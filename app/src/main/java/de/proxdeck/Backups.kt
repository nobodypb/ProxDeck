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

internal fun backupOptions(values:Map<String,String>):Map<String,String> {
    val result=values.toMutableMap()
    require(result["mode"] in setOf("snapshot","suspend","stop")) {"Ungültiger Backup-Modus"}
    require(result["compress"] in setOf("0","gzip","lzo","zstd")) {"Ungültige Kompression"}
    if(result["mailto"].isNullOrBlank()) {
        result.remove("mailto")
        result.remove("mailnotification")
    } else {
        require(result.getValue("mailto").split(',').all {it.trim().matches(Regex("[^@ ,]+@[^@ ,]+"))}) {
            "Eine E-Mail-Adresse oder mehrere mit Komma getrennt eingeben."
        }
        require(result["mailnotification"] in setOf("always","failure")) {"Versand auswählen."}
    }
    return result
}

internal fun restoreAction(item:JSONObject,node:String):Action {
    val vol=item.str("volid")
    val lxc=isContainerBackup(item)
    return Action("Als neuen Gast wiederherstellen",if(lxc) "$node/lxc" else "$node/qemu",
        fixed=if(lxc) mapOf("restore" to "1","ostemplate" to vol) else mapOf("archive" to vol),
        inputs=listOf(Input("vmid","Freie ID"),Input("storage","Ziel-Storage")),target=vol)
}

internal suspend fun backupStores(api:Api,node:String)=api.request("$node/storage",
    fields=mapOf("enabled" to "1","content" to "backup")).rows().filter {it.flag("active")}
    .map {it.str("storage")}.filter {it.isNotBlank()}.sorted()

@Composable internal fun BackupBrowser(d:Deck,r:JSONObject) {
    val api=checkNotNull(d.api)
    val node="/nodes/${r.node.segment()}"
    var revision by remember {mutableIntStateOf(0)}
    var action by remember {mutableStateOf<Action?>(null)}
    var preview by remember {mutableStateOf("")}
    Panel {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)){Heading("Backups")}
            TextButton({revision++}) {Text("Aktualisieren")}
        }
        Fetch(Triple(node,d.taskRevision,revision),{backupStores(api,node)}) {stores->
            if(stores.isEmpty()) Muted("Kein aktiver Backup-Storage sichtbar")
            else {
                var store by remember(stores) {mutableStateOf(stores.first())}
                Choices(store,stores.associateWith {it}) {store=it}
                val path="$node/storage/${store.segment()}/content"
                Fetch(listOf(path,r.base,revision,d.taskRevision),{
                    api.request(path,fields=mapOf("content" to "backup","vmid" to r.str("vmid"))).rows()
                        .filter {it.str("vmid")==r.str("vmid") && isContainerBackup(it)==(r.kind=="lxc")}
                        .sortedByDescending {it.optLong("ctime")}
                }) {entries->
                    if(entries.isEmpty()) Muted("Keine Sicherungen für diesen Gast auf $store")
                    entries.forEach {item->
                        val vol=item.str("volid")
                        val url="$path/${vol.segment()}"
                        val protected=item.flag("protected")
                        var expanded by remember(vol) {mutableStateOf(false)}
                        val date=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT,java.util.Locale.GERMAN)
                            .format(java.util.Date(item.optLong("ctime")*1000))
                        HorizontalDivider()
                        OptionRow(date+" · "+sizeText(item.optDouble("size")),
                            (if(protected)"Geschützt · " else "")+item.str("notes").ifBlank {vol}) {expanded=!expanded}
                        if(expanded) {
                            Muted(vol)
                            OptionRow("Gesicherte Konfiguration"){preview=vol}
                            OptionRow("Als neuen Gast wiederherstellen"){action=restoreAction(item,node)}
                            OptionRow(if(protected)"Schutz aufheben" else "Backup schützen") {
                                action=Action(if(protected)"Schutz aufheben" else "Backup schützen",url,"PUT",
                                    mapOf("protected" to if(protected)"0" else "1"),target=vol)
                            }
                            if(!protected) OptionRow("Backup löschen",danger=true) {
                                action=Action("Backup löschen",url,"DELETE",target=vol)
                            }
                        }
                    }
                }
            }
        }
    }
    action?.let {Confirm(d,it,r.title()){action=null;revision++}}
    if(preview.isNotBlank()) AlertDialog(onDismissRequest={preview=""},title={Text("Backup-Vorschau")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Muted(preview)
            Fetch(preview,{api.request("$node/vzdump/extractconfig",fields=mapOf("volume" to preview)) as String}) {
                Text(it,Modifier.horizontalScroll(rememberScrollState()).padding(vertical=10.dp),fontFamily=FontFamily.Monospace,fontSize=12.sp)
            }
        }
    },confirmButton={TextButton({preview=""}) {Text("Schließen")}})
}

internal data class TaskFilter(val node:String="",val vmid:String="",val user:String="",val kind:String="",
                               val source:String="all",val errors:Boolean=false) {
    fun params(limit:Int):Map<String,String> = buildMap {
        require(source in setOf("active","archive","all"))
        put("source",source)
        put("limit",limit.toString())
        if(errors) put("errors","1")
        if(user.isNotBlank()) put("userfilter",user.trim())
        if(kind.isNotBlank()) put("typefilter",kind.trim())
        if(vmid.isNotBlank()) {
            require(vmid.toIntOrNull() in 100..999999999) {"Gültige Gast-ID eingeben"}
            put("vmid",vmid)
        }
    }
}

@Composable internal fun FilterDialog(nodes:List<String>,initial:TaskFilter?,apply:(TaskFilter?)->Unit,close:()->Unit) {
    var f by remember {mutableStateOf(initial ?: TaskFilter())}
    var error by remember {mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text("Aufgaben filtern")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Choices(f.node,mapOf("" to "Alle Knoten")+nodes.associateWith {it}) {f=f.copy(node=it)}
            Choices(f.source,mapOf("all" to "Alle","active" to "Laufend","archive" to "Archiv")) {f=f.copy(source=it,errors=it!="active" && f.errors)}
            if(f.source!="active") FilterChip(f.errors,{f=f.copy(errors=!f.errors)},{Text("Nur Fehler")})
            Field("Gast-ID",f.vmid){f=f.copy(vmid=it)}
            Field("Benutzer",f.user){f=f.copy(user=it)}
            Field("Typ, z. B. vzdump",f.kind){f=f.copy(kind=it)}
            if(error.isNotBlank()) WarningLine(error)
            TextButton({apply(null)}) {Text("Filter zurücksetzen")}
        }
    },confirmButton={TextButton({try {f.params(100);apply(f)} catch(e:Exception){error=e.message.orEmpty()}}){Text("Anwenden")}},
        dismissButton={TextButton(close){Text("Abbrechen")}})
}
