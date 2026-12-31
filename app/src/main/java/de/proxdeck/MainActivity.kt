package de.proxdeck

import android.hardware.biometrics.BiometricPrompt
import android.os.*
import android.view.WindowManager
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import org.json.JSONObject

class MainActivity: ComponentActivity() {
    private val deck by viewModels<Deck>()
    override fun onStart() {
        super.onStart()
        Diagnostics.event("APP foreground")
        deck.updates.check()
    }
    override fun onStop() {
        Diagnostics.event("APP background")
        super.onStop()
        if (deck.lock && !isChangingConfigurations) deck.locked = true
    }
    private fun unlock() {
        BiometricPrompt.Builder(this).setTitle("ProxDeck entsperren").setDeviceCredentialAllowed(true)
            .build().authenticate(CancellationSignal(),mainExecutor,object: BiometricPrompt.AuthenticationCallback(){
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    deck.locked = false
                }
            })
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val scheme = deckColors(deck.theme)
            MaterialTheme(colorScheme=scheme) {
                Surface(Modifier.fillMaxSize(),color=scheme.background) {
                    Box(Modifier.safeDrawingPadding().imePadding()) {
                        when {
                            !deck.initialized -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                            deck.locked -> Button(::unlock,Modifier.align(Alignment.Center)) { Text("Entsperren") }
                            deck.backupOpen -> BackupServer(deck)
                            deck.api == null -> Login(deck)
                            else -> ApplicationView(deck)
                        }
                        LogExport(deck)
                        if(deck.initialized && !deck.locked)UpdateDialog(deck.updates)
                        if (deck.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (deck.message.isNotBlank() && !deck.locked) AlertDialog(
                            onDismissRequest={deck.message=""},text={Text(deck.message)},
                            confirmButton={TextButton({deck.message=""}) {Text("OK")}})
                    }
                }
            }
        }
    }
}

