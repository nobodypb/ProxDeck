package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.shape.RoundedCornerShape
import org.json.JSONObject
import java.math.BigDecimal

data class Edit(val before:String,val after:String)
class HardwareDraft {
    val edits=mutableStateMapOf<String,Edit>()
    fun put(config:JSONObject,key:String,value:String) {
        val old=edits[key]?.before ?: config.str(key)
        if(old==value || (key=="onboot" && old=="" && value=="0")) edits.remove(key)
        else edits[key]=Edit(old,value)
    }
    fun merged(config:JSONObject):JSONObject {
        val copy=JSONObject(config.toString())
        edits.forEach { (key,e) -> if(e.after.isBlank()) copy.remove(key) else copy.put(key,e.after) }
        return copy
    }
    fun payload(config:JSONObject):Map<String,String> {
        require(edits.isNotEmpty()) { "Keine Änderungen" }
        val fields=mutableMapOf<String,String>()
        val remove=mutableListOf<String>()
        for ((key,e) in edits) {
            require(config.str(key)==e.before) { "$key wurde zwischenzeitlich geändert. Konfiguration neu laden und Entwurf prüfen." }
            if(e.after.isBlank()) remove.add(key) else fields[key]=e.after
        }
        if(remove.isNotEmpty()) fields["delete"]=remove.joinToString(",")
        fields["digest"]=config.str("digest").ifEmpty { error("Konfiguration ohne Prüfsumme. Bitte neu laden.") }
        return fields
    }
}

internal fun differences(key:String,change:Edit):List<Triple<String,String,String>> {
    val (old,next)=change
    if(key.matches(Regex("net[0-9]+")) && old.isNotEmpty() && next.isNotEmpty()) {
        val a=properties(old)
        val b=properties(next)
        val names=mapOf("tag" to "VLAN","bridge" to "Bridge","ip" to "IPv4","gw" to "Gateway","firewall" to "Firewall")
        val diff=(a.keys+b.keys).filter { a[it]!=b[it] }
        if(diff.isNotEmpty() && diff.all {it in names} &&
            old.split(',').filterNot { it.substringBefore('=') in names } ==
            next.split(',').filterNot { it.substringBefore('=') in names }) {
            return diff.map { Triple("$key · ${names[it]}",a[it] ?: "–",b[it] ?: "–") }
        }
    }
    val flags=optionsFor(true)+optionsFor(false)+("onboot" to "Autostart")
    val name=flags+mapOf("cores" to "CPU-Kerne","memory" to "RAM","onboot" to "Autostart","name" to "Name","hostname" to "Name")
    fun display(s:String):String=when {
        key in flags && s in listOf("0","1") -> if(s=="1") "An" else "Aus"
        s.isBlank() -> "–"
        key=="memory" -> ramText(s)
        else -> s
    }
    return listOf(Triple(name[key] ?: key,display(old),if(next.isEmpty()) "Entfernen" else display(next)))
}
internal fun ramText(s:String):String {
    val n=s.toIntOrNull() ?: return s
    return if(n>=1024 && n%1024==0) "${n/1024} GiB" else "$n MiB"
}

internal fun resizeText(disk:String,size:String,delta:String):String {
    val m=Regex("([0-9]+(?:[.][0-9]+)?)([KMGT])").matchEntire(size)
        ?: error("Größe nicht eindeutig. Konfiguration neu laden.")
    require(Regex("[+]([1-9][0-9]{0,8})G").matches(delta)) {"Zuwachs in ganzen GiB angeben."}
    val add=delta.drop(1).dropLast(1).toInt()
    val gib=BigDecimal(m.groupValues[1])*when(m.groupValues[2]) {
        "K" -> BigDecimal.ONE.divide(BigDecimal(1048576))
        "M" -> BigDecimal.ONE.divide(BigDecimal(1024))
        "T" -> BigDecimal(1024)
        else -> BigDecimal.ONE
    }
    fun show(x:BigDecimal)=x.stripTrailingZeros().toPlainString()
    return "$disk · ${show(gib)} → ${show(gib+BigDecimal(add))} GiB (+$add GiB)"
}

