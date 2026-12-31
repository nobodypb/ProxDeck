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

internal fun ruleForm(path:String,title:String,item:JSONObject?=null):AdminForm {
    val rule=item ?: JSONObject()
    val edit=item!=null
    return AdminForm(if(edit)"Regel ändern" else "Regel hinzufügen",title,
        if(edit)"$path/${rule.getInt("pos")}" else path,if(edit)"PUT" else "POST",
        listOf(
            FormField("type","Richtung",rule.str("type").ifEmpty {"in"},choices=mapOf("in" to "Eingang","out" to "Ausgang")),
            FormField("action","Aktion",rule.str("action").ifEmpty {"DROP"},choices=mapOf("ACCEPT" to "ACCEPT","DROP" to "DROP","REJECT" to "REJECT")),
            FormField("source","Quelle · IP oder Netz",rule.str("source"),true),
            FormField("dest","Ziel · IP oder Netz",rule.str("dest"),true),
            FormField("proto","Protokoll",rule.str("proto"),true,mapOf("tcp" to "TCP","udp" to "UDP","icmp" to "ICMP"),allowText=true),
            FormField("dport","Zielport",rule.str("dport"),true),
            FormField("comment","Kommentar",rule.str("comment"),true),
            FormField("enable","Aktiv",if(rule.flag("enable"))"1" else "0",choices=yesNo)
        ),fixed=rule.digestFields(),clearFields=edit,
        warning="Aktive Regeln wirken sofort und können den Zugriff sperren. Leere Adressfelder gelten für alle Adressen.",
        validate={v->
            require(!edit || v.containsKey("digest")) {"Prüfsumme fehlt. Bitte neu laden."}
            require("dport" !in v || v["proto"] in setOf("tcp","udp","sctp","dccp")) {"Für einen Zielport ein Transportprotokoll wählen."}
        })
}

@Composable internal fun FirewallPanel(d:Deck,r:JSONObject) {
    var show by remember(r.base){mutableStateOf(false)}
    Panel {
        OptionRow("Firewall",if(show)"Einklappen" else "Regeln für "+r.title()){show=!show}
        if(show) FirewallRules(d,r.base,r.title())
    }
}

@Composable internal fun FirewallRules(d:Deck,base:String,title:String) {
    val api=checkNotNull(d.api)
    val path="$base/firewall/rules"
    var revision by remember {mutableIntStateOf(0)}
    var form by remember {mutableStateOf<AdminForm?>(null)}
    Fetch(path to revision,{api.request(path).rows()}) {rules->
        Strip {
            OutlinedButton({form=ruleForm(path,title)}){Text("Neue Regel")}
            TextButton({revision++}) {Text("Aktualisieren")}
        }
        if(rules.isEmpty()) Muted("Keine sichtbaren Regeln")
        rules.forEach {rule->
            val pos=rule.getInt("pos")
            var show by remember(pos,revision) {mutableStateOf(false)}
            val enabled=rule.flag("enable")
            val subject="$title · #$pos ${rule.str("type")} ${rule.str("action")}"
            val summary=listOf("source","dest","proto","dport","comment").map {rule.str(it)}.filter {it.isNotBlank()}.joinToString(" · ")
            HorizontalDivider()
            OptionRow("#$pos  ${rule.str("type").uppercase()}  ${rule.str("action")}",
                (if(enabled)"Aktiv" else "Aus")+" · "+summary){show=!show}
            if(show) {
                for((key,name) in mapOf("source" to "Quelle","dest" to "Ziel","proto" to "Protokoll","dport" to "Zielport",
                    "sport" to "Quellport","macro" to "Makro","iface" to "Schnittstelle","comment" to "Kommentar")) Fact(name,rule.str(key))
                val digest=rule.digestFields()
                if(digest.isEmpty()) WarningLine("Regeln ohne Prüfsumme sind hier schreibgeschützt.")
                else Strip {
                    TextButton({form=AdminForm(if(enabled)"Deaktivieren" else "Aktivieren","$subject · $summary","$path/$pos","PUT",
                        fixed=digest+("enable" to if(enabled)"0" else "1"),warning="Die Änderung wirkt sofort und kann den Zugriff sperren.")}) {
                        Text(if(enabled)"Deaktivieren" else "Aktivieren")
                    }
                    if(rule.str("type") in listOf("in","out") && rule.str("macro").isEmpty())
                        TextButton({form=ruleForm(path,subject,rule)}) {Text("Bearbeiten")}
                    TextButton({form=AdminForm("Reihenfolge ändern",subject,"$path/$pos","PUT",
                        listOf(FormField("moveto","Neue Position",pos.toString())),fixed=digest,
                        warning="Eine frühere Regel kann spätere Regeln übersteuern.",
                        validate={require(it["moveto"]?.toIntOrNull() in rules.indices) {"Ungültige Position"}})}) {Text("Verschieben")}
                    TextButton({form=AdminForm("Regel löschen","$subject · $summary","$path/$pos","DELETE",fixed=digest)}) {Text("Löschen")}
                }
            }
        }
    }
    form?.let { AdminDialog(d,it){changed->form=null;if(changed)revision++} }
}

