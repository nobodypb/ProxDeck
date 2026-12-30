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
            val scheme = when(deck.theme) {
                "Hell" -> lightColorScheme(primary=Color(0xFF984300), secondary=Color(0xFF006B60),
                    background=Color(0xFFF4F6FA),surfaceContainer=Color.White)
                else -> darkColorScheme(primary=Color(0xFFFFA363),secondary=Color(0xFF60DBCA),
                    background=if (deck.theme == "AMOLED") Color.Black else Color(0xFF0C131F),
                    surface=Color(0xFF121D2C),surfaceContainer=Color(0xFF182536),
                    secondaryContainer=Color(0xFF263F49),onSecondaryContainer=Color(0xFF88F2DB))
            }
            MaterialTheme(colorScheme=scheme) {
                Surface(Modifier.fillMaxSize(),color=scheme.background) {
                    Box(Modifier.safeDrawingPadding().imePadding()) {
                        when {
                            !deck.initialized -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                            deck.locked -> Button(::unlock,Modifier.align(Alignment.Center)) { Text("Entsperren") }
                            deck.api == null -> Login(deck)
                            else -> ApplicationView(deck)
                        }
                        LogExport(deck)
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
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)
    }
}
@Composable fun Sheet(content: @Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max=800.dp).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
    }
}
@Composable fun Heading(text: String) = Text(text,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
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
                    d.login(profile,password,otp.trim(),cert)
                },enabled=!d.busy && password.isNotEmpty() && runCatching {origin(address)==cert.server}.getOrDefault(false)) {
                    Text("Geprüft und verbinden")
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
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo),null,Modifier.size(58.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("ProxDeck",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
                Muted("Proxmox Virtual Environment")
            }
        }
        if (d.profiles.isNotEmpty()) Strip {
            d.profiles.forEach { p ->
                FilterChip(address == p.address && user == p.user,{
                    address=p.address; user=p.user; password=""; otp=""
                },{Text(p.address+" · "+p.user)})
            }
        }
        Panel {
            Heading("Server verbinden")
            Field("Hostname oder IP · Port 8006",address) { address=it; password=""; otp="" }
            Field("Benutzer@Realm",user) { user=it; password=""; otp="" }
            Field("Passwort",password,true) { password=it }
            SecretField("TOTP · optional",otp,true) { otp=it }
            Button({ d.login(profile,password,otp.trim()) },
                Modifier.fillMaxWidth().height(52.dp),enabled=!d.busy && address.isNotBlank() &&
                    '@' in user && password.isNotEmpty()) { Text("Anmelden") }
        }
        if (pin == null) Muted("Beim ersten Verbinden bestätigst du das Serverzertifikat direkt hier. Verwende den Hostnamen oder die IP aus dem Zertifikat.")
        else Panel {
            Text("Gespeicherter SHA-256-Fingerabdruck")
            Fingerprint(pin)
            TextButton({reset=true},enabled=!d.busy) { Text("Zertifikat vergessen") }
        }
        Muted("Passwort und TOTP werden nicht gespeichert.")
        OutlinedButton({d.logOpen=true}) { Text("Verbindungsprotokoll") }
    }
}

