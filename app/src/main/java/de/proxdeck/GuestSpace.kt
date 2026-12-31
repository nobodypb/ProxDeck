package de.proxdeck

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.*

internal data class Space(val mount:String,val used:Long,val total:Long) {
    val free get()=total-used
    val fraction get()=used.toDouble()/total
}
internal data class SpaceResult(val volumes:List<Space> = emptyList(),val note:String="")

private fun measured(o:JSONObject,mount:String,usedKey:String,totalKey:String):Space? {
    val total=o.str(totalKey).toLongOrNull() ?: return null
    val used=o.str(usedKey).toLongOrNull() ?: return null
    if(total<=0 || used !in 0..total)return null
    return Space(mount,used,total)
}

internal fun guestVolumes(data:Any?):List<Space> {
    val raw=if(data is JSONObject)data.opt("result") else data
    return raw.rows().mapNotNull {fs->
        val mount=fs.str("mountpoint").ifBlank {fs.str("name")}
        if(mount.isBlank() || fs.str("type").lowercase() in setOf("tmpfs","devtmpfs","proc","sysfs","squashfs","iso9660"))null
        else measured(fs,mount,"used-bytes","total-bytes")
    }.distinct().sortedBy {it.mount}
}

internal suspend fun readSpace(api:Api,r:JSONObject):SpaceResult {
    if(r.flag("template"))return SpaceResult(note="Vorlage")
    if(r.str("status")!="running")return SpaceResult(note="Gast nicht aktiv · kein aktueller Messwert")
    return try {
        if(r.kind=="lxc") {
            val root=measured(r,"/","disk","maxdisk") ?: (api.request(r.base+"/status/current") as JSONObject).let {
                if(it.str("status")=="running")measured(it,"/","disk","maxdisk") else null
            }
            if(root==null) SpaceResult(note="Keine Messung der Root-Disk") else SpaceResult(listOf(root))
        } else {
            val fs=guestVolumes(api.request(r.base+"/agent/get-fsinfo"))
            if(fs.isEmpty())SpaceResult(note="Gastagent meldet keine Dateisystemgrößen") else SpaceResult(fs)
        }
    } catch(e:CancellationException) {throw e}
      catch(e:ApiError) {SpaceResult(note=when {
          e.code==403 -> "Keine Leserechte für die Speicherabfrage"
          e.code==401 -> "Sitzung abgelaufen"
          r.kind=="qemu" -> "Gastagent oder Dateisystemabfrage nicht verfügbar · HTTP ${e.code}"
          else -> "Abruf fehlgeschlagen · HTTP ${e.code}"
      })}
      catch(e:Exception) {SpaceResult(note="Abruf fehlgeschlagen · "+failureType(e))}
}

@Composable private fun Volumes(result:SpaceResult?,limits:Limits) {
    if(result==null) {Muted("Wird abgefragt …");return}
    if(result.note.isNotEmpty())Muted(result.note)
    for(fs in result.volumes) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(fs.mount,Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
            Text("%.1f %% belegt".format(fs.fraction*100),style=MaterialTheme.typography.bodyMedium)
        }
        LinearProgressIndicator(progress={fs.fraction.toFloat()},modifier=Modifier.fillMaxWidth(),
            color=healthColor(limits.level(fs.fraction)))
        Row(Modifier.fillMaxWidth()) {
            for((label,value) in listOf("Belegt" to fs.used,"Frei" to fs.free,"Gesamt" to fs.total))
                Column(Modifier.weight(1f)) {Muted(label);Text(sizeText(value.toDouble()),style=MaterialTheme.typography.bodyMedium)}
        }
    }
}

@Composable internal fun SingleGuestSpace(d:Deck,r:JSONObject) {
    var show by remember(r.base) {mutableStateOf(false)}
    var count by remember { mutableIntStateOf(0) }
    val api=checkNotNull(d.api)
    OptionRow("Speicherplatz",if(show)"Einklappen" else if(r.kind=="lxc")"Root-Disk" else "Dateisysteme im Gast"){show=!show}
    if(show) {
        Fetch(Triple(r.base,count,r.str("status")),{readSpace(api,r)}) {
            Volumes(it,d.thresholds.get(r.str("id"),Metric.DISK))
            TextButton({count++}) {Text("Speicher aktualisieren")}
        }
    }
}

