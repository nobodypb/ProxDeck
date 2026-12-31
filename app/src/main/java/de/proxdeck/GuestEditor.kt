package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal fun properties(text:String) = text.split(',').filter { '=' in it }
    .associate { it.substringBefore('=') to it.substringAfter('=') }

internal fun updateProperty(original:String,key:String,value:String):String {
    require(',' !in value && '=' !in value && value.none { it.isWhitespace() })
    val fields=original.split(',').toMutableList()
    val index=fields.indexOfFirst {it.startsWith("$key=")}
    if(value.isBlank()) {
        if(index>=0) fields.removeAt(index)
    } else if(index>=0) fields[index]="$key=$value" else fields.add("$key=$value")
    return fields.joinToString(",")
}

@Composable private fun Flag(label:String, value:Boolean, change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(value,change)
    }
}

@Composable private fun Amount(label:String, value:String, memory:Boolean, update:(String)->Unit) {
    val step=if(memory) 256 else 1
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton({update(((value.toIntOrNull() ?: step)-step).coerceAtLeast(1).toString())},
            enabled=(value.toIntOrNull() ?: 0)>1) {Text("−")}
        OutlinedTextField(value,{digits->if(digits.length<=9 && digits.all(Char::isDigit)) update(digits)},
            Modifier.weight(1f),singleLine=true,label={Text(label)},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        OutlinedButton({update(((value.toIntOrNull() ?: 0)+step).toString())}) {Text("+")}
    }
    Strip {
        (if(memory) listOf(512,1024,2048,4096,8192,16384,32768) else listOf(1,2,4,8,16,32)).forEach { n ->
            FilterChip(value==n.toString(),{update(n.toString())},{
                Text(if(memory && n>=1024) "${n/1024} GiB" else n.toString())
            })
        }
    }
}

