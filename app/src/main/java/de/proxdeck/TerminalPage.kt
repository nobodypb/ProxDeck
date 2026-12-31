package de.proxdeck

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.PopupProperties
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.input.key.*
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.*
import org.connectbot.terminal.*

@Composable fun TerminalPage(d: Deck, s: Shell, full:Boolean, choose: () -> Unit, fullscreen: () -> Unit) {
    key(s) {
        var selection by remember { mutableStateOf<SelectionController?>(null) }
        var paste by remember { mutableStateOf("") }
        LaunchedEffect(s) { if(s.suggestion.isNotBlank()) {paste=s.suggestion;s.suggestion=""} }
        var confirmClose by remember { mutableStateOf(false) }
        var trim by remember(paste) { mutableStateOf(true) }
        var font by remember { mutableStateOf(false) }
        var tabs by remember { mutableStateOf(false) }
        var tools by remember { mutableStateOf(false) }
        var showIme by remember { mutableStateOf(false) }
        val visible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        LaunchedEffect(s.ready) { showIme=s.ready }
        LaunchedEffect(visible) { if (!visible && showIme && s.ready) showIme=false }
        DisposableEffect(s) { onDispose { s.mods.reset() } }
        var green by remember { mutableStateOf(false) }
        val paper=Color(0xFF073642)
        val ink=if(green) Color(0xFF82E6A2) else Color.White
        // The native emulator draws cell backgrounds over the Compose canvas.
        LaunchedEffect(s,ink) { s.term.setDefaultColors(ink.toArgb(),paper.toArgb()) }
        val clipboard = d.app.getSystemService(ClipboardManager::class.java)
        fun minimize() {
            showIme=false
            keyboard?.hide()
            d.shellOrigin=null
            d.active=null
        }
        @Composable fun backButton() {
            IconButton(::minimize) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack,"Zur Sitzungsliste",tint=Color(0xFFE0F3F4))
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(paper).onPreviewKeyEvent {event->
            if(event.key!=Key.Back) return@onPreviewKeyEvent false
            if(event.type==KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) minimize()
            true
        }) {
            val short=maxHeight<260.dp
            val hideBar=full || (short && s.ready)
            val h=keyHeight(maxHeight.value,d.largeKeys)
            val controls=Color(0xFFE0F3F4)
            Column(Modifier.fillMaxSize()) {
                if(!hideBar) Row(Modifier.fillMaxWidth().background(Color(0xFF0D2935)),
                    verticalAlignment=Alignment.CenterVertically) {
                    backButton()
                    ExpandTerminal(false,fullscreen)
                    Box(Modifier.weight(1f)) {
                        TextButton({tabs=true},contentPadding=PaddingValues(horizontal=4.dp),modifier=Modifier.fillMaxWidth()) {
                            Text(s.title,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,color=controls)
                            Icon(Icons.Default.ArrowDropDown,"Sitzungen",tint=controls)
                        }
                        DropdownMenu(tabs,{tabs=false}) {
                            d.shells.forEach { tab ->
                                DropdownMenuItem(text={Text(tab.destination)},trailingIcon={
                                    if(tab==s) Icon(Icons.Default.Check,"Aktiv")
                                },onClick={tabs=false;d.active=tab})
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text={Text("Neue Sitzung")},onClick={tabs=false;choose()})
                        }
                    }
                    IconButton(choose) {Icon(Icons.Default.Add,"Neue Sitzung",tint=controls)}
                    Box {
                        IconButton({font=true},Modifier.semantics {contentDescription="Schriftgröße, ${d.shellSize} sp"}) {
                            Text("Aa",color=controls,fontSize=17.sp)
                        }
                        DropdownMenu(font,{font=false},properties=PopupProperties(focusable=false)) {
                            Column(Modifier.width(290.dp).padding(horizontal=14.dp)) {
                                FontSetting(d)
                                TextButton({font=false},Modifier.align(Alignment.End)) { Text("Fertig") }
                            }
                        }
                    }
                    Box {
                        IconButton({tools=true}) {Icon(Icons.Default.MoreVert,"Werkzeuge",tint=controls)}
                        DropdownMenu(tools,{tools=false}) {
                            @Composable fun item(title:String,act:()->Unit) {
                                DropdownMenuItem(text={Text(title,maxLines=2,overflow=TextOverflow.Ellipsis)},onClick={tools=false;act()})
                            }
                            item("Sitzung minimieren",::minimize)
                            item("Auswahl umschalten") {selection?.toggleSelection()}
                            item("Kopieren") {
                                selection?.copySelection()?.takeIf{it.isNotEmpty()}?.let {
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Terminal",it))
                                }
                            }
                            item("Einfügen") {paste=clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()}
                            item(if(green)"Weiße Schrift" else "Grüne Schrift") {green=!green}
                            if(d.warning.isNotBlank()) item("Verbindungsstatus") {d.message=d.warning}
                            item("Sitzung schließen") {confirmClose=true}
                            if(s.target.kind=="node") item("Temperaturen · sensors") {paste="sensors"}
                            if(d.snippets.isNotEmpty()) {
                                HorizontalDivider()
                                Text("Befehlsbausteine",Modifier.padding(16.dp),style=MaterialTheme.typography.labelMedium)
                                d.snippets.forEach {cmd -> item(cmd) {paste=cmd}}
                            }
                        }
                    }
                }
                if (!s.ready) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(start=12.dp,end=if(full)48.dp else 0.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(s.state,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,maxLines=3,overflow=TextOverflow.Ellipsis)
                    if(s.state!="Verbinde …") TextButton({d.reconnect(s)}) { Text("Neu verbinden") }
                }
                Terminal(s.term,Modifier.weight(1f).fillMaxWidth(),initialFontSize=d.shellSize.sp,
                    backgroundColor=paper,keyboardEnabled=s.ready,modifierManager=s.mods,showSoftKeyboard=showIme,
                    onTerminalTap={ showIme=true; keyboard?.show() },
                    foregroundColor=ink,
                    onSelectionControllerAvailable={selection=it})
                if(s.ready) KeyBar(s,orderedKeys(d.keyOrder,d.symbols),d.largeKeys,h.dp) {
                    showIme=!visible
                    if(visible) keyboard?.hide() else keyboard?.show()
                }
            }
            if(hideBar) Row(Modifier.align(Alignment.TopEnd).background(paper.copy(alpha=.78f))) {
                backButton()
                ExpandTerminal(true) {
                    if(full) fullscreen()
                    if(short && visible) { showIme=false;keyboard?.hide() }
                }
            }
        }
        if (confirmClose) AlertDialog(onDismissRequest={confirmClose=false},
            title={Text("Sitzung schließen?")},text={Text(s.destination)},
            confirmButton={TextButton({confirmClose=false;d.close(s)}) {Text("Schließen")}},
            dismissButton={TextButton({confirmClose=false}) {Text("Abbrechen")}})
        if (paste.isNotEmpty()) {
            val payload=pastePayload(paste,trim)
            AlertDialog(onDismissRequest={paste=""},title={Text("In ${s.destination} einfügen?")},
                text={
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if(paste.endsWith('\n') || paste.endsWith('\r')) Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(trim,{ trim=it })
                            Text("Abschließende Zeilenumbrüche entfernen")
                        }
                        if(payload.any { it=='\n' || it=='\r' || it=='\u001b' })
                            Text("Steuerzeichen und Zeilenumbrüche können Befehle ausführen.",color=MaterialTheme.colorScheme.error)
                        Muted("${payload.length} Zeichen · ↵ LF oder CR markiert einen Zeilenumbruch")
                        Text(pastePreview(payload),fontFamily=FontFamily.Monospace)
                    }
                },
                confirmButton={TextButton({s.mods.clearTransients(); s.send(payload.toByteArray()); paste=""},enabled=payload.isNotEmpty() && s.ready) {Text("Einfügen")}},
                dismissButton={TextButton({paste=""}) {Text("Abbrechen")}})
        }
    }
}

