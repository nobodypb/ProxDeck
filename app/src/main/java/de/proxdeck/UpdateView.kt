package de.proxdeck

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable internal fun UpdateHint(u:AppUpdates) {
    val release=u.release ?: return
    if(!u.showHint)return
    Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(start=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("ProxDeck ${release.version} verfügbar",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            TextButton({u.open=true}) {Text("Ansehen")}
            IconButton({u.dismissHint()}) {Icon(Icons.Default.Close,"Hinweis für diese Version ausblenden")}
        }
    }
}

@Composable internal fun UpdateDialog(u:AppUpdates) {
    if(!u.open)return
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val item=u.release
    var verifying by remember {mutableStateOf(false)}
    var allowed by remember {mutableStateOf(context.packageManager.canRequestPackageInstalls())}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed=context.packageManager.canRequestPackageInstalls()
        if(!allowed)u.error="Installation nicht erlaubt. Du kannst die Freigabe später erteilen."
    }
    fun install() {
        u.error=""
        verifying=true
        scope.launch {
            try {
                val file=u.installerFile(item ?: return@launch) ?: return@launch
                if(item!=u.release || !u.open)return@launch
                val uri=FileProvider.getUriForFile(context,context.packageName+".reports",file)
                context.startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri,"application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch(e:kotlinx.coroutines.CancellationException) {throw e}
            catch(e:Exception) {
                allowed=context.packageManager.canRequestPackageInstalls()
                u.error="Android konnte die Installation nicht öffnen. Prüfe die Installationsfreigabe."
            } finally {verifying=false}
        }
    }
    AlertDialog(onDismissRequest={u.open=false},title={Text("App-Updates")},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Muted("Installiert · ProxDeck ${BuildConfig.VERSION_NAME}")
            if(item!=null) {
                Heading("Version ${item.version} verfügbar")
                Muted("${item.abi} · ${sizeText(item.bytes.toDouble())} · GitHub")
                if(BuildConfig.DEBUG) {
                    Muted("Release-APKs können eine Debug-App nicht aktualisieren.")
                } else if(u.downloading) {
                    LinearProgressIndicator(progress={u.progress},modifier=Modifier.fillMaxWidth())
                    TextButton(u::cancel) {Text("Download abbrechen · ${(u.progress*100).toInt()} %")}
                } else if(u.ready) {
                    Muted(if(allowed)"Android fragt vor der Installation nach. Sichere offene Arbeiten und Shell-Sitzungen."
                        else "Erlaube ProxDeck in Android „Unbekannte Apps installieren“. Kehre dann hierher zurück.")
                    Button({
                        if(context.packageManager.canRequestPackageInstalls()) install()
                        else try {
                            u.error=""
                            permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}")))
                        } catch(e:Exception) {u.error="Öffne in Android die Einstellungen für „Unbekannte Apps installieren“."}
                    },Modifier.fillMaxWidth(),enabled=!verifying && !u.checking) {
                        Text(if(verifying)"APK wird geprüft …" else if(allowed)"Installieren" else "Installation erlauben")
                    }
                } else {
                    Button(u::download,Modifier.fillMaxWidth(),enabled=!u.checking) {Text("APK herunterladen")}
                }
                TextButton({
                    try {context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(item.page)))}
                    catch(e:Exception) {u.error="Kein Browser verfügbar."}
                }) {Text("Änderungen auf GitHub ↗")}
            } else if(!u.checking && u.error.isBlank()) {
                Text(if(u.checked==0L)"Noch nicht geprüft" else "ProxDeck ist aktuell.")
            }
            if(u.error.isNotBlank())Text(u.error,color=MaterialTheme.colorScheme.error)
            if(u.checking)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(u.checked>0)Muted("Zuletzt geprüft · "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(u.checked)))
            HorizontalDivider()
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Automatisch prüfen",Modifier.weight(1f))
                Switch(u.automatic,{u.enable(it)},enabled=!verifying)
            }
            Muted("Beim Öffnen einmal täglich auf GitHub nach stabilen Versionen suchen. Downloads starten nur auf Wunsch.")
        }
    },confirmButton={TextButton({u.open=false}){Text("Schließen")}},
        dismissButton={TextButton({u.check(manual=true)},enabled=!u.checking && !u.downloading && !verifying){Text("Jetzt prüfen")}})
}
