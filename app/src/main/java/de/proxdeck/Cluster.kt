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

internal fun clusterForm(join:Boolean,host:String):AdminForm {
    val common=listOf(FormField("link0","Lokale Corosync-IP"),FormField("_check","Zur Bestätigung $host eingeben"))
    return AdminForm(if(join)"Cluster beitreten" else "Cluster erstellen",host,
        if(join)"/cluster/config/join" else "/cluster/config","POST",
        (if(join) listOf(FormField("hostname","Bestehender Cluster-Knoten"),
            FormField("fingerprint","Bestätigter SHA-256-Fingerabdruck"),
            FormField("password","root@pam-Passwort des Zielclusters",secret=true))
        else listOf(FormField("clustername","Clustername")))+common,
        warning=if(join)"Der Beitritt ersetzt die lokale Clusterkonfiguration und kann Zertifikat und Sitzung ändern. Nur auf einem leeren Knoten mit gesicherter Konfiguration ausführen."
            else "Dieser Knoten wird der erste Clusterknoten. Corosync-IP und Netzwerk vorab prüfen.",
        validate={p->
            require(p["_check"]==host) {"Hostnamen exakt eingeben"}
            if(join) require(p.getValue("fingerprint").matches(Regex("([a-fA-F0-9]{2}:){31}[a-fA-F0-9]{2}"))) {"SHA-256 prüfen"}
            else validateName(p.getValue("clustername"))
        },before={api,_->
            val status=api.request("/cluster/status").rows()
            require(status.count {it.kind=="node"}==1 && status.none {it.kind=="cluster"}) {"Kein Einzelknoten mehr"}
            if(join) require(api.request("/cluster/resources").rows().none {it.guest}) {"Knoten enthält noch Gäste"}
        })
}

internal val haStates=mapOf("ignored" to "Ignoriert","started" to "Gestartet","stopped" to "Gestoppt","disabled" to "Deaktiviert")
internal const val HA="/cluster/ha/resources"
internal const val REPL="/cluster/replication"
internal fun haForm(guests:Values,item:JSONObject?=null):AdminForm {
    val sid=item?.str("sid")
    val state=when(val value=item?.str("state")) {null->"ignored";"enabled",""->"started";else->value}
    return AdminForm(if(sid==null)"HA-Ressource hinzufügen" else "HA-Sollzustand",sid ?: "Cluster",
        if(sid==null)HA else "$HA/${sid.segment()}",if(sid==null)"POST" else "PUT",
        buildList {
            if(sid==null) add(FormField("sid","Gast",choices=guests))
            add(FormField("state","Sollzustand",state,choices=haStates))
            add(FormField("max_restart","Neustartversuche",item?.str("max_restart").orEmpty().ifEmpty {"1"}))
            add(FormField("max_relocate","Standortwechsel",item?.str("max_relocate").orEmpty().ifEmpty {"1"}))
        },fixed=item?.digestFields().orEmpty(),warning="HA kann den Gast starten oder stoppen. Ignorierte Gäste bleiben außerhalb der HA-Steuerung.",
        validate={p->listOf("max_restart","max_relocate").forEach {require((p[it]?.toIntOrNull() ?: -1)>=0){"Ganze Zahl ab 0 eingeben"}}})
}
internal fun JSONObject.digestFields()=str("digest").takeIf {it.isNotBlank()}?.let {mapOf("digest" to it)}.orEmpty()

internal fun replicationForm(guests:List<JSONObject>,nodes:List<String>,item:JSONObject?=null):AdminForm {
    val id=item?.str("id")
    return AdminForm(if(id==null)"Replikation einrichten" else "Replikation bearbeiten",id ?: "Cluster",
        if(id==null)REPL else "$REPL/${id.segment()}",if(id==null)"POST" else "PUT",
        buildList {
            if(id==null) {
                add(FormField("id","Job-ID · Gast-ID und Nummer",choices=guests.associate {it.str("vmid")+"-0" to it.title()},allowText=true))
                add(FormField("target","Zielknoten",choices=nodes.associateWith {it}))
            }
            add(FormField("schedule","Zeitplan",item?.str("schedule").orEmpty().ifEmpty {"*/15"},
                choices=mapOf("*/15" to "15 Min.","hourly" to "Stündlich","daily" to "Täglich"),allowText=true))
            add(FormField("disable","Auftrag",if(item==null || item.flag("disable"))"1" else "0",
                choices=mapOf("1" to "Deaktiviert","0" to "Aktiv")))
        },fixed=item?.digestFields() ?: mapOf("type" to "local"),
        warning="Replikation benötigt kompatiblen lokalen Speicher wie ZFS auf beiden Knoten.",
        validate={p-> if(id==null) {
            val job=p.getValue("id")
            require(job.matches(Regex("[1-9][0-9]{2,8}-[0-9]{1,9}"))) {"Beispiel für eine Job-ID · 103-0"}
            val guest=guests.firstOrNull {it.str("vmid")==job.substringBefore('-')}
            require(guest!=null && guest.node!=p["target"]) {"Anderen Zielknoten und vorhandenen Gast wählen."}
        }})
}

