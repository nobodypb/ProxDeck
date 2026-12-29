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

private val keys = linkedMapOf("Esc" to "\u001b","Tab" to "\t","↑" to "\u001b[A","↓" to "\u001b[B",
    "←" to "\u001b[D","→" to "\u001b[C","↵" to "\r","⌫" to "\u007f","Home" to "\u001b[H",
    "End" to "\u001b[F","PgUp" to "\u001b[5~","PgDn" to "\u001b[6~","Del" to "\u001b[3~") +
    listOf("OP","OQ","OR","OS","[15~","[17~","[18~","[19~","[20~","[21~","[23~","[24~")
        .mapIndexed { i,k -> "F${i+1}" to "\u001b$k" }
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
        var hideIme by remember { mutableStateOf(false) }
        var green by remember { mutableStateOf(false) }
        val clipboard = d.app.getSystemService(ClipboardManager::class.java)
        Column(Modifier.fillMaxSize()) {
            Strip {
                TextButton(fullscreen) {Text("⛶")}
                d.shells.forEach { tab -> FilterChip(tab==s,{d.active=tab},{Text(tab.title)}) }
                TextButton({d.active=null}) {Text("+")}
                TextButton({d.close(s)}) {Text("Schließen")}
            }
            if (!s.ready) Strip {
                Text(s.state)
                TextButton({d.reconnect(s)}) { Text("Neu verbinden") }
            }
            Terminal(s.term,Modifier.weight(1f).fillMaxWidth(),initialFontSize=13.sp,
                keyboardEnabled=true,showSoftKeyboard=!hideIme,onTerminalTap={hideIme=false},
                foregroundColor=if(green) Color(0xFF82E6A2) else Color.White,
                onSelectionControllerAvailable={selection=it})
            if (tools) Strip {
                TextButton({hideIme=!hideIme}) {Text("Tastatur")}
                TextButton({green=!green}) {Text("Farbe")}
                TextButton({selection?.toggleSelection()}) {Text("Auswahl")}
                TextButton({selection?.copySelection()?.takeIf{it.isNotEmpty()}?.let {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Terminal",it))
                }}) {Text("Kopieren")}
                TextButton({paste=clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()}) {Text("Einfügen")}
                d.snippets.forEach { cmd -> OutlinedButton({paste=cmd}) {Text(cmd)} }
            }
            Strip {
                FilterChip(tools,{tools=!tools},{Text("···")})
                FilterChip(s.ctrl,{s.ctrl=!s.ctrl},{Text("Ctrl")})
                FilterChip(s.alt,{s.alt=!s.alt},{Text("Alt")})
                FilterChip(s.shift,{s.shift=!s.shift},{Text("⇧")})
                keys.forEach { (k,v) -> AssistChip({s.send(v.toByteArray())},{Text(k)}) }
            }
            Strip {
                d.symbols.map { it.toString() }.forEach {
                    AssistChip({s.send(it.toByteArray())},{Text(it)})
                }
            }
        }
        if (paste.isNotEmpty()) AlertDialog(onDismissRequest={paste=""},title={Text("In ${s.title} einfügen?")},
            text={Text(paste.take(500) + if(paste.length>500) " … (${paste.length} Zeichen)" else "")},
            confirmButton={TextButton({s.send(paste.toByteArray()); paste=""}) {Text("Einfügen")}},
            dismissButton={TextButton({paste=""}) {Text("Abbrechen")}})
    }
}