@Composable private fun Step(name:String,value:String,number:Int,step:Int,dirty:Boolean,
                            open:()->Unit,update:(Int)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(name,Modifier.weight(1f).clickable(onClick=open).padding(vertical=12.dp),
            style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)
        Row(Modifier.background(MaterialTheme.colorScheme.background,RoundedCornerShape(12.dp)),verticalAlignment=Alignment.CenterVertically) {
            val tint=MaterialTheme.colorScheme.primary
            IconButton({update(number-step)},enabled=number>step,modifier=Modifier.semantics {contentDescription="$name verringern"}) {
                Text("−",fontSize=22.sp,color=if(number>step)tint else tint.copy(alpha=.35f))
            }
            Box(Modifier.widthIn(min=38.dp,max=92.dp).heightIn(min=48.dp).clickable(onClick=open),
                contentAlignment=Alignment.Center) {
                Text(value,style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold,
                    color=if(dirty)tint else MaterialTheme.colorScheme.onSurface)
            }
            IconButton({update(number+step)},enabled=number>=0 && number<=999999999-step,
                modifier=Modifier.semantics {contentDescription="$name erhöhen"}) {Text("+",fontSize=21.sp,color=tint)}
        }
    }
}

@Composable fun Hardware(d:Deck,r:JSONObject,config:JSONObject,select:(Action)->Unit) {
    val draft=d.drafts.getOrPut(r.base) { HardwareDraft() }
    val cfg=draft.merged(config)
    val vm=r.kind=="qemu"
    val name=if(vm) "name" else "hostname"
    val cpu=cfg.str("cores").ifEmpty { if(vm) "1" else "" }
    val ram=cfg.str("memory").ifEmpty { (r.optLong("maxmem")/1048576).toString() }
    val items=actions(r,cfg)
    fun edit(title:String,key:String,initial:String)=select(Action(title,r.base+"/config","PUT",inputs=listOf(Input(key,title,initial,key in setOf("tags","description")))))
    Panel {
        Heading("System")
        if(draft.edits.isNotEmpty()) Muted("Die markierten Werte gehören zum lokalen Entwurf.")
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable {edit("Name",name,cfg.str(name))},
            verticalAlignment=Alignment.CenterVertically) {
            Text("Name",Modifier.weight(1f))
            Text(cfg.str(name).ifEmpty {r.str("name")},Modifier.weight(2f),textAlign=androidx.compose.ui.text.style.TextAlign.End,
                maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text("  ›",color=MaterialTheme.colorScheme.primary,fontSize=20.sp)
        }
        HorizontalDivider()
        Step("CPU-Kerne",if(cpu.isBlank()) "Alle" else cpu,cpu.toIntOrNull() ?: 0,1,"cores" in draft.edits,
            {edit("CPU-Kerne","cores",cpu)}) {draft.put(config,"cores",it.toString())}
        HorizontalDivider()
        Step("RAM",ramText(ram),ram.toIntOrNull() ?: 0,256,"memory" in draft.edits,
            {edit("RAM in MiB","memory",ram)}) {draft.put(config,"memory",it.toString())}
        HorizontalDivider()
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Autostart",Modifier.weight(1f))
            Switch(cfg.optInt("onboot")==1,{draft.put(config,"onboot",if(it)"1" else "0")})
        }
    }
    Panel {
        SystemFlags(vm,cfg,config,draft)
        OptionRow("Tags",cfg.str("tags").ifBlank {"Hinzufügen"}) {edit("Tags · mit Semikolon trennen","tags",cfg.str("tags"))}
        OptionRow("Notizen",cfg.str("description").ifBlank {"Hinzufügen"}) {edit("Notizen","description",cfg.str("description"))}
    }
    val devices=items.filter {it.path==r.base+"/config" && it.inputs.size==1}
    Panel {
        Heading("Geräte")
        for (a in devices) {
            val f=a.inputs.single()
            val p=properties(f.initial)
            val net=f.key.startsWith("net")
            val size=p["size"]
            val desc=if(net) listOfNotNull(p["bridge"],p["ip"],p["tag"]?.let {"VLAN $it"}).joinToString(" · ")
                else f.initial.substringBefore(',')
            OptionRow((when {
                net -> "Netzwerk · "
                f.key.startsWith("serial") -> "Seriell · "
                p["media"]=="cdrom" -> "CD/DVD · "
                size!=null -> "Disk · "
                else -> ""
            })+f.key+(size?.let {" · $it"} ?: ""),
                (if(f.key in draft.edits)  "Entwurf · " else "")+desc) {select(a)}
            if(size!=null && p["media"]!="cdrom" && config.has(f.key) && f.key !in draft.edits) {
                TextButton({select(Action("Laufwerk vergrößern",r.base+"/resize","PUT",
                    fixed=mapOf("disk" to f.key,"digest" to config.str("digest")),
                    inputs=listOf(Input("size","Zuwachs","+4G")),target=cfg.str(f.key)))}) {
                    Text("+  ${f.key} vergrößern")
                }
            }
            HorizontalDivider()
        }
        if(vm && !cfg.has("serial0")) OptionRow("Serielle Konsole einrichten","serial0 · Socket. Ausgabe zusätzlich im Gast aktivieren.") {
            draft.put(config,"serial0","socket")
        }
        OptionRow("Gerät hinzufügen","Typ und freien Anschluss wählen") {select(items.first {it.inputs.firstOrNull()?.key=="_key"})}
    }
    if(vm) Panel {
        Heading("Erweitert")
        items.filter {it.title in listOf("Boot und ISO","Cloud-Init")}.forEach { a -> OptionRow(a.title) {select(a)} }
    }
}

