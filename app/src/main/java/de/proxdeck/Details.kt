package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.*

@Composable fun Confirm(d: Deck, action: Action, target: String, config: JSONObject=JSONObject(), done: ()->Unit) {
    val maintenance=action.fixed["command"] in setOf("reboot","shutdown")
    val command=if (action.fixed["command"]=="shutdown") "herunterfahren" else "neu starten"
    val fields = remember(action) { mutableStateMapOf<String,String>().apply {
        action.inputs.forEach { put(it.key,it.initial) }
    } }
    var error by remember { mutableStateOf("") }
    val api = d.api!!
    AlertDialog(onDismissRequest={if(!d.busy) done()},title={Text(action.title)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            Text(api.host.host+" · "+target)
            if (maintenance) {
                val guests=d.resources.filter {it.guest && it.node==target && it.str("status")=="running"}
                val cluster=d.cluster.firstOrNull {it.kind=="cluster"}
                val quorum=when(cluster?.optInt("quorate",-1)) {1->"erreicht";0->"fehlt";else->"unbekannt"}
                Text("Aktuelles Quorum · $quorum")
                Text("Sichtbare laufende Gäste · ${guests.size}")
                guests.forEach {Muted(it.title())}
                Muted("Die Liste hängt von deinen Rechten ab. Quorum nach dem Ausfall vorab separat prüfen.")
                Text("Der Knoten wird unerreichbar. Laufende Gäste können unterbrochen werden.",color=MaterialTheme.colorScheme.error)
            }
            if (action.target.isNotEmpty()) Text(action.target)
            action.inputs.forEach { f ->
                Field(f.label,fields[f.key].orEmpty(),f.key=="password") { fields[f.key]=it }
            }
            if (action.method=="DELETE" || action.path.endsWith("rollback") || action.path.endsWith("/stop"))
                Text("Achtung, Daten können verloren gehen.",color=MaterialTheme.colorScheme.error)
            if (error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton({
        d.runAction {
            try {
                val response = api.request(action.path,action.method,action.params(fields,config))
                done()
                d.reportAction(api,action.title,response)
            } catch (e: Exception) { error=e.message ?: "Fehler" }
        }
    },enabled=!d.busy) {if(maintenance) Text("$target $command",color=MaterialTheme.colorScheme.error)
        else Text(if(action.method=="DELETE") action.title else "Ausführen")}},dismissButton={TextButton(done,enabled=!d.busy) {Text("Abbrechen")}})
}

@Composable fun Reports(d: Deck, options: List<Pair<String,String>>) {
    var report by remember { mutableStateOf<Pair<String,String>?>(null) }
    Strip {
        options.forEach { (title,url) -> OutlinedButton({report=title to url}) {Text(title)} }
    }
    report?.let { (title,path) ->
        var result by remember(path) { mutableStateOf("Lade …") }
        val api = d.api!!
        LaunchedEffect(path) {
            result=try {
                val data=api.request(path)
                when(data) {
                    is JSONObject -> data.toString(2)
                    is JSONArray -> data.rows().joinToString("\n\n") { it.str("t").ifEmpty { it.toString(2) } }
                    else -> data.toString()
                }.ifEmpty { "Keine Einträge" }
            } catch(e: Exception) {e.message.orEmpty()}
        }
        AlertDialog(onDismissRequest={report=null},title={Text(title)},text={
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(result,Modifier.verticalScroll(rememberScrollState()),fontFamily=FontFamily.Monospace,fontSize=12.sp)
            }
        },confirmButton={TextButton({report=null}) {Text("Schließen")}})
    }
}