@Composable fun Panel(content: @Composable ColumnScope.()->Unit) {
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal=14.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
    }
}
@Composable fun Sheet(content: @Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max=840.dp).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}
@Composable fun Heading(text: String) = Text(text,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
@Composable fun Muted(text: String) = Text(text,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
@Composable fun Field(label: String, value: String, secret: Boolean=false, update: (String)->Unit) =
    if(secret) SecretField(label,value,false,update=update) else OutlinedTextField(value,update,Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,
        shape=RoundedCornerShape(14.dp))
@Composable fun Strip(content: @Composable RowScope.()->Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)

@Composable private fun Login(d: Deck) {
    var address by remember { mutableStateOf(d.profiles.firstOrNull()?.address.orEmpty()) }
    var user by remember { mutableStateOf(d.profiles.firstOrNull()?.user ?: "root@pam") }
    var password by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var method by remember(address,user) {mutableStateOf("totp")}
    var reset by remember { mutableStateOf(false) }
    val profile = Profile(address.trim(),user.trim())
    val pin = d.pin(address)
    d.review?.let { cert ->
        val changed = cert.previous != null
        AlertDialog(onDismissRequest={d.review=null},
            title={Text(if(changed) "Zertifikat geändert" else "Serverzertifikat prüfen")},
            text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(cert.server.toString(),fontWeight=FontWeight.Bold)
                    if(changed) Text("Verbindung blockiert. Prüfe den Wechsel unabhängig, bevor du den gespeicherten Fingerabdruck löschst.",color=MaterialTheme.colorScheme.error)
                    else Text("Vergleiche den SHA-256-Fingerabdruck über einen unabhängigen, vertrauenswürdigen Weg mit dem Zertifikat des Nodes.")
                    Fingerprint(cert.leaf.sha256())
                    Muted(cert.leaf.subjectX500Principal.name)
                    Muted("Gültig bis " + java.text.DateFormat.getDateInstance().format(cert.leaf.notAfter))
                    if(changed) {
                        Text("Bisher gespeichert")
                        Fingerprint(cert.previous)
                    }
                    Muted("Bei diesem Versuch wurden noch keine Anmeldedaten gesendet.")
                }
            },
            confirmButton={
                if (!changed) TextButton({
                    if(d.checkingRealms) d.discover(address,cert) else d.login(profile,password,otp.trim(),cert,method)
                },enabled=!d.busy && (d.checkingRealms || password.isNotEmpty()) && runCatching {origin(address)==cert.server}.getOrDefault(false)) {
                    Text(if(d.checkingRealms)"Geprüft und Realms laden" else "Geprüft und verbinden")
                }
            },
            dismissButton={TextButton({d.review=null}) {Text("Abbrechen")}})
    }
    if(reset && pin!=null) AlertDialog(onDismissRequest={reset=false},title={Text("Vertrauen zurücksetzen?")},
        text={Column { Text("Alle Profile für ${origin(address)} müssen dem Zertifikat erneut vertrauen.")
            Fingerprint(pin) }},
        confirmButton={TextButton({d.forget(address); reset=false; password=""; otp=""}) {Text("Vergessen")}},
        dismissButton={TextButton({reset=false}) {Text("Abbrechen")}})
    Sheet {
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo),null,Modifier.size(48.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("ProxDeck",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                Muted("Proxmox Virtual Environment")
            }
            TextButton({d.updates.open=true}) {Text("Updates")}
        }
        UpdateHint(d.updates)
        if (d.profiles.isNotEmpty()) Strip {
            d.profiles.forEach { p ->
                FilterChip(address == p.address && user == p.user,{
                    address=p.address; user=p.user; password=""; otp=""
                },{Text(p.address+" · "+p.user)})
            }
        }
        Panel {
            Heading("Anmeldung")
            Field("Hostname oder IP · Port 8006",address) { address=it; password=""; otp="" }
            Field("Benutzer@Realm oder user@realm!token",user) { user=it; password=""; otp="" }
            val discovered=d.realms?.takeIf {it.first==runCatching {origin(address).toString()}.getOrNull()}?.second
            if('!' !in user) Strip {
                val choices=discovered?.filter {it.kind!="openid"}?.map {it.str("realm")} ?: listOf("pam","pve")
                choices.forEach {realm->
                    FilterChip(user.substringAfterLast('@',"")==realm,{
                        user=user.substringBeforeLast('@')+"@"+realm; password="";otp=""
                    },{Text(realm)})
                }
                TextButton({d.discover(address)},enabled=!d.busy && address.isNotBlank()) {Text("Realms laden")}
            }
            if(discovered?.any {it.kind=="openid"}==true) Muted("OpenID erfordert eine Anmeldung im Browser.")
            if('!' in user) Muted("API-Token · Web-UI und noVNC benötigen Passwortlogin.")
            Field(if('!' in user)"Token-Geheimnis" else "Passwort",password,true) { password=it }
            if('!' !in user) Choices(method,mapOf("totp" to "TOTP","recovery" to "Recovery","yubico" to "Yubico OTP")) {method=it;otp=""}
            if('!' !in user) SecretField(when(method){"recovery"->"Wiederherstellungscode";"yubico"->"Yubico OTP";else->"TOTP · optional"},
                otp,method=="totp") { otp=it }
            Button({ d.login(profile,password,otp.trim(),method=method) },
                Modifier.fillMaxWidth().height(52.dp),enabled=!d.busy && address.isNotBlank() &&
                    '@' in user && password.isNotEmpty()) { Text("Anmelden") }
        }
        Offline(d,profile)
        if (pin == null) Muted("Beim ersten Verbinden bestätigst du das Serverzertifikat direkt hier. Verwende den Hostnamen oder die IP aus dem Zertifikat.")
        else Panel {
            Text("Gespeicherter SHA-256-Fingerabdruck")
            Fingerprint(pin)
            TextButton({reset=true},enabled=!d.busy) { Text("Zertifikat vergessen") }
        }
        Muted("Passwort und Einmalcodes werden nicht gespeichert.")
        OutlinedButton({password="";otp="";d.review=null;d.backupOpen=true},Modifier.fillMaxWidth(),enabled=!d.busy) { Text("Proxmox Backup Server") }
        OutlinedButton({d.logOpen=true}) { Text("Verbindungsprotokoll") }
    }
}