@Composable private fun DeviceOptions(r:JSONObject,f:Input,value:String,update:(String)->Unit) {
    var raw by remember { mutableStateOf(false) }
    val props=properties(value)
    val net=f.key.startsWith("net")
    fun set(k:String,v:String) {update(updateProperty(value,k,v))}
    if(net) {
        Field("Bridge",props["bridge"].orEmpty()) { v ->
            if(v.all { it.isLetterOrDigit() || it in "_.-" }) set("bridge",v)
        }
        Field("VLAN-ID · leer für ungetaggt",props["tag"].orEmpty()) { v ->
            if(v.isEmpty() || (v.all(Char::isDigit) && v.length<=4)) set("tag",v)
        }
        Flag("Firewall",props["firewall"]=="1") {set("firewall",if(it) "1" else "0")}
        if(r.kind=="lxc") {
            Field("IPv4 · DHCP oder Adresse/CIDR",props["ip"].orEmpty()) { v ->
                if(v.none {it.isWhitespace() || it in ",="}) set("ip",v)
            }
            Field("Gateway",props["gw"].orEmpty()) { v ->
                if(v.all {it.isDigit() || it=='.'}) set("gw",v)
            }
        }
    } else {
        Text(value.substringBefore(','))
        props["size"]?.let { Muted("Größe $it") }
        if(r.kind=="qemu" && props["media"]!="cdrom") {
            Flag("Discard",props["discard"]=="on") {set("discard",if(it) "on" else "ignore")}
        }
        if((r.kind=="qemu" && props["media"]!="cdrom") || f.key.startsWith("mp")) {
            Flag("In Backups einschließen",props["backup"]?.let {it=="1"} ?: (r.kind=="qemu")) {
                set("backup",if(it) "1" else "0")
            }
        }
    }
    TextButton({raw=!raw}) {Text(if(raw) "Rohwert ausblenden" else "Proxmox-Rohwert bearbeiten")}
    if(raw) Field(f.key,value,update=update)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun GuestEditor(d:Deck,r:JSONObject,a:Action,config:JSONObject,done:()->Unit) {
    val api=checkNotNull(d.api)
    val draft=d.drafts.getOrPut(r.base) { HardwareDraft() }
    val merged=draft.merged(config)
    val resize=a.path.endsWith("/resize")
    val disk=a.fixed["disk"].orEmpty()
    val size=properties(a.target)["size"].orEmpty()
    val fields=remember(a) {mutableStateMapOf<String,String>().apply {a.inputs.forEach {put(it.key,it.initial)}}}
    var review by remember(a) {mutableStateOf(false)}
    var error by remember(a) {mutableStateOf("")}
    val changed=a.inputs.filter {fields[it.key]!=it.initial}
    val editing=a.path.endsWith("/config")
    val sheet=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    val migration=a.path.endsWith("/migrate")
    var ready by remember(review,a) {mutableStateOf(!migration)}
    val dangerous=a.method=="DELETE" || a.path.substringAfterLast('/') in listOf("stop","rollback","template","reset")
    ModalBottomSheet(onDismissRequest={if(!d.busy)done()},sheetState=sheet) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start=20.dp,end=20.dp,bottom=22.dp),verticalArrangement=Arrangement.spacedBy(13.dp)) {
            Muted("${r.node}   /   ${r.title()}")
            Heading(if(review) "Änderungen prüfen" else a.title)
            if(resize) {
                Text(a.target.substringBefore(','))
                Text(runCatching {resizeText(disk,size,fields.getValue("size"))}.getOrDefault("Zuwachs prüfen"),
                    color=MaterialTheme.colorScheme.primary)
                Muted("Das Laufwerk wird separat erweitert. Das Dateisystem im Gast muss eventuell ebenfalls wachsen.")
            } else if(a.target.isNotBlank()) Text(a.target)
            if(dangerous) Text("Dieser Vorgang kann Datenverlust verursachen oder unumkehrbar sein.",
                color=MaterialTheme.colorScheme.error)
            if(review) {
                Panel {
                    Text(a.title)
                    (if(editing) changed else a.inputs.filterNot {it.key=="mailnotification" && fields["mailto"].isNullOrBlank()}).forEach { f ->
                        val before=f.initial.ifBlank {"Standard"}
                        val next=fields[f.key].orEmpty()
                        Muted(f.label)
                        if(editing) Text("$before   →   ${if(f.optional && next.isBlank()) "Entfernen" else next}") else Text(next.ifEmpty {"–"})
                    }
                }
                if(migration) {
                    Heading("Migrationsprüfung")
                    Fetch(a.path to fields.toMap(),{migrationCheck(api,r,fields.toMap())}) {checks->
                        LaunchedEffect(checks) {ready=checks.problems.isEmpty()}
                        if(checks.problems.isEmpty()) StatusLabel("Ziel online · keine erkannten Blockaden")
                        checks.notes.forEach {Muted(it)}
                        checks.problems.forEach {WarningLine(it)}
                    }
                }
                if(editing) Muted("Einige Änderungen werden erst nach einem Neustart wirksam.")
            } else a.inputs.forEach { f ->
                val v=fields[f.key].orEmpty()
                val update:(String)->Unit={fields[f.key]=it;error=""}
                when {
                    f.key=="_key" -> SlotPicker(r,merged,v) { slot,initial ->
                        update(slot)
                        fields["_value"]=initial
                    }
                    f.key=="_value" && fields["_key"]?.startsWith("net")==true ->
                        DeviceOptions(r,f.copy(key=fields.getValue("_key")),v,update)
                    f.key=="description" -> OutlinedTextField(v,update,Modifier.fillMaxWidth(),label={Text(f.label)},minLines=3)
                    f.key=="cores" || f.key=="memory" -> Amount(f.label,v,f.key=="memory",update)
                    f.key in listOf("onboot","online","restart","with-local-disks") -> Flag(f.label.substringBefore(" ("),v=="1") {update(if(it)"1" else "0")}
                    f.key=="size" -> {
                        Amount("Zusätzlich in GiB",v.removePrefix("+").removeSuffix("G"),false) {update("+${it}G")}
                        Muted("Der Speicherplatz wird dauerhaft erweitert.")
                    }
                    f.key=="storage" && a.path.endsWith("/vzdump") -> {
                        Field(f.label,v,update=update)
                        Fetch(r.base,{backupStores(api,"/nodes/${r.node.segment()}")}) {stores->
                            Choices(v,stores.associateWith {it},update)
                            if(v !in stores) Muted("Kein aktiver Backup-Speicher mit diesem Namen sichtbar.")
                        }
                    }
                    f.key=="compress" -> {
                        Muted(f.label)
                        Choices(v,mapOf("zstd" to "Zstd","gzip" to "Gzip","lzo" to "LZO","0" to "Aus"),update)
                    }
                    f.key=="mailnotification" -> if(!fields["mailto"].isNullOrBlank()) {
                        Choices(v,mapOf("failure" to "Bei Fehler","always" to "Immer"),update)
                    }
                    f.key=="mode" -> {
                        Choices(v,mapOf("snapshot" to "Snapshot","suspend" to "Pause","stop" to "Stopp"),update)
                        if(v!="snapshot") WarningLine("Der Gast wird für das Backup unterbrochen.")
                    }
                    f.key=="target" || f.key=="storage" -> {
                        val options=when(f.key) {
                            "target" -> d.resources.filter {it.kind=="node" && it.node!=r.node && it.str("status")=="online"}.map {it.node}
                            "storage" -> d.resources.filter {it.kind=="storage" && it.node==r.node}.map {it.str("storage")}
                            else -> listOf("snapshot","suspend","stop")
                        }
                        Field(f.label,v,update=update)
                        if(options.isNotEmpty()) Strip {options.forEach {item -> FilterChip(item==v,{update(item)},{Text(item)})}}
                    }
                    a.inputs.size==1 && f.key.matches(Regex("(net|scsi|virtio|sata|ide|mp)[0-9]+|rootfs")) ->
                        DeviceOptions(r,f,v,update)
                    else -> Field(f.label,v,update=update)
                }
            }
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            Button({
                try {
                    fields.filterKeys {it.matches(Regex("net[0-9]+")) || (it=="_value" && fields["_key"]?.startsWith("net")==true)}.values.forEach { raw ->
                        properties(raw)["tag"]?.let { require((it.toIntOrNull() ?: 0) in 1..4094) {"VLAN-ID muss zwischen 1 und 4094 liegen."} }
                    }
                    val data=a.params(fields,merged)
                    if(resize) resizeText(disk,size,fields.getValue("size"))
                    if(editing) {
                        val removed=data["delete"].orEmpty().split(',')
                        data.forEach { (key,value) ->
                            if(key!="digest" && key!="delete" && (key=="cores" || key=="memory" ||
                                    a.inputs.none {it.key==key && it.initial==value})) draft.put(config,key,value)
                        }
                        removed.filter {it.isNotBlank()}.forEach {draft.put(config,it,"")}
                        done()
                    } else if(!review && a.inputs.isNotEmpty()) {
                        review=true
                        error=""
                    } else d.runAction {
                        try {
                            if(resize) {
                                val fresh=api.request(r.base+"/config") as JSONObject
                                require(fresh.str(disk)==a.target && fresh.str("digest")==a.fixed["digest"] && fresh.str("digest").isNotEmpty()) {
                                    "Konfiguration geändert. Bitte neu laden und Laufwerk erneut auswählen."
                                }
                            }
                            if(migration) {
                                val check=migrationCheck(api,r,data)
                                require(check.problems.isEmpty()) {check.problems.joinToString("\n")}
                            }
                            val result=api.request(a.path,a.method,data)
                            done()
                            d.reportAction(api,r.title()+" · "+a.title,result)
                        } catch(e:Exception) {error=e.message ?: "Anfrage fehlgeschlagen"}
                    }
                } catch(e:Exception) {error=e.message ?: "Eingaben prüfen"}
            },Modifier.fillMaxWidth().height(52.dp),enabled=!d.busy && (!review || ready) && (!editing || changed.isNotEmpty()),
                colors=if(dangerous) ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors()) {
                Text(when { editing -> "In den Entwurf übernehmen"; !review && a.inputs.isNotEmpty() -> "Weiter zur Prüfung"; resize -> "$disk um ${fields["size"]?.removePrefix("+")?.removeSuffix("G")} GiB erweitern"; else -> a.title })
            }
            TextButton({if(review) {review=false;error=""} else done()},Modifier.fillMaxWidth(),enabled=!d.busy) {
                Text(if(review) "Zurück" else "Abbrechen")
            }
        }
    }
}