@Composable fun DraftBar(d:Deck,r:JSONObject,config:JSONObject,reload:()->Unit) {
    val draft=d.drafts.getOrPut(r.base) { HardwareDraft() }
    if(draft.edits.isEmpty()) return
    val api=checkNotNull(d.api)
    var review by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var error by remember {mutableStateOf("")}
    val n=draft.edits.size
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        TextButton({discard=true},enabled=!d.busy) {Text("Verwerfen")}
        Button({review=true;error=""},Modifier.weight(1f),enabled=!d.busy) { Text(if(n==1)"1 Änderung prüfen" else "$n Änderungen prüfen") }
    }
    if(discard) AlertDialog(onDismissRequest={discard=false},title={Text("Entwurf verwerfen?")},
        text={Text("${r.title()} · ${r.node}")},confirmButton={TextButton({draft.edits.clear();discard=false}) {Text("Verwerfen")}},
        dismissButton={TextButton({discard=false}) {Text("Abbrechen")}})
    if(review) AlertDialog(onDismissRequest={if(!d.busy) review=false},title={Text("Änderungen prüfen")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("${r.title()} · ${r.node}",fontWeight=FontWeight.Bold)
            draft.edits.toMap().toSortedMap().forEach { (k,e) ->
                differences(k,e).forEach { (label,before,after) ->
                    Muted(label)
                    Text("$before  →  $after",color=MaterialTheme.colorScheme.primary)
                }
                if(config.str(k)!=e.before) Text("Inzwischen geändert · ${config.str(k)}",color=MaterialTheme.colorScheme.error)
                TextButton({draft.edits.remove(k)},enabled=!d.busy) {Text("Zurücknehmen")}
            }
            if(draft.edits.keys.any { it.startsWith("net") }) Text("Netzwerkänderungen können die Verbindung zum Gast unterbrechen.")
            Muted("Einige Änderungen werden erst nach einem Neustart wirksam. Kein automatischer Neustart.")
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton({d.runAction {
        try {
            val fresh=api.request(r.base+"/config") as JSONObject
            val result=api.request(r.base+"/config","PUT",draft.payload(fresh))
            review=false
            draft.edits.clear()
            reload()
            d.reportAction(api,"${r.title()} · Hardware",result)
        } catch(e:Exception) { error=e.message ?: "Änderung fehlgeschlagen"; reload() }
    }},enabled=!d.busy) {Text("Speichern")}},dismissButton={TextButton({review=false},enabled=!d.busy) {Text("Zurück")}})
}