@Composable internal fun GuestSpace(d:Deck,close:()->Unit) {
    BackHandler(onBack=close)
    val api=checkNotNull(d.api)
    var revision by remember {mutableIntStateOf(0)}
    val rows=remember(api,revision) {d.resources.filter {it.guest && !it.flag("template")}.sortedBy {it.optInt("vmid")}}
    val results=remember(rows,revision) {mutableStateMapOf<String,SpaceResult>()}
    val started=remember(rows,revision) {java.text.DateFormat.getTimeInstance().format(java.util.Date())}
    var search by remember {mutableStateOf("")}
    var fullest by remember {mutableStateOf(false)}
    LaunchedEffect(api,rows,revision) {
        val gate=Semaphore(3)
        for(r in rows) launch {gate.withPermit {results[r.base]=readSpace(api,r)}}
    }
    Column(Modifier.fillMaxSize().padding(horizontal=14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            TextButton(close){Text("← Inventar")}
            Spacer(Modifier.weight(1f))
            TextButton({revision++},enabled=results.size==rows.size){ Text("Aktualisieren") }
        }
        Heading("Speicherplatz · ${results.size}/${rows.size} Gäste")
        Muted("Abruf ab $started · LXC-Root-Disk und VM-Dateisysteme. Frei = Gesamt minus belegt, einschließlich reservierter Blöcke.")
        Field("Gast, ID oder Knoten",search){search=it}
        FilterChip(fullest,{fullest=!fullest},{Text("Höchste Belegung zuerst")})
        val filtered=inventoryRows(rows,"guests",search)
        val visible=if(!fullest)filtered else filtered.sortedByDescending {r->results[r.base]?.volumes?.maxOfOrNull {it.fraction} ?: -1.0}
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=12.dp)) {
            if(visible.isEmpty())item {Muted("Keine passenden Gäste")}
            items(visible,key={it.base}) {r->
                Panel {
                    Heading(r.title())
                    Muted(r.typeLabel()+" · "+r.node)
                    Volumes(results[r.base],d.thresholds.get(r.str("id"),Metric.DISK))
                }
            }
        }
    }
}

internal fun spaceFindings(r:JSONObject,result:SpaceResult,thresholds:Thresholds):List<Finding> {
    if(r.flag("template") || r.str("status")!="running")return emptyList()
    val id=r.str("id")
    val limits=thresholds.get(id,Metric.DISK)
    if(limits.warning==null && limits.critical==null)return emptyList()
    val name=r.typeLabel()+" "+r.title()
    if(result.volumes.isEmpty())return listOf(Finding(Severity.UNKNOWN,"$name · Speicherplatz ungeklärt",result.note,id,condition=alertKey("measurement",result.note)))
    return result.volumes.mapNotNull {fs->
        val level=limits.level(fs.fraction) ?: return@mapNotNull null
        Finding(level,"$name · ${fs.mount} · %.1f %% belegt".format(fs.fraction*100),
            "${sizeText(fs.free.toDouble())} frei von ${sizeText(fs.total.toDouble())}. Belegung prüfen.",id,condition=if(r.kind=="lxc")"disk" else alertKey("mount",fs.mount))
    }
}

internal fun spaceTargets(rows:List<JSONObject>,thresholds:Thresholds):List<JSONObject> {
    val down=rows.filter {it.kind=="node" && it.str("status")=="offline"}.map {it.node}.toSet()
    return rows.filter {r->(r.kind=="qemu" || r.kind=="lxc" && r.ratio("disk")==null) &&
        r.str("status")=="running" && !r.flag("template") && r.node !in down &&
        thresholds.get(r.str("id"),Metric.DISK)!=Limits(null,null)}
}

internal suspend fun checkSpaces(api:Api,targets:List<JSONObject>):Map<String,SpaceResult> = coroutineScope {
    val gate=Semaphore(3)
    targets.map {r-> async {gate.withPermit {r.base to readSpace(api,r)}}}.awaitAll().toMap()
}
