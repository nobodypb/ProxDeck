package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun createFields(vm:Boolean,id:String,name:String,cores:String,ram:String,storage:String,
                          size:String,volume:String,bridge:String,tag:String):Map<String,String> {
    require(id.all(Char::isDigit) && id.toIntOrNull() in 100..999999999) {"Gültige Gast-ID eingeben"}
    require(name.isNotBlank()) {"Name fehlt"}
    require(listOf(cores,ram,size).all { it.all(Char::isDigit) && (it.toIntOrNull() ?: 0)>0 }) {"Kerne, RAM und Disk müssen größer als null sein"}
    require(storage.matches(Regex("[a-zA-Z][a-zA-Z0-9._-]*"))) {"Storage auswählen"}
    require(bridge.matches(Regex("[a-zA-Z0-9._-]+"))) {"Bridge auswählen"}
    require(tag.isEmpty() || (tag.all(Char::isDigit) && tag.toIntOrNull() in 1..4094)) {"VLAN-ID muss zwischen 1 und 4094 liegen"}
    val network=(if(vm) "virtio" else "name=eth0,ip=dhcp")+",bridge=$bridge"+if(tag.isEmpty()) "" else ",tag=$tag"
    val fields=mutableMapOf("vmid" to id,(if(vm)"name" else "hostname") to name.trim(),
        "cores" to cores,"memory" to ram,(if(vm)"scsi0" else "rootfs") to "$storage:$size","net0" to network)
    require(volume.none {it==',' || it.isWhitespace()}) {"Ungültige Quelle"}
    if(vm) {
        fields["ide2"]=volume.ifEmpty { "none" }+",media=cdrom"
    } else {
        require(volume.isNotEmpty()) { "Container-Template auswählen" }
        fields["ostemplate"]=volume
    }
    return fields
}

private suspend fun suggestions(api:Api,path:String,fields:Map<String,String> = emptyMap()):List<JSONObject> =
    try { api.request(path,fields=fields).rows() }
    catch(e:ApiError) { if(e.code==403) emptyList() else throw e }

