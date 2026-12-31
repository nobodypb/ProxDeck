package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

internal fun deckColors(theme:String):ColorScheme {
    val light=theme=="Hell"
    val primary=if(light) Color(0xFFA34209) else Color(0xFFFFA363)
    val accent=if(light) Color(0xFF006B60) else Color(0xFF64DECA)
    val card=if(light) Color.White else Color(0xFF162335)
    val bg=when(theme) {"Hell"->Color(0xFFF2F5FA); "AMOLED"->Color.Black; else->Color(0xFF0C1420)}
    val ink=if(light) Color(0xFF13243A) else Color(0xFFF0F4FA)
    val sub=if(light) Color(0xFF495C72) else Color(0xFFADBDD0)
    val alt=if(light) Color(0xFFE4ECF5) else Color(0xFF23354A)
    return (if(light) lightColorScheme() else darkColorScheme()).copy(
        primary=primary,onPrimary=if(light) Color.White else Color(0xFF351800),
        secondary=accent, onSecondary=if(light) Color.White else Color(0xFF062C36),
        primaryContainer=if(light) Color(0xFFFFE6D3) else Color(0xFF4A3022),onPrimaryContainer=primary,
        secondaryContainer=if(light) Color(0xFFD8F5EF) else Color(0xFF173E42),onSecondaryContainer=accent,
        background=bg,onBackground=ink,surface=bg,onSurface=ink,
        surfaceVariant=alt,onSurfaceVariant=sub,surfaceContainer=card,
        surfaceContainerLow=card,surfaceContainerHigh=card,surfaceContainerHighest=alt,
        outline=sub.copy(alpha=.65f),outlineVariant=sub.copy(alpha=.18f),surfaceTint=Color.Transparent)
}

@Composable internal fun StatusLabel(text:String,color:Color=MaterialTheme.colorScheme.secondary) {
    Row(Modifier.background(color.copy(alpha=.12f),RoundedCornerShape(24.dp)).padding(horizontal=10.dp,vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(7.dp)){drawCircle(color)}
        Text(text,color=color,style=MaterialTheme.typography.labelMedium,maxLines=1)
    }
}

