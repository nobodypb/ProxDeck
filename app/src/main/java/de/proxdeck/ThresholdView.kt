package de.proxdeck

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class LimitPage(val target:JSONObject?=null,val editing:Boolean=false,val direct:Boolean=false)

@Composable internal fun ThresholdLink(d:Deck,r:JSONObject?=null) {
    if(r!=null && (r.flag("template") || r.str("id").isBlank() || metricsFor(r.kind).isEmpty())) return
    val custom=r!=null && d.thresholds.entries.containsKey(r.str("id"))
    OptionRow("Warnschwellen",when {
        r==null -> "Profilstandard und einzelne Systeme"
        custom -> "Eigene Werte"
        else -> "Profilstandard"
    }) { d.limitPage=LimitPage(r,r!=null,r!=null) }
}

@Composable internal fun ThresholdScreen(d:Deck,page:LimitPage) {
    var search by remember { mutableStateOf("") }
    val r=page.target
    fun back() {
        d.limitPage=if(page.editing && !page.direct) LimitPage() else null
    }
    BackHandler {back()}
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max=680.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton({back()}) {Icon(Icons.AutoMirrored.Filled.ArrowBack,"Zurück")}
            Column(Modifier.weight(1f)) {
                Heading("Warnschwellen")
                Text(when {
                    !page.editing -> "${d.api!!.host.host} · ${d.api!!.user}"
                    r==null -> "Profilstandard · ${d.api!!.host.host}"
                    else -> "${r.typeLabel()} · ${r.title()}"
                },maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall,
                    color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if(page.editing) {
            key(r?.str("id")) { ThresholdEditor(d,r,::back) }
        } else {
            val groups=d.resources.filter {
                !it.flag("template") && it.str("id").isNotBlank() && metricsFor(it.kind).isNotEmpty()
            }.filter { "${it.title()} ${it.node} ${it.typeLabel()}".contains(search.trim(),true) }
                .groupBy {it.kind}
            val listState=rememberLazyListState()
            Column(Modifier.widthIn(max=680.dp).fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp)) {
                Panel {OptionRow("Profilstandard","Gilt für alle Systeme ohne eigene Werte") {d.limitPage=LimitPage(editing=true)}}
                OutlinedTextField(search,{search=it;listState.requestScrollToItem(0)},Modifier.fillMaxWidth(),
                    singleLine=true,label={Text("System suchen")})
            }
            LazyColumn(Modifier.widthIn(max=680.dp).fillMaxSize(),state=listState,contentPadding=PaddingValues(14.dp)) {
                if(groups.isEmpty()) item {Muted("Keine passenden Systeme")}
                for((kind,label) in listOf("node" to "Knoten","qemu" to "VMs","lxc" to "Container","storage" to "Storage")) {
                    val rows=groups[kind] ?: continue
                    item { Heading(label) }
                    items(rows.sortedBy {it.title()},key={it.str("id")}) {row->
                        val custom=d.thresholds.entries.containsKey(row.str("id"))
                        OptionRow(row.title(),(if(row.guest)"${row.node} · " else "")+
                            if(custom)"Eigene Werte" else "Profilstandard") {d.limitPage=LimitPage(row,editing=true)}
                        HorizontalDivider()
                    }
                    item {Spacer(Modifier.height(12.dp))}
                }
            }
        }
    }
}

@Composable private fun ThresholdEditor(d:Deck,r:JSONObject?,back:()->Unit) {
    val id=r?.str("id").orEmpty()
    val metrics=metricsFor(r?.kind.orEmpty())
    val profile=d.thresholds
    fun fallback(m:Metric)=if(r==null) m.defaults else profile.get("",m)
    val initial=remember {profile.entries[id].orEmpty().filterKeys {it in metrics}.mapValues { LimitInput(it.value) }}
    var draft by remember { mutableStateOf(initial) }
    val valid=draft.values.all {it.parsed()!=null}
    Column(Modifier.widthIn(max=680.dp).fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            Sheet {
                Muted("Prozentwerte von 1 bis 100. Ein leeres Feld schaltet diese Stufe aus. Änderungen gelten ab der nächsten Abfrage.")
                for(m in metrics) {
                    val input=draft[m] ?: LimitInput(fallback(m))
                    val error=input.parsed()==null
                    fun update(v:LimitInput) {
                        draft=if(v==LimitInput(fallback(m))) draft-m else draft+(m to v)
                    }
                    Panel {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Heading(when {
                                    m!=Metric.DISK -> m.label
                                    r?.kind=="qemu" -> "Dateisysteme"
                                    r?.kind=="lxc" -> "Root-Disk"
                                    r?.kind=="node" -> "Systemdisk"
                                    else -> m.label
                                })
                                Muted(when(m) {
                                    Metric.CPU,Metric.RAM -> "3 Messwerte in Folge"
                                    Metric.DISK -> if(r?.kind=="qemu")"Pro Dateisystem über den Gastagenten" else "Bei jeder Abfrage"
                                    Metric.WEAR -> "Beim Öffnen der Laufwerke"
                                })
                            }
                            if(m in draft) TextButton({draft=draft-m}) {Text("Zurücksetzen")}
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            PercentField("Warnung",input.warn,error) {update(input.copy(warn=it))}
                            PercentField("Kritisch",input.critical,error) {update(input.copy(critical=it))}
                        }
                        if(error) Text("1 bis 100 eingeben. Kritisch muss über Warnung liegen.",
                            color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                    }
                }
                Muted(if(r==null) "Eigene Werte einzelner Systeme bleiben erhalten."
                    else "Eigene Werte ersetzen beide Stufen der jeweiligen Messgröße. Zurücksetzen übernimmt den Profilstandard.")
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            TextButton({draft=emptyMap()},Modifier.weight(1f),enabled=draft.isNotEmpty()) {Text("Alle zurücksetzen")}
            Button({
                d.storeLimits(id,draft.mapValues {checkNotNull(it.value.parsed())})
                back()
            },Modifier.weight(1f),enabled=valid && draft!=initial) { Text("Speichern") }
        }
    }
}

@Composable private fun RowScope.PercentField(label:String,value:String,error:Boolean,change:(String)->Unit) {
    OutlinedTextField(value,{if(it.length<=3 && it.all {c->c in '0'..'9'}) change(it)},
        Modifier.weight(1f),singleLine=true,isError=error,label={Text(label)},placeholder={Text("Aus")},
        suffix={Text("%")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
}