@Composable fun ApplicationView(d: Deck) {
    val web = d.web
    if (web != null) {
        Browser(d,web)
        return
    }
    d.limitPage?.let { ThresholdScreen(d,it); return }
    val health=d.health
    var stale by remember(health.sampled) { mutableStateOf(health.stale(SystemClock.elapsedRealtime())) }
    LaunchedEffect(health.sampled) {
        val sample=health.sampled ?: return@LaunchedEffect
        while(!stale) {
            kotlinx.coroutines.delay(1000)
            stale=health.stale(SystemClock.elapsedRealtime())
        }
    }
    val outdated=stale || d.warning.isNotBlank()
    if(d.healthOpen) {
        BackHandler {d.healthOpen=false}
        HealthPage(d,outdated)
        return
    }
    val r = d.selected
    val active=d.active
    var choosing by remember(d.page,active) { mutableStateOf(false) }
    val inShell = d.page == 2 && active != null && !choosing
    val typing = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
    var full by remember(inShell) { mutableStateOf(false) }
    BackHandler(r != null || d.page != 0) {
        when {
            inShell -> { d.active=null; d.shellOrigin=null }
            r != null -> d.selected=null
            choosing -> choosing=false
            d.page==2 && d.shellOrigin!=null -> {
                val (page,guest)=checkNotNull(d.shellOrigin)
                d.shellOrigin=null
                d.page=page
                d.selected=d.resources.firstOrNull { it.str("id")==guest.str("id") }
            }
            else -> d.page=0
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!typing && !inShell) TopBar(d,r,outdated)
        if (!typing && d.page==0 && r==null)UpdateHint(d.updates)
        if (d.notice.isNotBlank() && !typing && !full) {
            val current=d.notice
            val path=d.noticePath
            if (path==null || current.endsWith("· abgeschlossen")) LaunchedEffect(current,path) {
                kotlinx.coroutines.delay(5000)
                if (d.notice==current && d.noticePath==path) d.notice=""
            }
            Surface(color=MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.fillMaxWidth().padding(start=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(current,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,maxLines=3,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if(path!=null) TextButton({
                        d.selected=null
                        d.page=3
                        d.showTask=path
                        d.notice=""
                    }) { Text("Protokoll") }
                    IconButton({ d.notice="" }) { Icon(Icons.Default.Close,"Meldung schließen") }
                }
            }
        }
        if (outdated && !inShell) WarningLine(d.warning.ifBlank {"Daten veraltet · Letzte Abfrage vor mindestens 30 Sekunden"})
        Box(Modifier.weight(1f)) {
            if (r != null) Row {
                if(d.page==1 && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp>=800)
                    Box(Modifier.weight(.43f)){Inventory(d)}
                Box(Modifier.weight(.57f)) {key(r.str("id")){Detail(d,d.resources.firstOrNull{it.str("id")==r.str("id")} ?: r)}}
            }
            else when (d.page) {
                0 -> Dashboard(d,outdated)
                1 -> Inventory(d)
                2 -> if(active==null || choosing) ShellPicker(d) { session ->
                    d.active=session
                    choosing=false
                } else TerminalPage(d,active,full,{choosing=true}) { full = !full }
                3 -> Tasks(d)
                4 -> More(d)
            }
        }
        if (!typing && !full) BottomTabs(d.page) {
            if(it==2 && inShell) choosing=true
            else {
                d.page=it
                d.selected=null
                d.shellOrigin=null
            }
        }
    }
}

fun JSONObject.title() = when {
    guest -> str("vmid") + " · " + str("name")
    kind=="storage" -> str("storage") + " · " + node
    else -> node
}
@Composable fun More(d: Deck) = Sheet {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
        Heading("Einstellungen")
        Muted("ProxDeck ${BuildConfig.VERSION_NAME}")
    }
    Panel {
        OptionRow("App-Updates",d.updates.release?.let {"Version ${it.version} verfügbar"}
            ?: if(d.updates.automatic)"Tägliche Prüfung über GitHub" else "Manuell prüfen") {d.updates.open=true}
        HorizontalDivider()
        ThresholdLink(d)
    }
    ConnectionSettings(d)
    WatchSettings(d)
    Panel {
        Heading("Terminal")
        FontSetting(d)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Größere Tasten · drei Reihen",Modifier.weight(1f))
            Switch(d.largeKeys,{d.largeKeys=it;d.save()})
        }
    }
    Panel {
        Text(d.api!!.user + " · " + d.api!!.host.host)
        TextButton({d.logOpen=true}) {Text("Verbindungsprotokoll")}
        OutlinedButton({d.logout()}) {Text("Abmelden / Server wechseln")}
    }
    AccessPanel(d)
    Panel {
        Heading("Darstellung")
        Strip {
            listOf("Hell","Dunkel","AMOLED").forEach { name ->
                FilterChip(d.theme==name,{d.theme=name; d.save()},{Text(name)})
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("App beim Verlassen sperren",Modifier.weight(1f))
            Switch(d.lock,{ value ->
                if (value && !d.app.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure)
                    d.message="Zuerst Gerätesperre einrichten."
                else { d.lock=value; d.save() }
            })
        }
    }
    if(d.profiles.isNotEmpty()) Panel {
        Heading("Serverprofile")
        d.profiles.forEach { p ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(p.address+" · "+p.user,Modifier.weight(1f))
                TextButton({d.remove(p)}) { Text("Entfernen") }
            }
        }
    }
    Panel {
        Heading("Tastatur und Befehle")
        KeySettings(d)
        Field("Sondertasten",d.symbols) { d.symbols=it.take(40); d.save() }
        Muted("Befehlsbausteine")
        var input by remember { mutableStateOf("") }
        Field("Befehl ohne Zeilenumbruch",input) {input=it}
        Button({d.snippets=d.snippets+input.trim(); d.save(); input=""},enabled=input.isNotBlank()) {Text("Hinzufügen")}
        d.snippets.forEach { cmd ->
            TextButton({d.snippets=d.snippets-cmd; d.save()}) { Text("×   $cmd") }
        }
    }
}

@Composable private fun Fingerprint(value: String) {
    androidx.compose.foundation.text.selection.SelectionContainer {
        Text(value.split(":").chunked(8).joinToString("\n") { it.joinToString(":") },
            fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,fontSize=13.sp)
    }
}
