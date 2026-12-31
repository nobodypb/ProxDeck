package de.proxdeck

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

internal fun JSONObject.shellName() = if (guest) str("name").ifBlank { "${typeLabel()} ${str("vmid")}" } else node

private fun JSONObject.shellDetail() = when (kind) {
    "node" -> "Proxmox-Knoten"
    "lxc" -> "LXC ${str("vmid")} · $node"
    else -> "VM ${str("vmid")} · $node · Seriell"
}

internal data class ShellFilter(val query:String="", val type:String="", val favoritesOnly:Boolean=false) {
    private val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    fun matches(r:JSONObject, favorite:Boolean):Boolean {
        if (favoritesOnly && !favorite || type.isNotEmpty() && type!=r.kind) return false
        if (words.isEmpty()) return true
        val text = listOf(r.shellName(),r.node,r.shellDetail(),r.kind,r.str("tags")).joinToString(" ")
        return words.all { text.contains(it,ignoreCase=true) }
    }
}

internal fun shellTargets(resources:List<JSONObject>, filter:ShellFilter, favorite:(JSONObject)->Boolean):List<JSONObject> {
    val kinds=listOf("node","lxc","qemu")
    return resources.asSequence().filter { r ->
        when(r.kind) {
            "node" -> r.str("status")=="online"
            "lxc","qemu" -> r.str("status")=="running"
            else -> false
        }
    }.filter { filter.matches(it,favorite(it)) }
        .sortedWith(compareByDescending<JSONObject> { favorite(it) }
            .thenBy { kinds.indexOf(it.kind) }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.shellName() }
            .thenBy { it.optInt("vmid") })
        .toList()
}

@Composable internal fun ShellPicker(d:Deck, resume:(Shell)->Unit) {
    var filter by remember { mutableStateOf(ShellFilter()) }
    var help by remember { mutableStateOf(false) }
    val scroll=rememberLazyListState()
    val focus=LocalFocusManager.current
    val favorites=d.favorites
    fun favorite(r:JSONObject)=d.favoriteKey(r) in favorites
    val targets=remember(d.resources,filter,favorites) { shellTargets(d.resources,filter,::favorite) }
    val sessions=d.shells.filter { filter.matches(it.target,favorite(it.target)) }
    fun setFilter(value:ShellFilter) {
        filter=value
        scroll.requestScrollToItem(0)
    }
    val colors=MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        // Leave enough height for results when the landscape keyboard is open.
        val compact=maxHeight<250.dp
        Column(Modifier.widthIn(max=760.dp).fillMaxSize().padding(horizontal=12.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(filter.query,{setFilter(filter.copy(query=it))},Modifier.weight(1f),
                    singleLine=true,shape=RoundedCornerShape(14.dp),
                    placeholder={Text("Name, ID, Knoten, Tag",style=MaterialTheme.typography.bodyMedium,maxLines=1,
                        overflow=TextOverflow.Ellipsis)},
                    leadingIcon={Icon(Icons.Default.Search,"Shell-Ziele suchen",Modifier.size(21.dp))},
                    trailingIcon=if(filter.query.isEmpty()) null else {{
                        IconButton({setFilter(filter.copy(query=""))}) {Icon(Icons.Default.Close,"Suche löschen")}
                    }},
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search,autoCorrectEnabled=false),
                    keyboardActions=KeyboardActions(onSearch={focus.clearFocus()}))
                val selected=filter.favoritesOnly
                IconToggleButton(selected,{setFilter(filter.copy(favoritesOnly=it))},
                    Modifier.size(50.dp).background(if(selected) colors.primaryContainer else colors.surfaceContainer,
                        RoundedCornerShape(14.dp)).semantics {contentDescription="Nur Favoriten"}) {
                    Icon(Icons.Default.Star,null,tint=if(selected)colors.primary else colors.onSurfaceVariant)
                }
            }
            @Composable fun filters() = ShellTypes(filter.type) { setFilter(filter.copy(type=it)) }
            if(!compact) filters()
            LazyColumn(Modifier.fillMaxSize(),state=scroll,contentPadding=PaddingValues(bottom=16.dp)) {
                if(compact) item { filters() }
                if(sessions.isNotEmpty()) {
                    item { SectionTitle("Sitzungen",sessions.size) }
                    itemsIndexed(sessions) { i,s ->
                        val sameHost=sessions.count {it.target.str("id")==s.target.str("id")}>1
                        val label=if(sameHost) "${s.target.shellName()} · #${d.shells.indexOf(s)+1}" else s.target.shellName()
                        TargetRow(i,sessions.size,label,s.target.shellDetail(),{resume(s)},"Sitzung anzeigen",
                            icon={
                                Box(Modifier.size(34.dp).background(colors.secondaryContainer,RoundedCornerShape(10.dp)),
                                    contentAlignment=Alignment.Center) { TerminalGlyph(colors.secondary) }
                            }) {
                            when {
                                s.ready -> StatusLabel("Verbunden")
                                s.state=="Verbinde …" -> StatusLabel("Verbindet",colors.primary)
                                else -> StatusLabel("Getrennt",colors.error)
                            }
                            Spacer(Modifier.width(10.dp))
                        }
                    }
                }
                if(targets.isNotEmpty()) {
                    item { SectionTitle("Neue Sitzung",targets.size) {help=true} }
                    itemsIndexed(targets,key={_,r->r.str("id")}) { i,r ->
                        TargetRow(i,targets.size,r.shellName(),r.shellDetail(),{d.open(r)},
                            if(r.kind=="qemu")"Serielle Konsole öffnen" else "Shell öffnen",
                            icon={ResourceIcon(r)}) { FavoriteButton(d,r) }
                    }
                } else if(sessions.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(top=20.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        TerminalGlyph(colors.onSurfaceVariant)
                        if(filter!=ShellFilter()) {
                            Heading("Keine passenden Ziele")
                            TextButton({setFilter(ShellFilter());focus.clearFocus()}) { Text("Filter zurücksetzen") }
                        } else {
                            Heading("Keine verfügbaren Ziele")
                            Muted("Hier erscheinen erreichbare Knoten und laufende Gäste.")
                        }
                    }
                }
            }
        }
    }
    if(help) AlertDialog(onDismissRequest={help=false},title={Text("Neue Sitzung")},text={
        Text("Tippe auf einen Knoten oder laufenden Container, um die Shell zu öffnen. Für VMs brauchst du einen seriellen Port und eine eingerichtete serielle Gastkonsole. Die grafische Konsole findest du im Inventar bei der VM.")
    },confirmButton={TextButton({help=false}) {Text("Schließen")}})
}