@Composable fun ApplicationView(d: Deck) {
    val labels = listOf("Übersicht","Inventar","Shell","Tasks","Mehr")
    val icons = listOf(Icons.Default.Home,Icons.Default.List,Icons.Default.PlayArrow,Icons.Default.CheckCircle,Icons.Default.MoreVert)
    val web = d.web
    if (web != null) {
        Browser(d,web)
        return
    }
    val r = d.selected
    val inShell = d.page == 2 && d.active != null
    val typing = inShell && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
    var full by remember { mutableStateOf(false) }
    BackHandler(r != null || d.page != 0) {
        when {
            full -> full=false
            r != null -> d.selected=null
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
        if (!typing && (!full || !inShell)) Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if (r != null) IconButton({d.selected=null}) {Icon(Icons.Default.ArrowBack,"Zurück")}
            else Image(painterResource(R.drawable.logo),null,Modifier.size(38.dp))
            Text(d.api!!.host.host,Modifier.weight(1f).padding(start=8.dp),fontWeight=FontWeight.Bold,maxLines=1)
            TextButton({d.desktop()}) { Text("Web-UI ↗") }
        }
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
        if (d.warning.isNotBlank()) Text(d.warning,Modifier.padding(horizontal=12.dp),color=MaterialTheme.colorScheme.error)
        Box(Modifier.weight(1f)) {
            if (r != null) Detail(d,d.resources.firstOrNull{it.str("id")==r.str("id")} ?: r)
            else when (d.page) {
                0 -> Dashboard(d)
                1 -> Inventory(d)
                2 -> TerminalPage(d) { full = !full }
                3 -> Tasks(d)
                4 -> More(d)
            }
        }
        if (!typing && (!full || !inShell)) NavigationBar(windowInsets=WindowInsets(0)) {
            labels.forEachIndexed { i,name ->
                NavigationBarItem(d.page==i,{ d.page=i; d.selected=null; d.shellOrigin=null; full=false },
                    icon={Icon(icons[i],name)},label={Text(name,fontSize=11.sp,maxLines=1)})
            }
        }
    }
}