@Composable fun Detail(d: Deck, r: JSONObject) {
    val api=d.api!!
    val b=r.base
    var config by remember(b) { mutableStateOf(JSONObject()) }
    var content by remember(b) { mutableStateOf(listOf<JSONObject>()) }
    var error by remember(b) { mutableStateOf("") }
    var wizard by remember(b) {mutableStateOf<Boolean?>(null)}
    var services by remember(b) { mutableStateOf(false) }
    var action by remember(b) { mutableStateOf<Action?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(b,reload,d.taskRevision) {
        try {
            error=""
            if(r.guest) {
                config=api.request("$b/config") as JSONObject
                content=api.request("$b/snapshot").rows().filter {it.str("name")!="current"}
            }
            if(r.kind=="node") content=api.request("$b/services").rows()
            if(r.kind=="storage") content=api.request("$b/content").rows()
        } catch(e: Exception) {error=e.message.orEmpty()}
    }
    if (r.guest) {
        Guest(d,r,config,content,error,{reload++},{action=it})
        action?.let { GuestEditor(d,r,it,config) { action=null; reload++ } }
        return
    }
    Sheet {
        Panel {
            for ((key,name) in mapOf("mem" to "RAM","disk" to "Disk","netin" to "Empfangen","netout" to "Gesendet"))
                if(r.has(key)) Text("$name   %.2f GiB".format(r.optDouble(key)/1073741824))
            if(r.kind=="node") Strip {
                Button({d.open(r)}) {Text("Shell")}
            }
            val reports=when(r.kind) {
                "node" -> listOf("System" to "$b/status","Dienste" to "$b/services","Updates" to "$b/apt/update",
                    "Systemlog" to "$b/syslog","Netzwerk" to "$b/network")
                "storage" -> listOf("Storage" to "$b/status")
                else -> listOf("Konfiguration" to "$b/config","Status" to "$b/status/current")
            }
            if(r.kind=="node") FileExplorer(d,r)
            ThresholdLink(d,r)
            Reports(d,reports)
            TextButton({reload++}) {Text("Aktualisieren")}
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
        }
        if (r.kind=="node") {
            NodeStatus(api,r,reload,d.thresholds.get(r.str("id"),Metric.WEAR),d)
            Pools(d,r)
            NetworkPanel(d,r)
            FirewallPanel(d,r)
        }
        if (r.kind=="node") Panel {
            Heading("Aktionen")
            Button({wizard=true},Modifier.fillMaxWidth()) { Text("VM erstellen") }
            OutlinedButton({wizard=false},Modifier.fillMaxWidth()) { Text("LXC erstellen") }
            actions(r,config).filter {it.path.endsWith("/apt/update")}.forEach { a ->
                TextButton({action=a},Modifier.fillMaxWidth()) {Text(a.title)}
            }
        }
        if (r.kind=="node" && content.isNotEmpty()) Panel {
            TextButton({services=!services}) {Text(if(services) "Dienste ausblenden" else "Dienste steuern")}
            if(services) content.forEach { service ->
                val name=service.str("service")
                Text(name+" · "+service.str("state"))
                Strip {
                    mapOf("start" to "Start","stop" to "Stopp","restart" to "Neustart").forEach { (cmd,label) ->
                        TextButton({action=Action("Dienst · $label","$b/services/${name.segment()}/$cmd",target=name)}) {Text(label)}
                    }
                }
            }
        }
        if(r.kind=="node") Panel {
            Heading("Wartung")
            Maintenance(d,r)
            actions(r,config).filter { "command" in it.fixed }.forEach { a ->
                TextButton({action=a},Modifier.fillMaxWidth()) {Text(a.title,color=MaterialTheme.colorScheme.error)}
            }
        }
        if(r.kind=="storage") {
            StorageTransfer(d,r)
            var query by remember(b) {mutableStateOf("")}
            Field("Dateien filtern · Name, Typ, Gast-ID",query){query=it}
            Heading("Inhalte · ${content.size}")
            content.filter {item->listOf("volid","content","vmid","format").any {item.str(it).contains(query.trim(),true)}}.forEach { item ->
                val vol=item.str("volid")
                Panel {
                    androidx.compose.foundation.text.selection.SelectionContainer {Text(vol)}
                    Muted(listOf(item.str("content"),item.str("format")).filter {it.isNotBlank()}.joinToString(" · "))
                    Muted("%.2f GiB".format(item.optDouble("size",0.0)/1073741824))
                    if (item.str("content")=="backup") {
                        OutlinedButton({
                            action=restoreAction(item,"/nodes/${r.node.segment()}")
                        }) {Text("Wiederherstellen")}
                        if(!item.flag("protected")) TextButton({action=Action("Backup löschen","$b/content/${vol.segment()}","DELETE",target=vol)}) {Text("Löschen")}
                    }
                }
            }
        }
    }
    wizard?.let { CreateWizard(d,r,it) { wizard=null } }
    action?.let { Confirm(d,it,r.title(),config) { action=null; reload++ } }
}

@Composable fun Tasks(d: Deck) {
    val direct=d.showTask
    var selected by remember(direct) { mutableStateOf<JSONObject?>(null) }
    val time=remember {java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT)}
    val api=checkNotNull(d.api)
    val nodes=d.resources.filter {it.kind=="node" && it.str("status")=="online"}.map {it.node}.sorted()
    var filter by remember {mutableStateOf<TaskFilter?>(null)}
    var show by remember {mutableStateOf(false)}
    var limit by remember(filter) {mutableIntStateOf(100)}
    var revision by remember {mutableIntStateOf(0)}
    var filtered by remember(filter,limit) {mutableStateOf(listOf<JSONObject>())}
    var errors by remember(filter) {mutableStateOf("")}
    var loading by remember {mutableStateOf(false)}
    var more by remember(filter) {mutableStateOf(false)}
    if(show) FilterDialog(nodes,filter,{filter=it;show=false;d.runningOnly=false;revision++}) {show=false}
    LaunchedEffect(filter,nodes,limit,d.taskRevision,revision) {
        loading=false
        val f=filter ?: return@LaunchedEffect
        val targets=if(f.node.isEmpty()) nodes else listOf(f.node)
        loading=true
        errors=""
        val problems=mutableListOf<String>()
        val rows=mutableListOf<JSONObject>()
        more=false
        if(targets.isEmpty()) problems.add("Keine Online-Knoten sichtbar")
        for(n in targets) {
            try {
                val part=api.request("/nodes/${n.segment()}/tasks",fields=f.params(limit)).rows()
                rows.addAll(part)
                if(part.size>=limit) more=true
            } catch(e:CancellationException) {throw e}
            catch(e:Exception) {problems.add("$n · ${e.message}")}
        }
        filtered=rows.distinctBy {it.str("upid")}.sortedByDescending {it.optLong("starttime")}
        errors=problems.joinToString("\n")
        loading=false
    }
    val runningOnly=d.runningOnly
    val runningTasks=d.tasks.filterNot {it.has("endtime")}
    val tasks=if(filter!=null) filtered else if(runningOnly) runningTasks else d.tasks
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max=840.dp).fillMaxSize(),contentPadding=PaddingValues(horizontal=14.dp,vertical=6.dp)) {
            item {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                    Heading("Aufgaben")
                    TextButton({show=true}) {Text(if(filter==null)"Filter" else "Filter aktiv")}
                    if(filter!=null) TextButton({revision++},enabled=!loading) {Text("Neu laden")}
                    else if(!d.tasksRestricted) FilterChip(runningOnly,{d.runningOnly=!runningOnly},{Text("Laufend · ${runningTasks.size}")})
                }
                if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if(filter!=null && errors.isNotEmpty()) WarningLine(errors)
                else if(filter==null && d.tasksRestricted) Muted("Keine Berechtigung für die Aufgabenliste")
                else if(tasks.isEmpty()) Muted(if(runningOnly)"Keine laufenden Aufgaben" else "Keine Aufgaben vorhanden")
            }
            items(tasks) { task ->
                val status=task.str("status")
                val active=!task.has("endtime")
                val title=listOf(task.kind,task.str("id")).filter {it.isNotEmpty()}.joinToString(" · ")
                val detail=time.format(java.util.Date(task.optLong("starttime")*1000))
                Row(Modifier.fillMaxWidth().clickable(onClickLabel="Protokoll öffnen") {selected=task}
                    .padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end=6.dp)) {
                        Text(title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
                        Muted("${task.node} · $detail · ${task.str("user")}")
                        if(!active && status.isNotBlank() && status!="OK")
                            Text(status,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
                    }
                    when {
                        active -> StatusLabel("Läuft",MaterialTheme.colorScheme.primary)
                        status=="OK" -> StatusLabel("OK")
                        status.isBlank() -> StatusLabel("Beendet",MaterialTheme.colorScheme.onSurfaceVariant)
                        status.startsWith("WARN") -> StatusLabel("Warnung",MaterialTheme.colorScheme.primary)
                        else -> StatusLabel("Fehler",MaterialTheme.colorScheme.error)
                    }
                    Text("  ›",color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=20.sp)
                }
                HorizontalDivider()
            }
            if(filter!=null && more && !loading) item {TextButton({limit+=100}) {Text("Weitere Aufgaben laden")}}
        }
    }
    (direct ?: selected?.let { "/nodes/${it.node.segment()}/tasks/${it.str("upid").segment()}" })?.let { path ->
        val t=selected ?: d.tasks.firstOrNull { taskPath(it.str("upid"))==path }
        fun dismiss() { selected=null;d.showTask=null }
        val api=d.api!!
        var log by remember { mutableStateOf("") }
        var running by remember { mutableStateOf(false) }
        var stop by remember { mutableStateOf(false) }
        LaunchedEffect(path) {
            try {
                do {
                    val status=api.request("$path/status") as JSONObject
                    running=status.str("status")=="running"
                    log=api.request("$path/log",fields=mapOf("limit" to "1000")).rows().joinToString("\n") {it.str("t")} +
                        "\n" + status.str("exitstatus")
                    if(running) delay(2000)
                } while(running)
            } catch(e: Exception) {log=e.message.orEmpty()}
        }
        AlertDialog(onDismissRequest={dismiss()},title={Text(t?.kind ?: "Aufgabenprotokoll")},text={
            Text(log,Modifier.verticalScroll(rememberScrollState()),fontFamily=FontFamily.Monospace,fontSize=12.sp)
        },confirmButton={TextButton({dismiss()}) {Text("Schließen")}},dismissButton={
            if(running) TextButton({stop=true}) {Text("Stoppen")}
        })
        if(stop) Confirm(d,Action("Task abbrechen",path,"DELETE"),t?.str("upid") ?: path) {stop=false}
    }
}

