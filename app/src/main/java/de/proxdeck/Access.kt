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

internal fun secondFactor(method:String,otp:String):String {
    when(method){
        "totp" -> require(otp.matches(Regex("[0-9]{6,8}"))) {"Aktuellen TOTP-Code eingeben."}
        "recovery" -> require(otp.matches(Regex("[a-zA-Z0-9-]{8,128}"))) {"Wiederherstellungscode eingeben."}
        "yubico" -> require(otp.matches(Regex("[a-zA-Z0-9]{32,64}"))) {"Yubico OTP eingeben."}
        else -> error("Unbekannte Anmeldemethode")
    }
    return "$method:$otp"
}

internal fun userForm(item:JSONObject?):AdminForm {
    val id=item?.str("userid")
    val path="/access/users"
    val fields=buildList {
        if(item==null) {
            add(FormField("userid","Benutzer@Realm"))
            add(FormField("password","Passwort für @pve",optional=true,secret=true))
        }
        add(FormField("email","E-Mail",item?.str("email").orEmpty(),true))
        add(FormField("groups","Gruppen mit Komma trennen",item?.listText("groups").orEmpty(),true))
        add(FormField("enable","Aktiv",if(item?.flag("enable",true)==false)"0" else "1",choices=yesNo))
        add(FormField("comment","Kommentar",item?.str("comment").orEmpty(),true))
    }
    return AdminForm(if(id==null)"Benutzer anlegen" else "Benutzer ändern",id ?: "Cluster",
        if(id==null) path else "$path/${id.segment()}",if(id==null)"POST" else "PUT",fields,
        validate={p->
            if(id==null) {
                val name=p.getValue("userid")
                require(name.matches(Regex("[^ @/:]+@[a-zA-Z0-9._-]+"))) {"Benutzer und Realm prüfen."}
                require(name.endsWith("@pve")==p.containsKey("password")) {"Nur für @pve ist ein Passwort erforderlich und zulässig."}
            }
        })
}

internal fun tokenForm(owner:String)=AdminForm("API-Token anlegen",owner,"/access/users/${owner.segment()}/token","POST",
    listOf(FormField("_token","Token-ID"),FormField("comment","Kommentar",optional=true),
        FormField("expire","Ablauf · Unix-Zeit, 0 für unbegrenzt","0")),
    fixed=mapOf("privsep" to "1"),token=true,warning="Separate Berechtigungen. Nach dem Erstellen die benötigten ACLs zuweisen.",
    validate={validateName(it.getValue("_token"));require((it["expire"]?.toLongOrNull() ?: -1)>=0){"Ablaufzeit prüfen"}})

internal fun groupRoleForm(role:Boolean,item:JSONObject?):AdminForm {
    val key=if(role)"roleid" else "groupid"
    val id=item?.str(key)
    val title=if(role)"Rolle" else "Gruppe"
    val path=if(role)"/access/roles" else "/access/groups"
    return AdminForm(title+if(id==null)" anlegen" else " bearbeiten",id ?: "Cluster",
        if(id==null)path else "$path/${id.segment()}",if(id==null)"POST" else "PUT",buildList {
            if(id==null) add(FormField(key,"Name"))
            if(role) add(FormField("privs","Rechte · z. B. VM.Audit,Sys.Audit",item?.listText("privs").orEmpty()))
            else add(FormField("comment","Kommentar",item?.str("comment").orEmpty(),true))
        },validate={if(id==null) validateName(it.getValue(key))})
}

