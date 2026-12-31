package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

@Composable internal fun ResourceIcon(r:JSONObject) {
    val tint=MaterialTheme.colorScheme.onSurfaceVariant
    val dot=statusTint(r.str("status"))
    Canvas(Modifier.size(34.dp)) {
        val u=size.width/34
        fun p(x:Int,y:Int)=Offset(x*u,y*u)
        fun line(x:Int,y:Int,a:Int,b:Int)=drawLine(tint,p(x,y),p(a,b),1.6f*u,StrokeCap.Round)
        fun rect(x:Int,y:Int,w:Int,h:Int)=drawRoundRect(tint,p(x,y),Size(w*u,h*u),CornerRadius(1.7f*u),style=Stroke(1.6f*u))
        drawRoundRect(tint.copy(alpha=.09f),cornerRadius=CornerRadius(10*u))
        when(r.kind) {
            "node"->for(y in listOf(9,18)) {rect(8,y,18,6);drawCircle(tint,1.1f*u,p(12,y+3))}
            "qemu"->{rect(8,9,18,13);line(17,22,17,25);line(13,25,21,25)}
            "lxc"->{
                for(x in listOf(9,25)) {
                    line(17,8,x,12);line(x,12,x,22);line(x,22,17,26);line(x,12,17,16)
                }
                line(17,16,17,26)
            }
            else -> {rect(8,17,18,7);line(8,17,11,10);line(11,10,23,10);line(23,10,26,17);line(12,20,14,20)}
        }
        drawCircle(dot,3.8f*u,p(31,30))
    }
}