@Composable private fun Choice(label:String,value:String,options:List<String>,set:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedTextField(value,set,Modifier.fillMaxWidth(),singleLine=true,label={Text(label)},
        trailingIcon=if(options.isEmpty()) null else {{
            IconButton({open=true}) {
                Icon(Icons.Default.ArrowDropDown,"Auswählen · ${options.size}")
            }
        }})
    if(options.isNotEmpty()) {
        if(open) AlertDialog(onDismissRequest={open=false},title={Text(label)},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.distinct().sorted().forEach { x ->
                    TextButton({set(x);open=false},Modifier.fillMaxWidth()) {Text(x)}
                }
            }
        },confirmButton={TextButton({open=false}){Text("Schließen")}})
    }
}
@Composable private fun Numeric(label:String,v:String,update:(String)->Unit) {
    OutlinedTextField(v,{ if(it.length<=9 && it.all(Char::isDigit)) update(it) },Modifier.fillMaxWidth(),
        singleLine=true,label={Text(label)},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CreateWizard(d:Deck,initialNode:JSONObject?=null,initialVM:Boolean=true,done:()->Unit) {
    val api=checkNotNull(d.api)
    val nodes=d.resources.filter {it.kind=="node" && it.str("status")=="online"}
    var node by remember { mutableStateOf(initialNode?.node ?: nodes.singleOrNull()?.node.orEmpty()) }
    var vm by remember { mutableStateOf(initialVM) }
    var step by remember { mutableIntStateOf(0) }
    var id by remember {mutableStateOf("")}
    var name by remember {mutableStateOf("")}
    var cores by remember {mutableStateOf("2")}
    var ram by remember {mutableStateOf("2048")}
    var size by remember(vm) {mutableStateOf(if(vm)"32" else "8")}
    var password by remember(vm,node) {mutableStateOf("")}
    var os by remember(vm,node) {mutableStateOf("")}
    var volume by remember(vm,node) {mutableStateOf("")}
    var storage by remember(vm,node) {mutableStateOf("")}
    var bridge by remember(vm,node) {mutableStateOf("")}
    var tag by remember(vm,node) {mutableStateOf("")}
    var stores by remember(vm,node) {mutableStateOf(emptyList<String>())}
    var sources by remember(vm,node) {mutableStateOf(emptyList<String>())}
    var networks by remember(vm,node) {mutableStateOf(emptyList<String>())}
    var loading by remember(vm,node) {mutableStateOf(false)}
    var hint by remember(vm,node) {mutableStateOf("")}
    var error by remember(step,vm,node) {mutableStateOf("")}
    val scroll=rememberScrollState()
    LaunchedEffect(step){ scroll.scrollTo(0) }
    LaunchedEffect(api) {
        try {
            val free=api.request("/cluster/nextid").toString()
            if(id.isEmpty() && free.toIntOrNull()!=null) id=free
        } catch(e:Exception) { if(e is CancellationException) throw e }
    }
    LaunchedEffect(vm,node) {
        if(node.isBlank()) return@LaunchedEffect
        val b="/nodes/${node.segment()}"
        loading=true
        try {
            supervisorScope {
                val net=launch {
                    try {
                        networks=suggestions(api,"$b/network").filter {
                            it.kind in setOf("bridge","OVSBridge","vnet")
                        }.map {it.str("iface")}.filter {it.isNotBlank()}
                        if(bridge.isEmpty()) bridge=networks.singleOrNull().orEmpty()
                    } catch(e:Exception) { if(e is CancellationException) throw e else hint="Bridge bei Bedarf manuell eingeben." }
                }
                val all=suggestions(api,"$b/storage").filter {it.optInt("enabled",1)==1 && it.optInt("active",1)==1}
                fun compatible(type:String)=all.filter {type in it.str("content").split(',')}.map {it.str("storage")}
                stores=compatible(if(vm)"images" else "rootdir")
                if(storage.isEmpty()) storage=stores.singleOrNull().orEmpty()
                val media=if(vm)"iso" else "vztmpl"
                for(s in compatible(media)) {
                    try {
                        val volumes=suggestions(api,"$b/storage/${s.segment()}/content",mapOf("content" to media))
                        sources=sources+volumes.map {it.str("volid")}.filter {it.isNotBlank()}
                    } catch(e:Exception) { if(e is CancellationException) throw e else hint="Quellen unvollständig. Pfad bei Bedarf manuell eingeben." }
                }
                net.join()
            }
        } catch(e:Exception) { if(e is CancellationException) throw e else hint="Vorschläge nicht verfügbar. Werte manuell eingeben." }
        finally { loading=false }
    }
    fun params()=createFields(vm,id,name,cores,ram,storage,size,volume,bridge,tag)
    val labels=listOf("Gast und Ziel","Quelle","Ressourcen","Netzwerk","Prüfen")
    ModalBottomSheet(onDismissRequest={if(!d.busy)done()},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal=18.dp).padding(bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Muted("${if(vm)"VM" else "LXC"} erstellen   ·   ${step+1} / 5   ·   $node")
            Heading(labels[step])
            LinearProgressIndicator(progress={ (step+1)/5f },modifier=Modifier.fillMaxWidth())
            Column(Modifier.weight(1f,fill=false).verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                when(step) {
                    0 -> {
                        Strip {
                            FilterChip(vm,{vm=true},{Text("Virtuelle Maschine")})
                            FilterChip(!vm,{vm=false},{Text("LXC")})
                        }
                        Muted("Zielknoten")
                        Strip { nodes.forEach { n -> FilterChip(node==n.node,{node=n.node},{Text(n.node)}) } }
                        if(nodes.isEmpty()) Text("Kein erreichbarer Knoten")
                        Numeric("Freie Gast-ID",id){id=it}
                        Field("Name",name){name=it}
                    }
                    1 -> {
                        Choice(if(vm)"ISO · leer für leeres Laufwerk" else "Template · Storage-Pfad",volume,sources){volume=it}
                        if(!vm) {
                            Muted("Unprivilegierter Container")
                            Field("Systemtyp · optional",os){os=it}
                            SecretField("Root-Passwort",password,false){password=it}
                        }
                    }
                    2 -> {
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.weight(1f)) { Numeric("CPU-Kerne",cores){cores=it} }
                            Box(Modifier.weight(1f)) { Numeric("RAM in MiB",ram){ram=it} }
                        }
                        Choice("Ziel-Storage",storage,stores){storage=it}
                        Numeric("Laufwerk in GiB",size){size=it}
                    }
                    3 -> {
                        Choice("Bridge",bridge,networks){bridge=it}
                        Numeric("VLAN-ID · optional",tag){tag=it}
                        Muted(if(vm)"VirtIO-Netzwerkkarte" else "eth0 · IPv4 über DHCP")
                    }
                    else -> Panel {
                        Text("$name · ID $id auf $node")
                        Text("${volume.ifEmpty {"Leeres CD-Laufwerk"}}")
                        if(!vm) Muted("Unprivilegiert · ${os.ifEmpty {"Automatische Erkennung"}} · Passwort gesetzt")
                        Text("$cores Kerne · ${ramText(ram)} RAM")
                        Text("$storage · $size GiB")
                        Text("$bridge · "+if(tag.isEmpty())"Ungetaggt" else "VLAN $tag")
                    }
                }
                if(loading && step in 1..3) Muted("Lade Vorschläge …")
                if(hint.isNotBlank() && step in 1..3) Muted(hint)
            }
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,maxLines=3)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TextButton({if(step==0)done() else step--},enabled=!d.busy){Text(if(step==0)"Abbrechen" else "Zurück")}
                Button({
                    try {
                        val target=nodes.firstOrNull {it.node==node} ?: error("Erreichbaren Knoten auswählen")
                        when(step) {
                            0 -> {
                                require(id.toIntOrNull() in 100..999999999 && name.isNotBlank()) {"Gast-ID und Name prüfen"}
                                require(d.resources.none {it.guest && it.optInt("vmid")==id.toInt()}) {"Gast-ID bereits vergeben"}
                            }
                            1 -> require(vm || (volume.isNotBlank() && password.isNotBlank())) {"Template und Root-Passwort angeben"}
                            2 -> require(storage.isNotBlank() && listOf(cores,ram,size).all {(it.toIntOrNull() ?: 0)>0}) {"Ressourcen und Storage prüfen"}
                            3 -> params()
                        }
                        if(step<4) step++ else {
                            val action=createGuest(target,vm)
                            val values=if(vm) params() else params()+mapOf("password" to password,"ostype" to os)
                            val data=action.params(values,JSONObject())
                            d.runAction {
                                try {
                                    val result=api.request(action.path,action.method,data)
                                    password=""
                                    done()
                                    d.reportAction(api,"$name · ${action.title}",result)
                                } catch(e:Exception) {
                                    error=if(vm)e.message.orEmpty() else "Erstellung fehlgeschlagen. Angaben und Aufgaben auf $node prüfen."
                                }
                            }
                        }
                    } catch(e:Exception) {error=e.message ?: "Angaben prüfen"}
                },Modifier.weight(1f),enabled=!d.busy){Text(if(step<4)"Weiter" else if(vm)"VM erstellen" else "LXC erstellen")}
            }
        }
    }
}