internal fun JSONObject.typeLabel()=when(kind) {
    "qemu" -> "VM"
    "lxc" -> "LXC"
    "node" -> "Node"
    "storage" -> "Storage"
    else -> kind.uppercase()
}
internal fun String.statusLabel()=when(this) {
    "running" -> "Aktiv"
    "stopped" -> "Aus"
    "paused" -> "Pausiert"
    "online" -> "Online"
    "offline" -> "Offline"
    "available" -> "Verfügbar"
    "error" -> "Fehler"
    "unknown","" -> "Unbekannt"
    else -> this
}
@Composable internal fun statusTint(status:String)=when(status) {
    "running","online","available" -> MaterialTheme.colorScheme.secondary
    "offline","error" -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable internal fun TopBar(d:Deck,r:JSONObject?,outdated:Boolean) {
    var find by remember {mutableStateOf(false)}
    if(find) Finder(d){find=false}
    Row(Modifier.fillMaxWidth().padding(horizontal=5.dp).heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically) {
        if(r!=null) IconButton({d.selected=null}) {Icon(Icons.AutoMirrored.Filled.ArrowBack,"Zurück")}
        else Image(painterResource(R.drawable.logo),null,Modifier.padding(horizontal=7.dp).size(34.dp))
        Column(Modifier.weight(1f).padding(horizontal=5.dp,vertical=4.dp)) {
            val guest=r?.guest==true
            val title=if(r==null) d.api!!.host.host else if(guest) r.str("name").ifBlank {r.title()} else r.title()
            Text(title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(r!=null) {
                val sub=if(guest) "${r.typeLabel()} ${r.str("vmid")} · ${r.node}" else r.typeLabel()
                Text(sub,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
        IconButton({find=true}) {Icon(Icons.Default.Search,"Schnellsuche")}
        if(r!=null) {
            StatusLabel(r.str("status").statusLabel(),statusTint(r.str("status")))
            IconButton({d.desktop()}) {Text("↗",Modifier.semantics { contentDescription="Weboberfläche" },fontSize=24.sp)}
        } else {
            if(d.page!=0 && (outdated || d.health.findings.isNotEmpty())) IconButton({d.healthOpen=true}) {
                Icon(Icons.Default.Warning,"Systemzustand · "+if(outdated)"Daten veraltet" else d.health.summary,
                    tint=healthColor(d.health.findings.firstOrNull()?.level ?: Severity.UNKNOWN))
            }
            TextButton({d.desktop()}) { Text("Web-UI ↗") }
        }
    }
}

@Composable internal fun WarningLine(text:String) {
    var show by remember { mutableStateOf(false) }
    Text(text,Modifier.fillMaxWidth().clickable { show=true }.padding(horizontal=14.dp,vertical=6.dp),
        color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall,maxLines=2,overflow=TextOverflow.Ellipsis)
    if(show) AlertDialog(onDismissRequest={show=false},text={Text(text)},confirmButton={TextButton({show=false}) {Text("Schließen")}})
}

@Composable internal fun TerminalGlyph(color:Color) {
    Canvas(Modifier.size(22.dp)) {
        val u=size.width/24
        drawRoundRect(color,Offset(2*u,4*u),Size(20*u,16*u),CornerRadius(3*u),style=Stroke(1.7f*u))
        fun line(x:Int,y:Int,a:Int,b:Int)=drawLine(color,Offset(x*u,y*u),Offset(a*u,b*u),1.8f*u,StrokeCap.Round)
        line(7,9,10,12); line(10,12,7,15); line(13,15,17,15)
    }
}

@Composable internal fun BottomTabs(page:Int,select:(Int)->Unit) {
    val labels=listOf("Übersicht","Inventar","Shell","Tasks","Mehr")
    val icons=listOf(Icons.Default.Home,Icons.AutoMirrored.Filled.List,Icons.Default.PlayArrow,Icons.Default.CheckCircle,Icons.Default.MoreVert)
    val scheme=MaterialTheme.colorScheme
    val height=androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val landscape=height<with(androidx.compose.ui.platform.LocalDensity.current) {480.dp.roundToPx()}
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().background(scheme.surfaceContainer)) {
        labels.forEachIndexed { i,name ->
            val selected=i==page
            val color=if(selected) scheme.primary else scheme.onSurfaceVariant
            Column(Modifier.weight(1f).selectable(selected,role=Role.Tab) {select(i)}
                .heightIn(min=if(landscape)48.dp else 60.dp).padding(vertical=4.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                Box(Modifier.size(44.dp,27.dp).background(if(selected) color.copy(alpha=.13f) else Color.Transparent,
                    RoundedCornerShape(15.dp)),contentAlignment=Alignment.Center) {
                    if(i==2) TerminalGlyph(color) else Icon(icons[i],null,Modifier.size(21.dp),tint=color)
                }
                Text(name,color=color,fontSize=11.sp,lineHeight=14.sp,maxLines=1,fontWeight=if(selected)FontWeight.Bold else FontWeight.Medium,
                    overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable internal fun FontSetting(d:Deck) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text("Schriftgröße",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(14.dp)),
            verticalAlignment=Alignment.CenterVertically) {
            IconButton({d.resizeShell(d.shellSize-1)},enabled=d.shellSize>SHELL_SIZES.first,
                modifier=Modifier.semantics {contentDescription="Schrift verkleinern"}) {Text("−",fontSize=22.sp)}
            Text("${d.shellSize} sp",fontWeight=FontWeight.Bold)
            IconButton({d.resizeShell(d.shellSize+1)},enabled=d.shellSize<SHELL_SIZES.last) {Icon(Icons.Default.Add,"Schrift vergrößern")}
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text("root@pve:~# uptime",Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,
            color=MaterialTheme.colorScheme.secondary,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,fontSize=d.shellSize.sp)
        TextButton({d.resizeShell(DEFAULT_SHELL_SIZE)},enabled=d.shellSize!=DEFAULT_SHELL_SIZE) {Text("Standard")}
    }
}
