package de.proxdeck

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal val homeModules=listOf("Favoriten","Auslastung","Knoten","Cluster")
internal fun orderModules(input:List<String>)=(input.filter {it in homeModules}+homeModules).distinct()

@Composable internal fun Customize(d:Deck,close:()->Unit) {
    var order by remember { mutableStateOf(d.modules) }
    var hidden by remember { mutableStateOf(d.hiddenModules) }
    AlertDialog(onDismissRequest=close,title={Text("Übersicht anpassen")},text={
        Column {
            Muted("Der Systemzustand bleibt immer oben.")
            order.forEachIndexed {i,title->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(title !in hidden,{ hidden=if(it)hidden-title else hidden+title })
                    Text(title,Modifier.weight(1f))
                    fun move(j:Int) {order=order.toMutableList().apply {add(j,removeAt(i))}}
                    IconButton({move(i-1)},enabled=i>0) {Text("↑")}
                    IconButton({move(i+1)},enabled=i<order.lastIndex) {Text("↓")}
                }
            }
        }
    },confirmButton={TextButton({d.modules=order;d.hiddenModules=hidden;d.save();close()}) {Text("Speichern")}},
        dismissButton={TextButton(close){Text("Abbrechen")}})
}

@Composable internal fun Finder(d:Deck,close:()->Unit) {
    var q by remember {mutableStateOf("")}
    val results=inventoryRows(d.resources,"",q).sortedByDescending {d.favoriteKey(it) in d.favorites}
    val tasks=d.tasks.filter {q.isNotBlank() && listOf(it.node,it.kind,it.str("id"),it.str("status")).joinToString(" ").contains(q.trim(),true)}
    AlertDialog(onDismissRequest=close,title={Heading("Schnellsuche")},text={
        Column {
            Field("Name, ID, Tag, Knoten oder Task",q){q=it}
            LazyColumn(Modifier.weight(1f,false)) {
                if(results.isEmpty() && tasks.isEmpty())item {Muted("Keine Treffer")}
                items(results) {r->
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {OptionRow(r.title(),"${{r.typeLabel()} · ${{r.str("status").statusLabel()}") {
                            close();d.selected=r
                        }}
                        if(r.kind=="node" && r.str("status")=="online" || r.guest && r.str("status")=="running")
                            TextButton({close();d.open(r)}) {Text(if(r.kind=="qemu")"Seriell" else "Shell")}
                    }
                    HorizontalDivider()
                }
                items(tasks) {t-> OptionRow("${{t.kind} · ${{t.node}",t.str("status")) {
                    close();d.selected=null;d.page=3;d.showTask=taskPath(t.str("upid"))
                }}
            }
        }
    },confirmButton={TextButton(close){Text("Schließen")}})
}

@Composable internal fun MiniStats(d:Deck,r:JSONObject) {
    val keys=if(r.kind=="storage") listOf(Metric.DISK) else listOf(Metric.CPU,Metric.RAM)+
        if(r.kind=="qemu") emptyList() else listOf(Metric.DISK)
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        keys.forEach {m->
            val v=when(m) {
                Metric.CPU->r.optDouble("cpu")
                Metric.RAM->r.ratio("mem")
                else->r.ratio("disk")
            }
            if(v!=null && v.isFinite() && v>=0) Column(Modifier.weight(1f)) {
                Text((if(m==Metric.DISK)"Disk" else m.name)+" %.0f%%".format(v*100),style=MaterialTheme.typography.labelSmall)
                LinearProgressIndicator(progress={v.toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth(),
                    color=healthColor(d.thresholds.get(r.str("id"),m).level(v)))
            }
        }
    }
}
