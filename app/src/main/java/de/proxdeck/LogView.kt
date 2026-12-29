package de.proxdeck

import android.content.Intent
import android.net.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File

class NetworkEvents : ConnectivityManager.NetworkCallback() {
    private var last = ""
    override fun onAvailable(network: Network) {
        last=""
        Diagnostics.event("NETWORK available")
    }
    override fun onLost(network: Network) { Diagnostics.event("NETWORK lost") }
    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
        val transports = listOf(
            NetworkCapabilities.TRANSPORT_WIFI to "wifi",
            NetworkCapabilities.TRANSPORT_CELLULAR to "mobile",
            NetworkCapabilities.TRANSPORT_VPN to "vpn",
            NetworkCapabilities.TRANSPORT_ETHERNET to "ethernet"
        ).filter { caps.hasTransport(it.first) }.joinToString("+") { it.second }.ifBlank { "other" }
        val state = "$transports validated=${caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)}"
        if (state!=last) Diagnostics.event("NETWORK $state")
        last=state
    }
}

// Keep the document result registered even when the biometric lock covers the UI.
@Composable fun LogExport(d: Deck) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val snapshot = d.exportSnapshot
        d.exportSnapshot=null
        if(uri!=null && snapshot!=null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use {it.write(snapshot)}
                }
                d.message="Protokoll gespeichert."
            } catch (_: Exception) {d.message="Speichern fehlgeschlagen."}
        }
    }
    if (!d.logOpen || d.locked) return
    var report by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(revision) { report=Diagnostics.report() }
    AlertDialog(onDismissRequest={d.logOpen=false},title={Text("Verbindungsprotokoll")},text={
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Muted("Lokale Diagnose mit UTC-Zeiten, Netzwerktyp, Status und Dauer. Keine Zugangsdaten, Servernamen oder Shell-Inhalte. Nur du entscheidest über den Versand.")
            Row {
                TextButton({revision++}) {Text("Aktualisieren")}
                TextButton({deleting=true}) {Text("Löschen")}
            }
            val rows = remember(report) { report.lines().drop(1).reversed() }
            LazyColumn(Modifier.weight(1f,fill=false).fillMaxWidth()) {
                items(rows) { Text(it,Modifier.padding(vertical=3.dp),fontFamily=FontFamily.Monospace,fontSize=11.sp,lineHeight=15.sp) }
            }
        }
    },confirmButton={
        TextButton({
            val snapshot = report
            scope.launch {
                try {
                    val file=withContext(Dispatchers.IO) {
                        val dir=File(context.cacheDir,"reports").apply {mkdirs()}
                        File.createTempFile("ProxDeck-", ".txt",dir).apply {writeText(snapshot)}
                    }
                    val uri=FileProvider.getUriForFile(context,context.packageName+".reports",file)
                    val send=Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send,"Protokoll teilen"))
                } catch (_: Exception) {d.message="Teilen fehlgeschlagen. Bitte als Datei speichern."}
            }
        },enabled=report.isNotEmpty()) {Text("Teilen")}
    },dismissButton={
        Row {
            TextButton({d.logOpen=false}) {Text("Zurück")}
            TextButton({d.exportSnapshot=report; save.launch("ProxDeck-Diagnose.txt")},enabled=report.isNotEmpty()) {Text("Speichern")}
        }
    })
    if(deleting) AlertDialog(onDismissRequest={deleting=false},title={Text("Lokales Protokoll löschen?")},
        text={Text("Bereits versendete und extern gespeicherte Dateien bleiben erhalten.")},
        confirmButton={TextButton({
            scope.launch {
                val cleared=Diagnostics.clear()
                val filesGone=withContext(Dispatchers.IO) {
                    val dir=File(context.cacheDir,"reports")
                    !dir.exists() || dir.deleteRecursively()
                }
                if (!cleared || !filesGone) d.message="Löschen unvollständig."
                revision++
                deleting=false
            }
        }) {Text("Löschen")}},dismissButton={TextButton({deleting=false}) {Text("Abbrechen")}})
}
