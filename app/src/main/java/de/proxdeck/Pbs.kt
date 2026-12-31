package de.proxdeck

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

internal data class BackupPath(val store:String,val ns:String="",val type:String="",val id:String="",val time:Long=0) {
    init {
        require(store.isNotBlank() && store !in setOf(".","..") && '/' !in store)
        require(type.isEmpty()==id.isEmpty() && time>=0 && (time==0L || id.isNotEmpty()))
    }
    val base get()="/admin/datastore/${store.segment()}"
    val group get()="$type/$id"
    val fields get()=buildMap {
        if(ns.isNotEmpty())put("ns",ns)
        if(id.isNotEmpty()) {put("backup-type",type);put("backup-id",id)}
        if(time>0)put("backup-time",time.toString())
    }
    suspend fun read(api:Api,part:String)=api.request("$base/$part",fields=fields)
    suspend fun preview(api:Api,keep:Int):List<JSONObject> {
        require(keep>0 && id.isNotBlank() && time==0L)
        return api.request("$base/prune","POST",fields+mapOf("dry-run" to "1","keep-last" to keep.toString(),"use-task" to "0")).rows()
    }
    suspend fun change(api:Api,action:BackupAction):String? {
        require(time>0)
        return when(action) {
            BackupAction.Verify -> api.request("$base/verify","POST",fields+("ignore-verified" to "0")) as String
            BackupAction.Protect, BackupAction.Release -> {
                api.request("$base/protected","PUT",fields+("protected" to if(action==BackupAction.Protect)"1" else "0"))
                null
            }
        }
    }
}
internal enum class BackupAction(val label:String) {
    Verify("Verifizierung starten"), Protect("Löschschutz aktivieren"), Release("Löschschutz aufheben")
}
private fun moment(seconds:Long)=if(seconds<=0)"—" else
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(seconds*1000))

@Composable internal fun BackupServer(d:Deck) {
    val api=d.backupApi
    if(api==null) BackupLogin(d) else key(api) { BackupBrowser(d,api) }
}

@Composable private fun BackupLogin(d:Deck) {
    val prefs=remember {d.app.getSharedPreferences("pbs",0)}
    val profiles=remember {prefs.getString("profiles",null)?.let {runCatching {JSONObject(decrypted(it))}.getOrNull()} ?: JSONObject()}
    var servers by remember {mutableStateOf(profiles.keys().asSequence().toList())}
    var address by remember {mutableStateOf(servers.firstOrNull().orEmpty())}
    var user by remember {mutableStateOf(profiles.optJSONObject(address)?.str("user") ?: "root@pam")}
    var password by remember {mutableStateOf("")}
    var otp by remember {mutableStateOf("")}
    var forget by remember {mutableStateOf(false)}
    val server=runCatching {backupOrigin(address)}.getOrNull()
    val pin=profiles.optJSONObject(server.toString())?.str("pin")
    val cert=d.review?.takeIf {it.server==server}
    fun save() {
        prefs.edit().putString("profiles",encrypted(profiles.toString())).apply()
        servers=profiles.keys().asSequence().toList()
    }
    fun back() {
        if(!d.busy) {d.review=null;d.backupOpen=false}
    }
    fun connect()=d.runAction {
        val url=requireNotNull(server) {"Bitte HTTPS-Host und Port prüfen."}
        val accepted=pin ?: cert?.takeIf {it.previous==null}?.leaf?.sha256()
        val client=Api(url,user.trim(),fingerprint=accepted,pbs=true)
        d.review=null
        try {
            if('!' in user)client.setToken(password) else client.login(password,otp.trim())
            client.request("/version")
            profiles.put(url.toString(),JSONObject().put("user",client.user).put("pin",requireNotNull(accepted)))
            save()
            password="";otp=""
            d.backupApi=client
        } finally {if(d.backupApi!==client)client.close()}
    }
    BackHandler {back()}
    Sheet {
        TextButton(::back,enabled=!d.busy){Text("← Proxmox VE")}
        Heading("Proxmox Backup Server")
        UpdateHint(d.updates)
        if(servers.isNotEmpty())Choices(server.toString(),servers.associateWith {it.removePrefix("https://").trimEnd('/')}) {
            if(!d.busy) {address=it;user=profiles.getJSONObject(it).str("user");password="";otp="";d.review=null}
        }
        Panel {
            Field("Server · Standardport 8007",address){if(!d.busy){address=it;password="";otp="";d.review=null}}
            Field("Benutzer@Realm oder Token-ID",user){if(!d.busy){user=it;password="";otp=""}}
            Field(if('!' in user)"Token-Geheimnis" else "Passwort",password,true){if(!d.busy)password=it}
            if('!' !in user)SecretField("TOTP · optional",otp,true){if(!d.busy)otp=it}
            if(cert!=null) {
                if(cert.previous!=null) WarningLine("Zertifikat geändert. Anmeldung gesperrt. Änderung unabhängig überprüfen.")
                Heading("SHA-256 · ${cert.server.host}")
                Text(cert.leaf.sha256(),style=MaterialTheme.typography.bodyMedium)
                Muted("Mit dem Fingerabdruck am Backup Server vergleichen. Nur bei Übereinstimmung bestätigen.")
            }
            Button({connect()},Modifier.fillMaxWidth(),enabled=!d.busy && cert?.previous==null &&
                user.isNotBlank() && password.isNotBlank() && address.isNotBlank()) {
                Text(if(cert==null)"Verbinden" else "Fingerabdruck bestätigen und anmelden")
            }
            if(pin!=null)TextButton({forget=true},enabled=!d.busy){Text("Server und Zertifikat vergessen")}
        }
        Muted("Nur Adresse, Benutzerkennung und Fingerabdruck werden verschlüsselt gespeichert.")
    }
    if(forget)AlertDialog(onDismissRequest={forget=false},title={Text("$server vergessen?")},
        confirmButton={TextButton({
            profiles.remove(server.toString());save();forget=false;password="";otp="";d.review=null
        }){Text("Vergessen")}},dismissButton={TextButton({forget=false}){Text("Abbrechen")}})
}

