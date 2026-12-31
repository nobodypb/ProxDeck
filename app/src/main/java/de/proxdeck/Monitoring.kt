package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.*

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import java.text.SimpleDateFormat
import java.util.*

@Composable internal fun <T:Any> Fetch(id:Any,load:suspend ()->T,body:@Composable (T)->Unit) {
    var count by remember(id) { mutableIntStateOf(0) }
    var value by remember(id,count) { mutableStateOf<T?>(null) }
    var error by remember(id,count) { mutableStateOf("") }
    LaunchedEffect(id,count) {
        try { value=load() }
        catch(e:CancellationException) { throw e }
        catch(e:Exception) { error=e.message ?: "Abruf fehlgeschlagen" }
    }
    when {
        error.isNotEmpty() -> {
            WarningLine(error)
            TextButton({count++}) {Text("Erneut versuchen")}
        }
        value==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> body(checkNotNull(value))
    }
}

@Composable internal fun Choices(current:String,options:Map<String,String>,change:(String)->Unit) {
    Strip { options.forEach { (k,v) -> FilterChip(current==k,{change(k)},{Text(v)}) } }
}

@Composable internal fun Fact(name:String,value:String) {
    if(value.isBlank()) return
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { Muted(name) }
        Text(value,Modifier.weight(1.7f),style=MaterialTheme.typography.bodyMedium)
    }
}

internal fun sizeText(n:Double):String {
    if(!n.isFinite() || n<0) return "–"
    var bytes=n
    val unit=listOf("B","KiB","MiB","GiB","TiB","PiB").first { if(bytes<1024 || it=="PiB") true else {bytes/=1024;false} }
    return "%.1f %s".format(bytes,unit)
}

internal fun sample(row:JSONObject,metric:String):Double? {
    fun number(k:String)=row.optDouble(k).takeIf {it.isFinite() && it>=0}
    return when(metric) {
        "cpu","iowait" -> number(metric)?.times(100)
        "ram" -> {
            val used=number("memused") ?: number("mem") ?: return null
            val total=number("memtotal") ?: number("maxmem") ?: return null
            if(total>0) used*100/total else null
        }
        else -> number(metric)
    }
}

internal fun sensorTemperature(disk:JSONObject):Double? {
    val attr=disk.optJSONArray("attributes").rows().firstOrNull {
        it.optInt("id") in listOf(194,190) || it.str("name").contains("Temperature",true)
    }
    val raw=attr?.str("raw")?.substringBefore(" ")?.toDoubleOrNull()
    val nvme=Regex("(?im)^Temperature: +(-?[0-9]+) +Celsius").find(disk.str("text"))?.groupValues?.get(1)?.toDoubleOrNull()
    return (disk.str("temperature").toDoubleOrNull() ?: raw ?: nvme)?.takeIf {it in -40.0..150.0}
}

internal fun pointIndex(times:List<Long>,fraction:Float):Int {
    if(times.isEmpty())return -1
    val t=times.first()+((times.last()-times.first())*fraction.coerceIn(0f,1f)).toLong()
    return times.indices.minBy {kotlin.math.abs(times[it]-t)}
}

@Composable internal fun History(api:Api,r:JSONObject) {
    var period by remember { mutableStateOf("hour") }
    var metric by remember { mutableStateOf("cpu") }
    var refresh by remember { mutableIntStateOf(0) }
    val node=r.kind=="node"
    val types=mapOf("cpu" to "CPU","ram" to "RAM")+
        (if(node) mapOf("iowait" to "I/O-Wartezeit","loadavg" to "Last")
        else mapOf("diskread" to "Lesen","diskwrite" to "Schreiben"))+
        mapOf("netin" to "Empfang","netout" to "Versand")
    Panel {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)){Heading("Verlauf")}
            TextButton({refresh++}) {Text("Aktualisieren")}
        }
        Choices(period,mapOf("hour" to "1 Std.","day" to "Tag","week" to "Woche","month" to "Monat","year" to "Jahr")) {period=it}
        Fetch(Triple(r.base,period,refresh), {
            api.request(r.base+"/rrddata",fields=mapOf("timeframe" to period,"cf" to "AVERAGE")).rows()
                .filter {it.optLong("time")>0}.sortedBy {it.optLong("time")}
        }) { rows ->
            val series=rows.map {sample(it,metric)}
            val values=series.filterNotNull()
            if(values.isEmpty()) Muted("Keine Messwerte in diesem Zeitraum")
            else {
                val percent=metric in setOf("cpu","ram","iowait")
                fun format(n:Double)=when {
                    percent -> "%.1f %%".format(n)
                    metric=="loadavg" -> "%.2f".format(n)
                    else -> sizeText(n)+"/s"
                }
                val top=values.max()
                val scale=maxOf(top,if(percent)100.0 else 0.01)
                val primary=MaterialTheme.colorScheme.primary
                val caption="${types[metric]}   Ø ${format(values.average())}   Max. ${format(top)}"
                Text(caption,style=MaterialTheme.typography.labelLarge)
                val times=rows.map {it.optLong("time")}
                val start=times.first()
                val duration=(times.last()-start).coerceAtLeast(1)
                val step=times.zipWithNext {a,b->b-a}.sorted().let {it.getOrNull(it.size/2) ?: 0L}
                var selected by remember(times,metric){mutableIntStateOf(-1)}
                var zoom by remember { mutableStateOf(false) }
                Canvas(Modifier.fillMaxWidth().height(if(zoom)238.dp else 104.dp).semantics {contentDescription=caption}
                    .pointerInput(times,metric){detectTapGestures { selected=pointIndex(times,it.x/size.width) }}
                    .pointerInput(times,metric){detectHorizontalDragGestures {change,_->
                        change.consume()
                        selected=pointIndex(times,change.position.x/size.width)
                    }}) {
                    if(selected in times.indices) {
                        val x=size.width*(times[selected]-start)/duration
                        drawLine(primary,Offset(x,0f),Offset(x,size.height),1.dp.toPx())
                    }
                    for(i in 0..4) {
                        val y=size.height*i/4
                        drawLine(primary.copy(alpha=.14f),Offset(0f,y),Offset(size.width,y),1.dp.toPx())
                    }
                    var last:Offset?=null
                    series.forEachIndexed {i,v->
                        val point=v?.let { Offset(size.width*(times[i]-start)/duration,size.height*(1-it/scale).toFloat()) }
                        if(point!=null) {
                            drawCircle(primary,1.7.dp.toPx(),point)
                            if(i>0 && times[i]-times[i-1]<=step*1.5) last?.let {drawLine(primary,it,point,2.dp.toPx())}
                        }
                        last=point
                    }
                }
                val df=SimpleDateFormat(when(period){"hour"->"HH:mm";"year"->"dd.MM.yy";else->"dd.MM. HH:mm"},Locale.getDefault())
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Muted(df.format(Date(start*1000)))
                    Muted(df.format(Date(times.last()*1000)))
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if(selected in times.indices) Text(df.format(Date(times[selected]*1000))+" · "+(series[selected]?.let {format(it)} ?: "Messlücke"))
                        else Muted("Tippen oder ziehen")
                    }
                    TextButton({zoom=!zoom}) {Text(if(zoom)"Verkleinern" else "Vergrößern")}
                }
            }
        }
        Choices(metric,types) {metric=it}
    }
}

