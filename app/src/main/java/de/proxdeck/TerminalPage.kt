package de.proxdeck

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import org.connectbot.terminal.*

@Composable fun TerminalPage(d: Deck, fullscreen: () -> Unit) {
    val s = d.active
    if (s == null) {
        Sheet {
            Heading("Terminal öffnen")
            if (d.shells.isNotEmpty()) Strip {
                d.shells.forEach { tab -> OutlinedButton({d.active=tab}) {Text(tab.title)} }
            }
            Muted("Proxmox-Shell für Nodes und Container. Virtuelle Maschinen benötigen einen seriellen Port und eine konfigurierte Gastkonsole.")
            d.resources.filter { (it.kind=="node" || it.guest) && it.str("status") in listOf("online","running") }
                .forEach { r -> OutlinedButton({d.open(r)},Modifier.fillMaxWidth()) {Text(r.title())} }
        }
        return
    }
    key(s) {
        var selection by remember { mutableStateOf<SelectionController?>(null) }
        var paste by remember { mutableStateOf("") }
        var confirmClose by remember { mutableStateOf(false) }
        var trim by remember(paste) { mutableStateOf(true) }
        var tools by remember { mutableStateOf(false) }
        var showIme by remember { mutableStateOf(false) }
        val visible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        LaunchedEffect(s.ready) { showIme=s.ready }
        LaunchedEffect(visible) { if (!visible && showIme && s.ready) showIme=false }
        DisposableEffect(s) { onDispose { s.mods.reset() } }
        var green by remember { mutableStateOf(false) }
        val clipboard = d.app.getSystemService(ClipboardManager::class.java)
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(fullscreen,Modifier.width(48.dp).semantics { contentDescription="Vollbild umschalten" },contentPadding=PaddingValues(0.dp)) {Text("⛶")}
                Box(Modifier.weight(1f)) {
                    Strip {
                        d.shells.forEach { tab -> FilterChip(tab==s,{d.active=tab},{Text(tab.title)}) }
                        TextButton({d.active=null}) {Text("+")}
                    }
                }
                TextButton({tools=!tools},Modifier.width(48.dp).semantics { contentDescription="Werkzeuge" },contentPadding=PaddingValues(0.dp)) {Text("···")}
                TextButton({confirmClose=true},Modifier.width(48.dp).semantics { contentDescription="Sitzung schließen" },contentPadding=PaddingValues(0.dp)) {Text("×",fontSize=22.sp)}
            }
            if (!s.ready) Strip {
                Text(s.state)
                if(s.state!="Verbinde …") TextButton({d.reconnect(s)}) { Text("Neu verbinden") }
            }
            Terminal(s.term,Modifier.weight(1f).fillMaxWidth(),initialFontSize=d.shellSize.sp,
                backgroundColor=Color(0xFF073642),keyboardEnabled=s.ready,modifierManager=s.mods,showSoftKeyboard=showIme,
                onTerminalTap={ showIme=true; keyboard?.show() },
                foregroundColor=if(green) Color(0xFF82E6A2) else Color.White,
                onSelectionControllerAvailable={selection=it})
            if (tools) Strip {
                TextButton({green=!green}) {Text("Farbe")}
                TextButton({selection?.toggleSelection()}) {Text("Auswahl")}
                TextButton({selection?.copySelection()?.takeIf{it.isNotEmpty()}?.let {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Terminal",it))
                }}) {Text("Kopieren")}
                TextButton({paste=clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()}) {Text("Einfügen")}
                d.snippets.forEach { cmd -> OutlinedButton({paste=cmd}) {Text(cmd)} }
            }
            if(s.ready) KeyBar(s,orderedKeys(d.keyOrder,d.symbols),d.largeKeys) {
                showIme=!visible
                if(visible) keyboard?.hide() else keyboard?.show()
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