internal fun pastePayload(text:String,trim:Boolean)=if(trim) text.trimEnd('\r','\n') else text
internal fun pastePreview(text:String)=buildString {
    for(c in text) when(c) {
        '\n' -> append("↵ LF\n")
        '\r' -> append("↵ CR")
        '\t' -> append("⇥")
        else -> if(c.isISOControl()) append("⟦U+${c.code.toString(16).padStart(4,'0')}⟧") else append(c)
    }
}

@Composable private fun ExpandTerminal(exit:Boolean,toggle:()->Unit) {
    IconButton(toggle,Modifier.semantics {contentDescription=if(exit) "Werkzeugleiste einblenden" else "Vollbild"}) {
        androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
            val l=size.width*.32f
            val tint=Color(0xFFCBEBED).copy(alpha=if(exit).72f else 1f)
            for(x in listOf(0f,size.width)) for(y in listOf(0f,size.height)) {
                val dx=if(x==0f)l else -l
                val dy=if(y==0f)l else -l
                val start=if(exit) androidx.compose.ui.geometry.Offset(x+dx,y+dy) else androidx.compose.ui.geometry.Offset(x,y)
                drawLine(tint,start,androidx.compose.ui.geometry.Offset(x+dx,y),2.dp.toPx())
                drawLine(tint,start,androidx.compose.ui.geometry.Offset(x,y+dy),2.dp.toPx())
            }
        }
    }
}

internal fun keyHeight(available:Float,large:Boolean):Int {
    val rows=if(large) 4 else 3 // Includes the extra FN row.
    val toolbar = if (available < 260f) 0f else 48f
    return ((available-toolbar-64f)/rows).toInt().coerceIn(28,48)
}