@Composable private fun ShellTypes(selected:String, onSelect:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top=4.dp).selectableGroup()
        .background(colors.surfaceContainer,RoundedCornerShape(14.dp))) {
        listOf("" to "Alle","node" to "Knoten","lxc" to "LXC","qemu" to "VM").forEach { (key,title) ->
            val active=key==selected
            Box(Modifier.weight(1f).selectable(active,role=Role.Tab) {onSelect(key)}
                .padding(4.dp).heightIn(min=40.dp)
                .then(if(active)Modifier.background(colors.primaryContainer,RoundedCornerShape(11.dp)) else Modifier),
                contentAlignment=Alignment.Center) {
                Text(title,color=if(active)colors.primary else colors.onSurfaceVariant,
                    style=MaterialTheme.typography.labelLarge,fontWeight=if(active)FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable private fun SectionTitle(title:String,count:Int,info:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.semantics {heading()},style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Muted(count.toString())
        if(info!=null) {
            Spacer(Modifier.weight(1f))
            IconButton(info) {
                Icon(Icons.Default.Info,"Hinweise zu Shell und serieller Konsole",Modifier.size(19.dp),
                    tint=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable private fun TargetRow(index:Int,count:Int,title:String,detail:String,open:()->Unit,
                                  action:String,icon:@Composable ()->Unit,extra:@Composable ()->Unit) {
    val top=if(index==0) 16.dp else 0.dp
    val bottom=if(index==count-1) 16.dp else 0.dp
    Surface(color=MaterialTheme.colorScheme.surfaceContainer,shape=RoundedCornerShape(top,top,bottom,bottom)) {
        Column {
            if(index!=0) HorizontalDivider(Modifier.padding(start=56.dp,end=12.dp))
            Row(Modifier.fillMaxWidth().clickable(onClickLabel=action,onClick=open)
                .heightIn(min=56.dp).padding(start=12.dp),verticalAlignment=Alignment.CenterVertically) {
                icon()
                Column(Modifier.weight(1f).padding(horizontal=10.dp,vertical=5.dp)) {
                    Text(title,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines=2,overflow=TextOverflow.Ellipsis)
                }
                extra()
            }
        }
    }
}
