package de.proxdeck

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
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
                TextButton(fullscreen,Modifier.width(44.dp),contentPadding=PaddingValues(0.dp)) {Text("⛶")}
                Box(Modifier.weight(1f)) {
                    Strip {
                        d.shells.forEach { tab -> FilterChip(tab==s,{d.active=tab},{Text(tab.title)}) }
                        TextButton({d.active=null}) {Text("+")}
                    }
                }
                TextButton({tools=!tools},Modifier.width(44.dp),contentPadding=PaddingValues(0.dp)) {Text("···")}
                TextButton({d.close(s)},Modifier.width(44.dp),contentPadding=PaddingValues(0.dp)) {Text("×",fontSize=22.sp)}
            }
            if (!s.ready) Strip {
                Text(s.state)
                TextButton({d.reconnect(s)}) { Text("Neu verbinden") }
            }
            Terminal(s.term,Modifier.weight(1f).fillMaxWidth(),initialFontSize=13.sp,
                backgroundColor=Color(0xFF073642),keyboardEnabled=true,modifierManager=s.mods,showSoftKeyboard=showIme,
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
            if(s.ready) KeyBar(s,orderedKeys(d.keyOrder,d.symbols)) {
                showIme=!visible
                if(visible) keyboard?.hide() else keyboard?.show()
            }
        }
        if (paste.isNotEmpty()) AlertDialog(onDismissRequest={paste=""},title={Text("In ${s.title} einfügen?")},
            text={Text(paste.take(500) + if(paste.length>500) " … (${paste.length} Zeichen)" else "")},
            confirmButton={TextButton({s.mods.clearTransients(); s.send(paste.toByteArray()); paste=""}) {Text("Einfügen")}},
            dismissButton={TextButton({paste=""}) {Text("Abbrechen")}})
    }
}