@Composable internal fun FavoriteButton(d: Deck,r: JSONObject) {
    val key=d.favoriteKey(r)
    val star=key in d.favorites
    IconToggleButton(star,{checked ->
        d.favorites=if(checked) d.favorites+key else d.favorites-key
        d.save()
    },modifier=Modifier.semantics {
        contentDescription=if(star)"Aus Favoriten entfernen" else "Zu Favoriten hinzufügen"
    }) {
        Text(if(star) "★" else "☆",fontSize=23.sp,
            color=if(star)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable fun Resource(d: Deck,r: JSONObject) {
    val status=r.str("status")
    val name=if(r.guest) r.str("name").ifBlank {r.title()} else if(r.kind=="storage") r.str("storage") else r.title()
    Row(Modifier.fillMaxWidth().clickable {d.selected=r}.heightIn(min=56.dp).padding(start=2.dp),
        verticalAlignment=Alignment.CenterVertically) {
        ResourceIcon(r)
        Column(Modifier.weight(1f).padding(horizontal=11.dp,vertical=5.dp)) {
            Text(name,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyLarge)
            val sub=when {
                r.guest -> "${r.typeLabel()} ${r.str("vmid")} · ${r.node}"
                r.kind=="storage" -> "Storage · ${r.node}"
                else -> r.typeLabel()
            }
            Text("$sub · ${status.statusLabel()}",style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            d.health.byResource[r.str("id")]?.firstOrNull()?.let { item ->
                Text(item.level.label+" · "+item.title.substringAfterLast(" · "),color=healthColor(item.level),
                    style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
            }
            if(r.str("tags").isNotBlank()) Text(r.str("tags").replace(";"," · "),style=MaterialTheme.typography.labelSmall,
                color=MaterialTheme.colorScheme.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(status in listOf("online","running","available")) MiniStats(d,r)
        }
        FavoriteButton(d,r)
    }
}

@Composable private fun RowScope.Count(label:String,value:String,select:()->Unit) {
    Column(Modifier.weight(1f).clickable(onClick=select).heightIn(min=52.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Text(value,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
        Muted(label)
    }
}

@Composable private fun LoadPanel(d:Deck,nodes:List<JSONObject>,guests:List<JSONObject>) {
    Panel {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Heading("Auslastung")
            Muted("${d.history.size} Messpunkte")
        }
        listOf("CPU","RAM","Systemdisk","Gäste I/O").forEachIndexed { i,label ->
            val metric=listOf("cpu","mem","disk","netin")[i]
            val sources=if(i==3)guests else nodes.filter {it.str("status")=="online"}
            val valid=sources.isNotEmpty() && sources.none {it.isNull(metric)} && d.history.isNotEmpty()
            val scale=if(i==3)(d.history.maxOfOrNull { it[i] } ?: 1.0).coerceAtLeast(.01) else 1.0
            val values=d.history.map { (it[i]/scale).toFloat().coerceIn(0f,1f) }
            val color=if(i%2==1) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
            Row(Modifier.fillMaxWidth().heightIn(min=29.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(label,Modifier.width(88.dp),style=MaterialTheme.typography.bodyMedium)
                if(valid) {
                    Canvas(Modifier.weight(1f).height(23.dp)) {
                        fun point(n:Int)=Offset(size.width*n/(values.size-1).coerceAtLeast(1),
                            (size.height-4.dp.toPx())*(1-values[n])+2.dp.toPx())
                        drawLine(color.copy(alpha=.16f),Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
                        if(values.size>1) {
                            val path=Path().apply {
                                moveTo(0f,size.height)
                                values.indices.forEach {val p=point(it);lineTo(p.x,p.y)}
                                lineTo(size.width,size.height)
                                close()
                            }
                            drawPath(path,Brush.verticalGradient(listOf(color.copy(alpha=.26f),color.copy(alpha=.015f))))
                            for(n in 1 until values.size) drawLine(color,point(n-1),point(n),1.6.dp.toPx(),StrokeCap.Round)
                        }
                        drawCircle(color,2.dp.toPx(),point(values.lastIndex))
                    }
                    val result=if(i==3)"%.2f MiB/s".format(d.history.last()[i]) else "%.1f %%".format(values.last()*100)
                    Text(result,Modifier.widthIn(min=88.dp).padding(start=7.dp),textAlign=androidx.compose.ui.text.style.TextAlign.End,
                        style=MaterialTheme.typography.labelLarge)
                } else Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd) { Muted("Keine Messdaten") }
            }
        }
    }
}

@Composable fun Dashboard(d: Deck,outdated:Boolean) {
    val nodes=d.resources.filter {it.kind=="node"}
    val cluster=d.cluster.firstOrNull {it.kind=="cluster"}
    val guests=d.resources.filter {it.guest}
    val favorites=d.resources.filter {d.favoriteKey(it) in d.favorites}
    fun inventory(type:String) {
        d.inventoryType=type
        d.inventoryQuery=""
        d.inventoryPosition.requestScrollToItem(0)
        d.page=1
    }
    var editing by remember {mutableStateOf(false)}
    if(editing) Customize(d){editing=false}
    @Composable fun Status() {
        Panel {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(cluster?.str("name")?.ifEmpty {null} ?: "Übersicht",Modifier.weight(1f),fontWeight=FontWeight.Bold,
                    style=MaterialTheme.typography.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
                when(cluster?.optInt("quorate",-1)) {
                    1 -> StatusLabel("Quorum erreicht")
                    0 -> StatusLabel("Kein Quorum",MaterialTheme.colorScheme.error)
                    else -> Unit
                }
                IconButton({editing=true}) {Icon(Icons.Default.Settings,"Übersicht anpassen")}
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Count("Knoten","${nodes.count {it.str("status")=="online"}}/${nodes.size}") { inventory("node") }
                VerticalDivider(Modifier.height(32.dp))
                Count("Gäste aktiv","${guests.count {it.str("status")=="running"}}/${guests.size}") { inventory("guests") }
                VerticalDivider(Modifier.height(32.dp))
                Count("Tasks aktiv",if(d.tasksRestricted)"–" else d.tasks.count {!it.has("endtime")}.toString()) {d.runningOnly=true;d.page=3}
            }
            HealthSummary(d,outdated)
            d.health.wallTime?.let {Muted("${d.api!!.host.host} · Stand "+java.text.DateFormat.getTimeInstance().format(java.util.Date(it)))}
        }
    }
    @Composable fun Group(name:String,rows:List<JSONObject>) {
        if(rows.isNotEmpty()) Panel {
            Heading(name)
            Column {
                rows.forEachIndexed {i,r->
                    if(i!=0) HorizontalDivider(Modifier.padding(start=46.dp))
                    Resource(d,r)
                }
            }
        }
    }
    @Composable fun ClusterTools() {
        Panel {
            Heading("Cluster")
            ClusterAdmin(d)
            BackupPlans(d)
            Reports(d,listOf("Backup-Zeitpläne" to "/cluster/backup"))
        }
    }
    val order=d.modules.filterNot {it in d.hiddenModules}
    @Composable fun Module(title:String) {
        key(title) {
            when(title) {
                "Knoten" -> Group(title,nodes)
                "Favoriten" -> Group(title,favorites)
                "Auslastung" -> LoadPanel(d,nodes,guests)
                "Cluster" -> ClusterTools()
            }
        }
    }
    Sheet {
        Status()
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols=if(maxWidth>=670.dp)2 else 1
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                repeat(cols) {col-> Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    order.filterIndexed {i,_->i%cols==col}.forEach {Module(it)}
                }}
            }
        }
    }
}

internal fun inventoryRows(all:List<JSONObject>,type:String,query:String)=all.filter { r ->
    (type.isEmpty() || r.kind==type || (type=="guests" && r.guest)) && listOf(r.title(),r.node,r.str("tags"),r.str("status"),r.str("status").statusLabel(),r.typeLabel())
        .joinToString(" ").let {text->query.trim().split(" ").all {text.contains(it,true)}}
}

@Composable fun Inventory(d:Deck) {
    var space by remember {mutableStateOf(false)}
    if(space) { GuestSpace(d){space=false}; return }
    var create by remember { mutableStateOf(false) }
    if(create) CreateWizard(d) {create=false}
    val query=d.inventoryQuery
    val type=d.inventoryType
    val list=inventoryRows(d.resources,type,query)
    var batch by remember { mutableStateOf(false) }
    if(batch) BatchDialog(d,list){batch=false}
    fun filter(kind:String,term:String) {
        d.inventoryType=kind
        d.inventoryQuery=term
        d.inventoryPosition.requestScrollToItem(0)
    }
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max=840.dp).fillMaxSize(),state=d.inventoryPosition,contentPadding=PaddingValues(horizontal=12.dp,vertical=4.dp)) {
            item {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query,{filter(type,it)},Modifier.weight(1f),singleLine=true,
                        placeholder={Text("Name, ID, Tag …",style=MaterialTheme.typography.bodyMedium,maxLines=1)},
                        leadingIcon={Icon(Icons.Default.Search,"Inventar durchsuchen")},
                        trailingIcon=if(query.isEmpty())null else {{IconButton({filter(type,"")}) {Icon(Icons.Default.Close,"Suche löschen")}}},
                        shape=RoundedCornerShape(14.dp))
                    Button({create=true},Modifier.heightIn(min=48.dp),shape=RoundedCornerShape(14.dp),contentPadding=PaddingValues(horizontal=12.dp)) {
                        Icon(Icons.Default.Add,null,Modifier.size(18.dp))
                        Text("Erstellen")
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    listOf("" to "Alle","node" to "Nodes","qemu" to "VM","lxc" to "LXC","storage" to "Storage").forEach { (key,title) ->
                        val active=type==key
                        Box(Modifier.weight(if(key=="storage")1.26f else 1f).selectable(active,role=Role.Tab){filter(key,query)}
                            .heightIn(min=48.dp),contentAlignment=Alignment.Center) {
                            Text(title,Modifier.background(if(active)MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                RoundedCornerShape(11.dp)).padding(horizontal=6.dp,vertical=6.dp),fontSize=13.sp,lineHeight=16.sp,
                                color=if(active)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight=if(active) FontWeight.Bold else FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
                if(d.resources.any {it.guest}) Strip {
                    TextButton({space=true}) {Text("Speicherplatz · alle Gäste")}
                    if(list.any {it.guest}) TextButton({batch=true}) {Text("Sammelaktion")}
                }
                if(type=="guests") FilterChip(true,{filter("",query)},{Text("Nur Gäste")},trailingIcon={Icon(Icons.Default.Close,"Filter aufheben")})
                if(list.isEmpty()) Muted("Keine passenden Ressourcen")
            }
            itemsIndexed(list,key={_,r->r.str("id")}) { i,r ->
                if(i>0) HorizontalDivider(Modifier.padding(start=48.dp))
                Resource(d,r)
            }
        }
    }
}
