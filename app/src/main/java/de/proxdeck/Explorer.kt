package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import okhttp3.FormBody
import org.json.JSONObject
import java.util.Base64

internal data class GuestFile(val name:String,val dir:Boolean,val bytes:Long)
internal fun parseFiles(raw:String):List<GuestFile> {
    require(raw.isEmpty() || raw.endsWith('\u0000')) {"Verzeichnis unvollständig"}
    return raw.splitToSequence('\u0000').mapNotNull {row->
        if(row.firstOrNull() !in listOf('d','f'))return@mapNotNull null
        val size=row.drop(1).substringBefore(':').toLongOrNull() ?: return@mapNotNull null
        val name=row.substringAfter(':',"")
        if(name in listOf("",".","..") || '/' in name || name.any {it.isISOControl() || it=='\uFFFD'})return@mapNotNull null
        GuestFile(name,row[0]=='d',size)
    }.sortedWith(compareByDescending<GuestFile>{it.dir}.thenBy {it.name.lowercase()}).toList()
}

internal suspend fun listFiles(api:Api,r:JSONObject,path:String):List<GuestFile> {
    require(r.kind=="qemu" && path.startsWith("/") && ".." !in path.split('/'))
    val endpoint=r.base+"/agent"
    // PVE expects repeated command fields. Never interpolate a path into a shell script.
    val body=FormBody.Builder().apply {
        for(part in listOf("/usr/bin/find",path,"-mindepth","1","-maxdepth","1","-printf","%y%s:%f\\0"))add("command",part)
    }.build()
    val pid=(api.request("$endpoint/exec","POST",upload=body) as JSONObject).getInt("pid")
    repeat(20) {
        delay(300)
        val info=api.request("$endpoint/exec-status",fields=mapOf("pid" to pid.toString())) as JSONObject
        if(info.flag("exited")) {
            check(info.optInt("exitcode",-1)==0 && !info.flag("out-truncated")) {"Ordner nicht lesbar oder Liste zu groß."}
            return parseFiles(info.str("out-data"))
        }
    }
    error("Zeitüberschreitung beim Lesen des Verzeichnisses")
}

internal suspend fun previewFile(api:Api,r:JSONObject,path:String):String {
    val result=api.request(r.base+"/agent/file-read",fields=mapOf("file" to path,"count" to "65536","decode" to "0")) as JSONObject
    val data=Base64.getDecoder().decode(result.getString("content").filterNot {it.isWhitespace()})
    check(0.toByte() !in data) {"Keine Textdatei"}
    return data.toString(Charsets.UTF_8).ifEmpty {"(leer)"}+
        if(result.flag("truncated") || data.size==65536)"\n… Vorschau bis 64 KiB" else ""
}

@Composable internal fun FileExplorer(d:Deck,r:JSONObject) {
    if(r.kind!="qemu") {
        OptionRow("Dateimanager in der Shell","Befehl mc vorbereiten · Midnight Commander erforderlich") {
            d.open(r)
            d.active?.takeIf {it.target.base==r.base}?.suggestion="mc"
        }
        return
    }
    var open by remember(r.base) {mutableStateOf(false)}
    OptionRow("Dateien ansehen","Linux · QEMU-Gastagent mit Exec- und Leserechten"){open=true}
    if(!open)return
    val api=checkNotNull(d.api)
    var path by remember {mutableStateOf("")}
    var file by remember {mutableStateOf("")}
    var query by remember(path) {mutableStateOf("")}
    fun back() {
        when {
            file.isNotEmpty()->file=""
            path.length>1->path=path.substringBeforeLast('/').ifEmpty {"/"}
            else->open=false
        }
    }
    AlertDialog(onDismissRequest={back()},title={Heading(if(path.isEmpty())"Dateien · "+r.title() else file.ifEmpty {path})},text={
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            when {
                path.isEmpty()->Text("ProxDeck führt pro Ordner /usr/bin/find (GNU) über den Gastagenten aus. Es zeigt reguläre Dateien und Verzeichnisse, ohne symbolischen Links zu folgen. Textvorschau bis 64 KiB. Der Agent liest mit Systemrechten.")
                file.isNotEmpty()->Fetch(api to file,{previewFile(api,r,file)}) {data->
                    SelectionContainer {Text(data,Modifier.verticalScroll(rememberScrollState()),fontFamily=FontFamily.Monospace,fontSize=12.sp)}
                }
                else->Fetch(api to path,{listFiles(api,r,path)}) {entries->
                    Field("In ${entries.size} Einträgen suchen",query){query=it}
                    val visible=remember(entries,query){entries.filter {it.name.contains(query,true)}}
                    if(visible.isEmpty())Muted("Keine Einträge")
                    LazyColumn(Modifier.heightIn(max=400.dp)) {
                        items(visible) {item->
                            OptionRow(item.name,if(item.dir)"Ordner" else sizeText(item.bytes.toDouble())) {
                                val next=path.trimEnd('/')+"/"+item.name
                                if(item.dir)path=next else file=next
                            }
                        }
                    }
                }
            }
        }
    },confirmButton={
        if(path.isEmpty())TextButton({path="/"}){Text("Ordner lesen")}
        else if(file.isNotEmpty() || path.length>1)TextButton({back()}){Text("Zurück")}
    },dismissButton={TextButton({open=false}){Text("Schließen")}})
}