@Composable internal fun AccessPanel(d:Deck) {
    var tab by remember { mutableStateOf("") }
    var revision by remember {mutableIntStateOf(0)}
    var form by remember {mutableStateOf<AdminForm?>(null)}
    val api=checkNotNull(d.api)
    val menu=mapOf("users" to "Benutzer","groups" to "Gruppen","roles" to "Rollen","tokens" to "API-Token","domains" to "Realms")
    Panel {
        OptionRow("Zugriffsverwaltung",if(tab.isEmpty())"Benutzer, Gruppen, Rollen und API-Token" else "Einklappen") {
            tab=if(tab.isEmpty())"users" else ""
        }
        if(tab.isNotEmpty()) key(tab) {
            Choices(tab,menu){tab=it}
            val tokens=tab=="tokens"
            val path="/access/"+if(tokens)"users" else tab
            val role=tab=="roles"
            val key=when(tab) {"users","tokens"->"userid";"groups"->"groupid";"roles"->"roleid";else->"realm"}
            var search by remember {mutableStateOf("")}
            Field("Suchen",search){search=it}
            Strip {
                if(!tokens && tab!="domains") OutlinedButton({form=if(tab=="users") userForm(null) else groupRoleForm(role,null)}){Text("Anlegen")}
                TextButton({revision++}) {Text("Aktualisieren")}
            }
            Fetch(path to revision,{
                api.request(path,fields=if(tab=="users") mapOf("full" to "1") else emptyMap()).rows().sortedBy {it.str(key)}
            }) {entries->
                val items=entries.filter {it.str(key).contains(search,true)}
                if(items.isEmpty()) Muted("Keine sichtbaren Einträge")
                items.forEach {row->
                    val id=row.str(key)
                    val url="$path/${id.segment()}"
                    var show by remember(id) {mutableStateOf(false)}
                    HorizontalDivider()
                    val sub=when(tab){
                        "users"->(if(row.flag("enable",true))"Aktiv" else "Deaktiviert")+" · "+row.listText("groups")
                        "roles"->row.listText("privs")
                        "groups"->row.listText("users")
                        "tokens"->"Token anzeigen und verwalten"
                        else->row.kind
                    }
                    OptionRow(id,sub.trimEnd(' ','·')){show=!show}
                    if(show) {
                        Fact("Kommentar",row.str("comment"))
                        if(role) Fact("Rechte",row.listText("privs"))
                        if(tab=="groups") Fact("Mitglieder",row.listText("users"))
                        if(tab=="users") {
                            Fact("Gruppen",row.listText("groups"))
                            Fact("E-Mail",row.str("email"))
                        }
                        when {
                            tokens -> {
                                OutlinedButton({form=tokenForm(id)}) {Text("Token anlegen")}
                                Fetch(url to revision,{api.request("$url/token").rows()}) {ts->
                                    if(ts.isEmpty()) Muted("Keine Token vorhanden")
                                    ts.forEach {token->
                                        val name=token.str("tokenid")
                                        val to="$url/token/${name.segment()}"
                                        Text("$id!$name")
                                        Muted(if(token.flag("privsep",true)) "Getrennte Rechte" else "Rechte des Benutzers")
                                        Fact("Kommentar",token.str("comment"))
                                        Fact("Ablauf",if(token.optLong("expire")==0L)"Unbegrenzt" else java.util.Date(token.optLong("expire")*1000).toString())
                                        Strip {
                                            TextButton({form=AdminForm("Token ändern","$id!$name",to,"PUT",listOf(
                                                FormField("expire","Ablauf · Unix-Zeit, 0 für unbegrenzt",token.optLong("expire").toString()),
                                                FormField("comment","Kommentar",token.str("comment"),true)))}) {Text("Bearbeiten")}
                                            TextButton({form=AdminForm("Token widerrufen","$id!$name",to,"DELETE")}){Text("Widerrufen")}
                                        }
                                    }
                                }
                            }
                            tab=="domains" -> Fact("Zweiter Faktor",row.str("tfa"))
                            role && (row.flag("special") || id.startsWith("PVE") || id in setOf("Administrator","NoAccess")) -> Muted("Systemrolle")
                            tab=="users" && id in setOf(api.user,"root@pam") -> Muted("Dieses Konto ist hier vor Änderungen geschützt.")
                            else -> Strip {
                                TextButton({form=if(tab=="users")userForm(row) else groupRoleForm(role,row)}) {Text("Bearbeiten")}
                                TextButton({form=AdminForm("Eintrag löschen",id,url,"DELETE")}) {Text("Löschen",color=MaterialTheme.colorScheme.error)}
                            }
                        }
                    }
                }
            }
        }
    }
    form?.let { AdminDialog(d,it){changed->form=null;if(changed) revision++} }
}