internal fun freeSlot(cfg:JSONObject,type:String):String? {
    val count=when(type) {
        "serial","ide" -> 4
        "sata" -> 6
        "scsi" -> 31
        "virtio" -> 16
        "mp" -> 256
        "hostpci" -> 16
        "usb" -> 14
        else -> 32
    }
    return (0 until count).map {"$type$it"}.firstOrNull { !cfg.has(it) }
}

@Composable private fun SlotPicker(r:JSONObject,cfg:JSONObject,current:String,choose:(String,String)->Unit) {
    val vm=r.kind=="qemu"
    val types=if(vm) listOf("net","scsi","virtio","sata","ide","serial","usb","hostpci") else listOf("net","mp")
    Muted("Gerätetyp · nächster freier Anschluss")
    Strip {
        types.forEach { type ->
            val slot=freeSlot(cfg,type)
            FilterChip(current.startsWith(type),{
                if(slot!=null) choose(slot,when(type) {
                    "net" -> if(vm)"virtio,bridge=vmbr0" else "name=eth${slot.drop(3)},bridge=vmbr0,ip=dhcp"
                    "serial" -> "socket"
                    else -> ""
                })
            },{Text(when(type) {"net"->"Netzwerk";"mp"->"Mountpoint";"serial"->"Seriell";else->type.uppercase()})},enabled=slot!=null)
        }
    }
    if(current.isNotBlank()) Text("Anschluss · $current")
}
