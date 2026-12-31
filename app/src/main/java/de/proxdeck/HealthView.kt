package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat

@Composable internal fun healthColor(level:Severity?):Color=when(level) {
    Severity.CRITICAL -> MaterialTheme.colorScheme.error
    Severity.WARNING -> MaterialTheme.colorScheme.primary
    Severity.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    null -> MaterialTheme.colorScheme.secondary
}

@Composable private fun Signal(level:Severity?,color:Color) {
    val icon=when(level) {
        Severity.CRITICAL,Severity.WARNING -> Icons.Default.Warning
        Severity.UNKNOWN -> Icons.Default.Info
        null -> Icons.Default.CheckCircle
    }
    Icon(icon,null,tint=color,modifier=Modifier.size(21.dp))
}

@Composable internal fun HealthSummary(d:Deck,outdated:Boolean) {
    val h=d.health
    val first=h.findings.firstOrNull()
    val pending=h.sampled==null || outdated
    val level=first?.level ?: if(pending || h.hiddenCount>0) Severity.UNKNOWN else null
    val color=healthColor(level)
    val title=when {
        outdated -> "Stand veraltet"
        h.sampled==null -> "Status wird geladen …"
        else -> h.watchSummary()
    }
    Row(Modifier.fillMaxWidth().background(color.copy(alpha=.11f),RoundedCornerShape(12.dp))
        .clickable(onClickLabel="Systemzustand öffnen"){d.healthOpen=true}
        .heightIn(min=48.dp).padding(horizontal=11.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
        Signal(level,color)
        Column(Modifier.weight(1f)) {
            Text(title,color=color,style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold,
                modifier=Modifier.semantics {liveRegion=LiveRegionMode.Polite})
            if(first!=null) Text(first.title,style=MaterialTheme.typography.bodySmall,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        Text("›",color=color,style=MaterialTheme.typography.titleLarge)
    }
}

@Composable internal fun HealthRow(item:Finding,open:(()->Unit)?=null) {
    val color=healthColor(item.level)
    Row(Modifier.fillMaxWidth().then(if(open!=null) Modifier.clickable(onClick=open) else Modifier)
        .padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Signal(item.level,color)
        Column(Modifier.weight(1f)) {
            Text(item.level.label,color=color,style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
            Text(item.title,style=MaterialTheme.typography.bodyLarge,fontWeight=FontWeight.SemiBold)
            Muted(item.detail)
        }
        if(open!=null) Text("›",style=MaterialTheme.typography.titleLarge)
    }
}

@Composable internal fun HealthPage(d:Deck,outdated:Boolean) {
    val h=d.health
    val date=remember {DateFormat.getTimeInstance(DateFormat.MEDIUM)}
    val resources=remember(d.resources) { d.resources.associateBy {it.str("id")} }
    val sections=h.findings.partition {it.log==null}
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max=840.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton({d.healthOpen=false}) {Icon(Icons.AutoMirrored.Filled.ArrowBack,"Zurück")}
            Heading("Systemzustand")
            Spacer(Modifier.weight(1f))
            TextButton({d.limitPage=LimitPage()}) {Text("Warnschwellen")}
        }
        LazyColumn(Modifier.widthIn(max=840.dp).fillMaxSize(),contentPadding=PaddingValues(12.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item {
                if(outdated) WarningLine(d.warning.ifBlank {"Stand veraltet · Seit mindestens 30 Sekunden keine neuen Daten"})
                Text(when {
                    h.sampled==null -> if(outdated)"Keine aktuellen Daten" else "Status wird geladen …"
                    h.findings.isNotEmpty() -> h.watchSummary()
                    outdated -> "Keine aktuellen Daten"
                    else -> h.watchSummary()
                },style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                h.wallTime?.let {Muted("Stand ${date.format(java.util.Date(it))} · Sichtbare Ressourcen")}
            }
            item { IgnoredList(d) }
            listOf("Ressourcen und Cluster" to sections.first,"Letzte Tasks · 24 Stunden" to sections.second).forEach { (name,list) ->
                if(list.isNotEmpty()) item {Heading(name)}
                items(list) {item->
                    val target=resources[item.resource]
                    val log=item.log
                    val open:(()->Unit)?=when {
                        target!=null -> {{ d.healthOpen=false; d.selected=target }}
                        log!=null -> {{ d.healthOpen=false;d.selected=null;d.page=3;d.runningOnly=false;d.showTask=log }}
                        else -> null
                    }
                    Panel {AlertRow(d,item,open)}
                }
            }
            item {
                Panel {
                    Heading("Was wird geprüft?")
                    Muted("Quorum, Knoten, Gaststatus, HA-Fehler und Storage. Ausgeschaltete Gäste und deaktivierte Speicher sind zulässig.")
                    Muted("Grenzwerte je System unter Warnschwellen. CPU und RAM werden nach drei Messwerten in Folge gemeldet. VM-Dateisysteme werden separat über den Gastagenten geprüft, LXC-Root-Disks über Proxmox.")
                    Muted("Nur sichtbare, zuletzt gemeldete Tasks der letzten 24 Stunden. Ein fehlgeschlagener Task bleibt auch nach einem erfolgreichen neuen Versuch in der Liste.")
                    Muted("SMART und SSD-Verschleiß werden beim Öffnen unter Knoten → Laufwerke & SMART geprüft.")
                }
            }
        }
    }
}

@Composable internal fun AlertRow(d:Deck,item:Finding,open:(()->Unit)?=null) {
    val rule=item.ignoreRule()
    var confirm by remember(rule.key) {mutableStateOf(false)}
    if(d.ignored.any {it.key==rule.key && it.active(System.currentTimeMillis())})return
    HealthRow(item,open)
    TextButton({confirm=true}) { Text("Meldung ignorieren") }
    if(confirm)AlertDialog(onDismissRequest={confirm=false},
        title={Text("${item.level.label} ignorieren?")},
        text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Heading(item.title)
            Text(if(rule.until!=0L)"Nur dieser Task wird ausgeblendet. Neue Tasks werden weiter gemeldet."
                else "Diese Meldung bleibt in diesem Profil auch bei geänderten Messwerten ausgeblendet. Andere Schweregrade werden weiterhin gemeldet.")
            Text("Gilt für App, Widget und Hintergrundprüfung. Unter „Systemzustand“ kannst du die Meldung wieder aktivieren.")
        }},
        confirmButton={TextButton({confirm=false;d.changeIgnore(rule,true)}){Text("Ignorieren")}},
        dismissButton={TextButton({confirm=false}){Text("Abbrechen")}})
}

@Composable internal fun IgnoredList(d:Deck) {
    val now=System.currentTimeMillis()
    val rules=d.ignored.filter {it.active(now)}
    if(rules.isEmpty())return
    var show by remember {mutableStateOf(false)}
    OptionRow("Ignorierte Meldungen · ${rules.size}",if(show)"Einklappen" else "Anzeigen und wieder aktivieren") {show=!show}
    if(show) {
        Muted("Die Titel zeigen die Werte beim Ignorieren. Nur die angegebene Stufe ist stumm.")
        rules.forEach {rule->
            HorizontalDivider()
            Text(rule.label,style=MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Muted(rule.level.label)
                Spacer(Modifier.weight(1f))
                TextButton({d.changeIgnore(rule,false)}) {Text("Wieder aktivieren")}
            }
        }
    }
}