@Composable internal fun ClusterAdmin(d:Deck) {
    val api=checkNotNull(d.api)
    var tab by remember {mutableStateOf("")}
    var revision by remember {mutableIntStateOf(0)}
    var form by remember {mutableStateOf<AdminForm?>(null)}
    val nodes=d.resources.filter {it.kind=="node" && it.str("status")=="online"}.map {it.node}
    val guests=d.resources.filter {it.guest && !it.flag("template")}.sortedBy {it.optInt("vmid")}
    OptionRow("Cluster verwalten",if(tab.isEmpty())"Mitglieder, HA, Replikation und Firewall" else "Einklappen") {
        tab=if(tab.isEmpty())"nodes" else ""
    }
    if(tab.isEmpty()) return
    Choices(tab,mapOf("nodes" to "Cluster","ha" to "HA","rep" to "Replikation","fw" to "Firewall")) {tab=it}
    key(tab) {
        val request=Triple(tab,revision,d.taskRevision)
        when(tab) {
            "nodes" -> Fetch(request,{api.request("/cluster/status").rows()}) {status->
                val cluster=status.firstOrNull {it.kind=="cluster"}
                val members=status.filter {it.kind=="node"}
                if(cluster!=null) {
                    Heading(cluster.str("name"))
                    Fact("Quorum",if(cluster.flag("quorate"))"Erreicht" else "Fehlt")
                    Fact("Konfiguration",cluster.str("version"))
                    members.forEach {m->Fact(m.str("name"),m.str("ip")+" · "+if(m.flag("online"))"Online" else "Offline")}
                    Fetch(request,{api.request("/cluster/options") as JSONObject}) {options->
                        val description=options.str("description")
                        OptionRow("Beschreibung",description.ifEmpty {"Hinzufügen"}) {
                            form=AdminForm("Beschreibung ändern",cluster.str("name"),"/cluster/options","PUT",
                                listOf(FormField("description","Beschreibung",description)))
                        }
                    }
                    Reports(d,listOf("Corosync" to "/cluster/config/totem","Quorum-Gerät" to "/cluster/config/qdevice"))
                } else if(members.size==1) {
                    Muted("Einzelknoten · ${members.first().str("name")}")
                    OptionRow("Cluster erstellen") {form=clusterForm(false,api.host.host)}
                    OptionRow("Beitreten",danger=true) {form=clusterForm(true,api.host.host)}
                } else Muted("Mitgliedschaft nicht verfügbar")
            }
            "ha" -> Fetch(request,{api.request(HA).rows()}) {entries->
                val available=guests.associate { (if(it.kind=="qemu")"vm:" else "ct:")+it.str("vmid") to it.title() }
                    .filterKeys {sid->entries.none {it.str("sid")==sid}}
                OutlinedButton({form=haForm(available)},enabled=available.isNotEmpty()) {Text("Ressource hinzufügen")}
                if(entries.isEmpty()) Muted("Keine sichtbaren HA-Ressourcen")
                entries.forEach {e->
                    val id=e.str("sid")
                    val path="$HA/${id.segment()}"
                    var show by remember(id){mutableStateOf(false)}
                    OptionRow(id,e.str("state")){show=!show}
                    if(show) Fetch(path to revision,{api.request(path) as JSONObject}) {item->
                        Fact("Sollzustand",item.str("state"))
                        Strip {
                            TextButton({form=haForm(available,item.put("sid",id))}) {Text("Ändern")}
                            TextButton({form=AdminForm("Aus HA entfernen",id,path,"DELETE")}){Text("Entfernen")}
                        }
                    }
                }
                Reports(d,listOf("HA-Status" to "/cluster/ha/status/current"))
            }
            "rep" -> Fetch(request,{api.request(REPL).rows()}) {entries->
                OutlinedButton({form=replicationForm(guests,nodes)},enabled=guests.isNotEmpty() && nodes.size>1) {Text("Neuer Auftrag")}
                if(entries.isEmpty()) Muted("Keine sichtbaren Replikationen")
                entries.forEach {e->
                    val id=e.str("id")
                    val path="$REPL/${id.segment()}"
                    var show by remember(id){mutableStateOf(false)}
                    OptionRow(id+" → "+e.str("target"),e.str("schedule")+if(e.flag("disable"))" · Deaktiviert" else ""){show=!show}
                    if(show) Fetch(path to revision,{api.request(path) as JSONObject}) {item->
                        Fact("Quelle",item.str("source"))
                        Strip {
                            TextButton({form=replicationForm(guests,nodes,item.put("id",id))}) {Text("Bearbeiten")}
                            TextButton({form=AdminForm("Auftrag löschen",id,path,"DELETE",fixed=mapOf("keep" to "1"),
                                warning="Die replizierten Volumes bleiben erhalten.")}) {Text("Löschen")}
                        }
                    }
                }
            }
            "fw" -> FirewallRules(d,"/cluster","Cluster")
        }
        if(tab!="fw") TextButton({revision++}) {Text("Aktualisieren")}
    }
    form?.let {AdminDialog(d,it) {changed->form=null;if(changed)revision++}}
}