fun JSONObject.title() = when {
    guest -> str("vmid") + " · " + str("name")
    kind=="storage" -> str("storage") + " · " + node
    else -> node
}
@Composable fun Resource(d: Deck,r: JSONObject) {
    val key = d.favoriteKey(r)
    val star = key in d.favorites
    val status = r.str("status")
    Row(Modifier.fillMaxWidth().clickable { d.selected=r }.padding(vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        val color = when(status) {
            "running","online","available" -> MaterialTheme.colorScheme.secondary
            "offline","error" -> MaterialTheme.colorScheme.error
            else -> Color.Gray
        }
        Canvas(Modifier.size(10.dp)) { drawCircle(color) }
        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
            Text(r.title(),fontWeight=FontWeight.SemiBold)
            Muted("${r.kind.uppercase()}  ·  $status  ·  ${r.node}")
        }
        if (r.has("cpu")) Text("%.0f %%".format(r.optDouble("cpu")*100))
        IconButton({ d.favorites=if(star) d.favorites-key else d.favorites+key; d.save() }) {
            Text(if(star) "★" else "☆",fontSize=24.sp,color=MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable fun Dashboard(d: Deck) {
    val nodes = d.resources.filter { it.kind=="node" }
    val cluster = d.cluster.firstOrNull { it.kind=="cluster" }
    val guests = d.resources.filter { it.guest }
    Sheet {
        Heading(cluster?.str("name") ?: "Übersicht")
        Panel {
            val quorum = cluster?.optInt("quorate")
            Text(when(quorum) { 1 -> "●  Quorum erreicht"; 0 -> "●  Kein Quorum"; else -> "Node-Status" },
                color=if(quorum==0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
            Text("${nodes.count { it.str("status")=="online" }} / ${nodes.size} Nodes online",
                style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            Muted("${guests.count { it.str("status")=="running" }} von ${guests.size} Gästen aktiv " +
                if (d.tasksRestricted) "· Tasks eingeschränkt" else "·   ${d.tasks.count { !it.has("endtime") }} laufende Tasks")
        }
        Panel {
            Text("Auslastung",fontWeight=FontWeight.Bold)
            listOf("CPU","RAM","Systemdisk","Gäste I/O").forEachIndexed { i,label ->
                val metric = listOf("cpu","mem","disk","netin")[i]
                val sources = if (i == 3) guests else nodes.filter { it.str("status") == "online" }
                if (sources.isEmpty() || sources.any { it.isNull(metric) }) {
                    Muted("$label · keine Messdaten")
                    return@forEachIndexed
                }
                val scale = if (i==3) (d.history.maxOfOrNull { it[i] } ?: 1.0).coerceAtLeast(0.01) else 1.0
                val values = d.history.map { (it[i]/scale).toFloat().coerceIn(0f,1f) }
                val color = if(i==1) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(label,Modifier.width(96.dp))
                    Canvas(Modifier.weight(1f).height(32.dp)) {
                        fun point(n: Int) = Offset(size.width*n/(values.size-1).coerceAtLeast(1),size.height*(1-values[n]))
                        for(n in 1 until values.size) drawLine(color,point(n-1),point(n),2.dp.toPx())
                    }
                    Text(if(i==3) "  %.2f MiB/s".format(d.history.lastOrNull()?.get(i) ?: 0.0)
                        else "   %.1f %%".format((values.lastOrNull() ?: 0f)*100))
                }
            }
            Muted("Seit Verbindungsaufbau · bis zu 60 Messpunkte")
        }
        val fav = d.resources.filter { d.favoriteKey(it) in d.favorites }
        if(fav.isNotEmpty()) Panel { Heading("Favoriten"); fav.forEach { Resource(d,it) } }
        Panel { Heading("Nodes"); nodes.forEach { Resource(d,it) } }
        Panel {
            Heading("Cluster")
            BackupPlans(d)
            Reports(d,listOf("HA" to "/cluster/ha/status/current","Replikation" to "/cluster/replication",
                "Backup-Zeitpläne" to "/cluster/backup"))
        }
    }
}

@Composable fun Inventory(d: Deck) {
    var create by remember { mutableStateOf(false) }
    if(create) CreateWizard(d) { create=false }
    val query=d.inventoryQuery
    val type=d.inventoryType
    LaunchedEffect(query,type) { if (d.inventoryPosition.firstVisibleItemIndex>=d.resources.size) d.inventoryPosition.scrollToItem(0) }
    val list = d.resources.filter { (type.isEmpty() || it.kind==type) &&
        (it.title()+" "+it.node+" "+it.str("tags")+" "+it.str("status")).contains(query,true) }
    LazyColumn(Modifier.fillMaxSize(),state=d.inventoryPosition,contentPadding=PaddingValues(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text("Inventar",style=MaterialTheme.typography.titleLarge)
                Button({create=true}) {Text("+ Erstellen")}
            }
            Field("Name, ID, Node oder Tag",query) { d.inventoryQuery=it }
            Strip {
                mapOf("" to "Alle","node" to "Nodes","qemu" to "VM","lxc" to "LXC","storage" to "Storage")
                    .forEach { (k,v) -> FilterChip(k==type,{d.inventoryType=k},{Text(v)}) }
            }
            if(list.isEmpty()) Muted("Keine passenden Ressourcen")
        }
        items(list,key={it.str("id")}) { Resource(d,it) }
    }
}

@Composable fun More(d: Deck) = Sheet {
    Heading("Einstellungen")
    OutlinedButton({d.logOpen=true}) { Text("Verbindungsprotokoll") }
    Panel {
        Text(d.api!!.user + " · " + d.api!!.host.host)
        Button({d.desktop()}) {Text("Vollständige Weboberfläche")}
        OutlinedButton({d.logout()}) {Text("Abmelden / Server wechseln")}
    }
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
    Panel {
        Heading("Serverprofile")
        d.profiles.forEach { p ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(p.address+" · "+p.user,Modifier.weight(1f))
                TextButton({d.remove(p)}) { Text("Entfernen") }
            }
        }
    }
    Panel {
        Heading("Terminal")
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Schriftgröße",Modifier.weight(1f))
            OutlinedButton({ d.shellSize--; d.save() },enabled=d.shellSize>7) { Text("−") }
            Text("  ${d.shellSize} sp  ")
            OutlinedButton({ d.shellSize++; d.save() },enabled=d.shellSize<18) { Text("+") }
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Größere Tasten · drei Reihen",Modifier.weight(1f))
            Switch(d.largeKeys,{d.largeKeys=it;d.save()})
        }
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