@Composable private fun BackupBrowser(d:Deck,api:Api) {
    var tab by remember {mutableStateOf("stores")}
    var path by remember {mutableStateOf<BackupPath?>(null)}
    var task by remember {mutableStateOf("")}
    var refresh by remember {mutableIntStateOf(0)}
    val p=path
    fun back() {
        if(d.busy)return
        when {
            task.isNotEmpty()->task=""
            p==null->{api.close();d.backupApi=null}
            p.time>0->path=p.copy(time=0)
            p.id.isNotEmpty()->path=BackupPath(p.store,p.ns)
            else->path=null
        }
    }
    BackHandler {back()}
    Column(Modifier.fillMaxSize().padding(horizontal=10.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            TextButton(::back,enabled=!d.busy){Text(if(task.isBlank() && p==null)"Abmelden" else "← Zurück")}
            Spacer(Modifier.weight(1f))
            TextButton({refresh++},enabled=!d.busy){Text("Aktualisieren")}
        }
        Muted("PBS · ${api.host.host} · ${api.user}")
        if(p==null && task.isBlank())UpdateHint(d.updates)
        if(p==null && task.isBlank())Choices(tab,mapOf("stores" to "Datastores","jobs" to "Jobs","tasks" to "Tasks")){tab=it}
        key(p,task,tab,refresh) {
            Sheet {
                when {
                    task.isNotEmpty()->BackupTask(api,task)
                    p==null && tab=="tasks"->BackupTasks(api){task=it}
                    p==null && tab=="jobs"->BackupJobs(api){task=it}
                    p==null->BackupStores(api){path=BackupPath(it)}
                    else->{
                        Heading(p.store + "  /  " + p.ns.ifBlank {"Root"} + if(p.id.isEmpty())"" else "  /  ${p.group}")
                        when {
                            p.time>0->Snapshot(d,api,p){if(it!=null)task=it else refresh++}
                            p.id.isNotEmpty()->Snapshots(api,p){path=it}
                            else->BackupGroups(api,p){path=it}
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun BackupStores(api:Api,open:(String)->Unit) {
    Fetch(api,{
        val usage=optionalReport {api.request("/status/datastore-usage").rows()}.orEmpty()
        usage.ifEmpty {api.request("/admin/datastore").rows()}
    }) {rows->
        if(rows.isEmpty())Muted("Keine sichtbaren Datastores")
        for(s in rows)Panel {
            val name=s.getString("store")
            OptionRow(name,s.str("comment")){open(name)}
            if(s.str("error").isNotBlank())WarningLine(s.str("error"))
            val total=s.optLong("total")
            if(total>0 && !s.isNull("used")) {
                val used=s.getDouble("used")
                val ratio=used/total
                LinearProgressIndicator(progress={ratio.toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                Fact("Belegt","${sizeText(used)} / ${sizeText(total.toDouble())} · %.1f %%".format(ratio*100))
                if(!s.isNull("avail"))Fact("Verfügbar",sizeText(s.getDouble("avail")))
            } else Muted("Keine Kapazitätsdaten")
        }
    }
}

@Composable private fun BackupGroups(api:Api,p:BackupPath,open:(BackupPath)->Unit) {
    Fetch(p,{api.request("${p.base}/namespace").rows()}) {rows->
        if(rows.any {it.str("ns").isNotEmpty()})Choices(p.ns,
            mapOf("" to "Root")+rows.associate {it.str("ns") to it.str("ns").ifBlank {"Root"}}){open(p.copy(ns=it))}
    }
    var query by remember {mutableStateOf("")}
    Field("Gruppe oder Besitzer suchen",query){query=it}
    Fetch(p,{p.read(api,"groups").rows().sortedByDescending {it.optLong("last-backup")}}) {rows->
        val filtered=rows.filter {r->listOf("backup-type","backup-id","owner","comment").any {r.str(it).contains(query,true)}}
        Muted("${filtered.size} Gruppen")
        for(g in filtered) {
            val path=p.copy(type=g.getString("backup-type"),id=g.getString("backup-id"))
            OptionRow(path.group,"${g.str("backup-count")} Sicherungen · ${moment(g.optLong("last-backup"))}\n${g.str("owner")} ${g.str("comment")}"){open(path)}
        }
    }
}

@Composable private fun Snapshots(api:Api,p:BackupPath,open:(BackupPath)->Unit) {
    var keep by remember {mutableStateOf("3")}
    var preview by remember {mutableStateOf<Int?>(null)}
    Panel {
        Heading("Aufbewahrung simulieren")
        Muted("Es wird nichts gelöscht. Die Vorschau verwendet nur die angegebene Anzahl.")
        Field("Letzte Sicherungen behalten",keep){keep=it;preview=null}
        TextButton({preview=keep.toInt()},enabled=(keep.toIntOrNull() ?: 0)>0){Text("Prune-Vorschau")}
        preview?.let {n->Fetch(n,{p.preview(api,n)}) {rows->
            for(s in rows)Fact(moment(s.optLong("backup-time")),if(s.getBoolean("keep"))"Behalten" else "Würde entfallen")
        }}
    }
    Fetch(p,{p.read(api,"snapshots").rows().sortedByDescending {it.optLong("backup-time")}}) {rows->
        if(rows.isEmpty())Muted("Keine Sicherungen")
        for(s in rows) {
            val time=s.getLong("backup-time")
            val state=s.optJSONObject("verification")?.str("state")
            val desc=listOfNotNull(when(state){
                "ok"->"Geprüft"
                "failed"->"Prüfung fehlgeschlagen"
                else->"Prüfung offen"
            },if(s.optBoolean("protected"))"Geschützt" else null,
                if(!s.isNull("size"))sizeText(s.getDouble("size")) else null).joinToString(" · ")
            OptionRow(moment(time),desc+"\n"+s.str("comment"),danger=state=="failed"){open(p.copy(time=time))}
        }
    }
}

@Composable private fun Snapshot(d:Deck,api:Api,p:BackupPath,done:(String?)->Unit) {
    var action by remember {mutableStateOf<BackupAction?>(null)}
    Heading(moment(p.time))
    Panel {
        Fetch(p,{p.read(api,"protected") as Boolean}) {protected->
            val toggle=if(protected)BackupAction.Release else BackupAction.Protect
            Fact("Löschschutz",if(protected)"Aktiv" else "Inaktiv")
            TextButton({action=toggle},enabled=!d.busy){Text(toggle.label)}
        }
        OutlinedButton({action=BackupAction.Verify},enabled=!d.busy){Text(BackupAction.Verify.label)}
    }
    Panel {
        Fetch(p,{p.read(api,"notes") as String}) {original->
            var text by remember {mutableStateOf(original)}
            OutlinedTextField(text,{text=it},Modifier.fillMaxWidth(),label={Text("Notizen")},minLines=2)
            TextButton({d.runAction {
                api.request("${p.base}/notes","PUT",p.fields+("notes" to text))
                done(null)
            }},enabled=!d.busy && original!=text){Text("Notizen speichern")}
        }
    }
    Panel {
        Heading("Dateien")
        Fetch(p,{p.read(api,"files").rows()}) {rows->
            for(f in rows)Fact(f.getString("filename"),listOfNotNull(f.str("crypt-mode").ifEmpty {null},
                if(f.isNull("size"))null else sizeText(f.getDouble("size"))).joinToString(" · ").ifEmpty {"—"})
        }
    }
    action?.let {a->AlertDialog(onDismissRequest={action=null},title={Text(a.label+"?")},
        text={Text("${p.store} / ${p.ns.ifBlank {"Root"}} / ${p.group}\n${moment(p.time)}"+
            if(a==BackupAction.Release)"\nDie Sicherung kann danach durch Aufbewahrungsregeln gelöscht werden." else "")},
        confirmButton={TextButton({action=null;d.runAction {done(p.change(api,a))}}){Text("Bestätigen")}},
        dismissButton={TextButton({action=null}){Text("Abbrechen")}})}
}

@Composable private fun BackupJobs(api:Api,open:(String)->Unit) {
    var kind by remember {mutableStateOf("verify")}
    Choices(kind,mapOf("verify" to "Verifizieren","sync" to "Sync","prune" to "Prune","gc" to "GC")){kind=it}
    Fetch(kind,{api.request("/admin/$kind").rows()}) {rows->
        if(rows.isEmpty())Muted("Keine sichtbaren Jobs")
        for(j in rows)Panel {
            Heading(j.str("id").ifBlank {j.str("store")})
            Fact("Datastore",j.str("store"))
            Fact("Remote",j.str("remote-store"))
            Fact("Zeitplan",if(j.optBoolean("disable"))"Deaktiviert" else j.str("schedule"))
            if(j.has("last-run-endtime")) Fact("Letzter Lauf",moment(j.optLong("last-run-endtime")))
            val state=j.str("last-run-state")
            if(state.isNotBlank() && state!="OK")WarningLine(state) else Fact("Ergebnis",state)
            if(j.has("next-run"))Fact("Nächster Lauf",moment(j.optLong("next-run")))
            val task=j.str("last-run-upid").ifBlank {j.str("upid")}
            if(task.isNotBlank())TextButton({open(task)}){Text("Task anzeigen")}
        }
    }
}

@Composable private fun BackupTasks(api:Api,open:(String)->Unit) {
    Fetch(api,{api.request("/nodes/localhost/tasks",fields=mapOf("limit" to "50")).rows()}) {rows->
        if(rows.isEmpty())Muted("Keine sichtbaren Tasks")
        for(t in rows) {
            val state=t.str("status").ifEmpty {if(t.has("endtime"))"Unbekannt" else "Läuft"}
            OptionRow(t.str("worker_type")+" "+t.str("worker_id"),moment(t.optLong("starttime"))+" · "+state,
                danger=t.has("endtime") && state!="OK"){open(t.getString("upid"))}
        }
    }
}

@Composable private fun BackupTask(api:Api,upid:String) {
    val base="/nodes/localhost/tasks/${upid.segment()}"
    Fetch(upid,{api.request("$base/status") as JSONObject}) {t->
        Heading(t.str("worker_type")+" "+t.str("worker_id"))
        Fact("Status",t.str("exitstatus").ifEmpty {t.str("status")})
        Fact("Beginn",moment(t.optLong("starttime")))
        Fact("Benutzer",t.str("user"))
    }
    Panel {
        Heading("Protokoll · erste 200 Zeilen")
        Fetch(upid,{api.request("$base/log",fields=mapOf("limit" to "200")).rows()}) {rows->
            Text(rows.joinToString("\n"){it.str("t")}.ifBlank {"Keine Einträge"},style=MaterialTheme.typography.bodySmall)
        }
    }
}