internal fun networkForm(path:String,node:String,kind:String,item:JSONObject?=null):AdminForm {
    val iface=item?.str("iface")
    val old=item ?: JSONObject()
    val bridge=kind=="bridge"
    val fields=buildList {
        if(item==null) add(FormField("iface",if(bridge)"Bridge · z. B. vmbr1" else "VLAN · z. B. vmbr0.20"))
        if(bridge) {
            add(FormField("bridge_ports","Bridge-Ports",old.str("bridge_ports"),true))
            add(FormField("bridge_vlan_aware","VLAN-fähig",if(old.flag("bridge_vlan_aware"))"1" else "0",choices=yesNo))
        }
        if(kind=="vlan" && item==null) {
            add(FormField("vlan-raw-device","Basis-Schnittstelle"))
            add(FormField("vlan-id","VLAN-ID"))
        }
        add(FormField("cidr","IPv4/CIDR",old.str("cidr"),true))
        add(FormField("gateway","IPv4-Gateway",old.str("gateway"),true))
        add(FormField("mtu","MTU",old.str("mtu"),true))
        add(FormField("autostart","Automatisch starten",if(item==null || old.flag("autostart"))"1" else "0",choices=yesNo))
    }
    return AdminForm(if(item!=null)"Schnittstelle ändern" else if(bridge)"Linux-Bridge anlegen" else "VLAN anlegen",
        listOfNotNull(node,iface).joinToString(" · "),if(iface!=null)"$path/${iface.segment()}" else path,
        if(item==null)"POST" else "PUT",fields,fixed=mapOf("type" to kind),clearFields=item!=null,
        warning="Die Änderung wird vorgemerkt. Sie kann auch beim nächsten Neustart wirksam werden.",
        validate={p->
            if(bridge && item==null) require(p.getValue("iface").matches(Regex("vmbr[0-9]+"))) {"Bridge-Namen prüfen"}
            if(p.containsKey("vlan-id")) require(p["vlan-id"]?.toIntOrNull() in 1..4094) {"VLAN-ID 1 bis 4094"}
            p["cidr"]?.let {require(it.substringAfter('/',"").toIntOrNull() in 0..32 &&
                it.substringBefore('/').split('.').let {a->a.size==4 && a.all {part->part.toIntOrNull() in 0..255}}) {"IPv4-Adresse mit Präfix eingeben"}}
        })
}

internal fun networkCommit(node:String,path:String,changes:String,apply:Boolean):AdminForm {
    require(changes.isNotBlank())
    return AdminForm(if(apply)"Netzwerk anwenden" else "Vormerkungen verwerfen",node,path,if(apply)"PUT" else "DELETE",
        listOf(FormField("_node","Knotenname zur Bestätigung")),
        warning=(if(apply)"Alle Netzwerkänderungen werden jetzt aktiv. Zugang über eine unabhängige Konsole sichern."
            else "Alle vorgemerkten Netzwerkänderungen werden verworfen, auch die anderer Administratoren.")+"\n\n"+changes,
        validate={require(it["_node"]==node) {"Knotennamen prüfen"}},before={api,_->
            require(api.network(path).str("changes")==changes) {"Vormerkungen geändert. Bitte neu laden und erneut prüfen."}
        })
}

@Composable internal fun NetworkPanel(d:Deck,r:JSONObject) {
    val api=checkNotNull(d.api)
    val path=r.base+"/network"
    var expanded by remember(path) {mutableStateOf(false)}
    var form by remember {mutableStateOf<AdminForm?>(null)}
    var revision by remember {mutableIntStateOf(0)}
    Panel {
        OptionRow("Netzwerk",if(expanded)"Einklappen" else "Schnittstellen, Linux-Bridges und VLANs"){expanded=!expanded}
        if(expanded) Fetch(Triple(path,revision,d.taskRevision),{api.network(path)}) {result->
            Strip {
                OutlinedButton({form=networkForm(path,r.node,"bridge")}) {Text("+ Bridge")}
                OutlinedButton({form=networkForm(path,r.node,"vlan")}) {Text("+ VLAN")}
                TextButton({revision++}) {Text("Neu laden")}
            }
            result.opt("data").rows().forEach {item->
                val name=item.str("iface")
                val editable=item.kind in listOf("bridge","eth","vlan") && item.str("method")!="dhcp"
                var detail by remember(name) {mutableStateOf(false)}
                OptionRow(name+" · "+item.kind,(if(item.flag("active"))"Aktiv" else "Inaktiv")+" · "+item.str("cidr")){detail=!detail}
                if(detail) {
                    Fact("IPv6",item.str("cidr6"))
                    Fact("Ports",item.str("bridge_ports"))
                    Fact("Gateway",item.str("gateway"))
                    Fact("MTU",item.str("mtu"))
                    Strip {
                        if(editable) TextButton({form=networkForm(path,r.node,item.kind,item)}) {Text("Ändern")}
                        if(item.kind in listOf("bridge","vlan")) TextButton({form=AdminForm("Schnittstelle entfernen",
                            "${r.node} · $name","$path/${name.segment()}","DELETE",
                            warning="Entfernung vormerken. Betroffene Gäste und Verwaltungszugang prüfen.")}) {Text("Entfernen")}
                    }
                }
            }
            val changes=result.str("changes")
            if(changes.isNotBlank()) {
                Heading("Vorgemerkte Änderungen")
                Text(changes,Modifier.horizontalScroll(rememberScrollState()),fontFamily=FontFamily.Monospace,fontSize=12.sp)
                Strip {
                    TextButton({form=networkCommit(r.node,path,changes,true)}) {Text("Anwenden")}
                    TextButton({form=networkCommit(r.node,path,changes,false)}) {Text("Verwerfen")}
                }
            }
        }
    }
    form?.let {AdminDialog(d,it) {changed->form=null;if(changed)revision++}}
}