@Composable fun BackupPlans(d: Deck) {
    var show by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf(listOf<JSONObject>()) }
    var pending by remember { mutableStateOf<Action?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    val api = d.api!!
    val path = "/cluster/backup"
    TextButton({show=!show}) {Text(if(show) "Zeitpläne ausblenden" else "Backup-Zeitpläne verwalten")}
    if (!show) return
    LaunchedEffect(revision) {
        try {
            entries=api.request(path).rows()
            error=""
        } catch(e: Exception) {error=e.message.orEmpty()}
    }
    if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
    OutlinedButton({
        pending=Action("Backup planen",path,fixed=mapOf("mode" to "snapshot"),inputs=listOf(
            Input("vmid","Gast-IDs mit Komma getrennt"),Input("storage","Backup-Storage"),
            Input("schedule","Zeitplan","daily")))
    }) {Text("Neuer Zeitplan")}
    entries.forEach { job ->
        val id=job.str("id")
        val item="$path/${id.segment()}"
        Text(job.str("schedule")+" · "+job.str("storage"))
        Muted(id+" · "+job.str("vmid").ifBlank { "Gruppenauswahl" })
        Strip {
            TextButton({pending=Action("Zeit ändern",item,"PUT",inputs=listOf(
                Input("schedule","Zeitplan",job.str("schedule"))),target=id)}) {Text("Bearbeiten")}
            TextButton({pending=Action("Zeitplan löschen",item,"DELETE",target=id)}) {Text("Löschen")}
        }
    }
    pending?.let { Confirm(d,it,"Cluster") {pending=null; revision++} }
}