@Composable internal fun NodeStatus(api:Api,r:JSONObject,revision:Int,wear:Limits=Metric.WEAR.defaults,deck:Deck?=null) {
    val b=r.base
    Panel {
        Heading("System")
        Fetch(b to revision,{api.request("$b/status") as JSONObject}) {s->
            s.optJSONObject("cpuinfo")?.let {
                Fact("Prozessor",it.str("model"))
                Fact("Threads","${it.str("cpus")} · ${it.str("sockets")} Sockel")
            }
            Fact("Last 1 / 5 / 15",s.optJSONArray("loadavg")?.join(" · ")?.replace("\"","").orEmpty())
            for((k,label) in mapOf("memory" to "RAM","swap" to "Swap","rootfs" to "Systemdisk")) {
                s.optJSONObject(k)?.let {Fact(label,sizeText(it.optDouble("used"))+" / "+sizeText(it.optDouble("total")))}
            }
            val hours=s.optLong("uptime")/3600
            val days=hours/24
            val uptime=when(days) {0L->"";1L->"1 Tag · ";else->"$days Tage · "}
            Fact("Laufzeit",uptime+"${hours%24} Std. ${s.optLong("uptime")/60%60} Min.")
            Fact("PVE",s.str("pveversion"))
            Fact("Kernel",s.optJSONObject("current-kernel")?.str("release") ?: s.str("kversion"))
        }
    }
    History(api,r)
    Panel {
        var show by remember {mutableStateOf(false)}
        OptionRow("Laufwerke & SMART",if(show)"Einklappen" else "Gesundheit, Modell und SSD-Verschleiß") {show=!show}
        if(show) Fetch(b to revision,{diskList(api,b)}) { (disks,partial) ->
            if(partial)WarningLine("SMART-Abfrage abgelaufen. Zeige Laufwerke ohne Gesundheitsmessung.")
            if(disks.isEmpty()) Muted("Keine sichtbaren Laufwerke")
            disks.forEach { disk ->
                val path=disk.str("devpath")
                var smart by remember(path) {mutableStateOf(false)}
                HorizontalDivider()
                OptionRow(path+" · "+disk.str("health"),disk.str("model")+" · "+sizeText(disk.optDouble("size"))) {smart=!smart}
                diskAlerts(r,disk,wear).forEach { if(deck==null) HealthRow(it) else AlertRow(deck,it) }
                Fact("Seriennummer",disk.str("serial"))
                ssdWear(disk)?.let {Fact("SSD-Verschleiß",java.text.NumberFormat.getPercentInstance().apply {maximumFractionDigits=2}.format(it/100.0))}
                if(smart) Fetch(path to revision,{api.request("$b/disks/smart",fields=mapOf("disk" to path)) as JSONObject}) {data->
                    Fact("SMART",data.str("health"))
                    (sensorTemperature(data) ?: sensorTemperature(disk))?.let {Fact("Temperatur","%.1f °C".format(it))}
                    if(data.str("health")!=disk.str("health")) diskAlerts(r,disk,wear,data).forEach { if(deck==null) HealthRow(it) else AlertRow(deck,it) }
                    data.optJSONArray("attributes").rows().forEach { Fact(it.str("name"),it.str("raw").ifBlank {it.str("value")}) }
                    if(data.str("text").isNotBlank()) Text(data.str("text"),Modifier.horizontalScroll(rememberScrollState()),fontSize=12.sp,fontFamily=FontFamily.Monospace)
                }
            }
        }
    }
}

internal suspend fun diskList(api:Api,base:String):Pair<List<JSONObject>,Boolean> {
    val path="$base/disks/list"
    return try {api.request(path).rows() to false}
    catch(e:ApiError) {
        if(e.code !in listOf(504,596))throw e
        api.request(path,fields=mapOf("skipsmart" to "1")).rows() to true
    }
}
