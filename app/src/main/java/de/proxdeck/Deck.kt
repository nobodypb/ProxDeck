package de.proxdeck

import android.app.Application
import android.content.*
import android.security.keystore.*
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.*
import java.security.KeyStore
import java.io.File
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

private val Context.settings by preferencesDataStore("deck")
internal fun cipher(mode: Int, iv: ByteArray? = null): Cipher {
    val alias = "deck-v1"
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val key = store.getKey(alias,null) ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
        generateKey()
    }
    return Cipher.getInstance("AES/GCM/NoPadding").apply {
        if (iv == null) init(mode,key) else init(mode,key,GCMParameterSpec(128,iv))
    }
}
data class Profile(val address: String, val user: String)
data class Web(val url: String, val title: String)

class Deck(val app: Application): AndroidViewModel(app) {
    internal val updates=AppUpdates(app,viewModelScope)
    var logOpen by mutableStateOf(false)
    var exportSnapshot: String? = null
    private val networkEvents = NetworkEvents()
    private val network = app.getSystemService(android.net.ConnectivityManager::class.java)
    @set:androidx.annotation.VisibleForTesting
    var api by mutableStateOf<Api?>(null)
        internal set
    internal var backupOpen by mutableStateOf(false)
    internal var backupApi by mutableStateOf<Api?>(null)
    internal var primary=""
    internal var alternates by mutableStateOf(mapOf<String,String>())
    internal var preferVpn by mutableStateOf(setOf<String>())
    internal var cacheProfiles by mutableStateOf(setOf<String>())
    private var cacheTime=0L
    private fun unlink(server:String) {
        alternates=alternates.filterNot {it.value==server || it.key.startsWith("${server.length}:$server")}
        preferVpn=preferVpn.intersect(alternates.keys)
    }
    var modules by mutableStateOf(homeModules)
    var hiddenModules by mutableStateOf(emptySet<String>())
    var theme by mutableStateOf("Dunkel")
    var lock by mutableStateOf(false)
    var locked by mutableStateOf(false)
    private var pins by mutableStateOf(mapOf<String,String>())
    var review by mutableStateOf<ReviewCertificate?>(null)
    fun pin(address: String) = runCatching { pins[origin(address).toString()] }.getOrNull()
    fun forget(address: String) {
        unlink(origin(address).toString())
        app.stopWatch(origin(address).toString())
        realms=null
        pins = pins - origin(address).toString()
        review = null
        save()
    }
    fun remove(p: Profile) {
        profiles = profiles - p
        val server = origin(p.address)
        if(app.watchConfig()?.str("owner")==p.user) app.stopWatch(server.toString())
        val key=profileScope(server.toString(),p.user)
        if(profiles.none {origin(it.address)==server && it.user==p.user}) {
            profilesLimits=profilesLimits-key
            ignoredProfiles=ignoredProfiles-key
        }
        app.watchCache(key,null)
        cacheProfiles=cacheProfiles-key
        alternates=alternates.filterNot {(k,v)->k==key || (v==server.toString() && profiles.any {it.user==p.user && profileScope(origin(it.address).toString(),p.user)==k})}
        if (profiles.none { origin(it.address) == server }) {unlink(server.toString());pins = pins - server.toString()}
        save()
    }
    var profiles by mutableStateOf(listOf<Profile>())
    var favorites by mutableStateOf(setOf<String>())
    var shellSize by mutableIntStateOf(DEFAULT_SHELL_SIZE)
        private set
    fun resizeShell(size:Int) {
        shellSize=size.coerceIn(SHELL_SIZES)
        save()
    }
    var largeKeys by mutableStateOf(false)
    var runningOnly by mutableStateOf(false)
    var inventoryQuery by mutableStateOf("")
    var inventoryType by mutableStateOf("")
    var inventoryPosition = androidx.compose.foundation.lazy.LazyListState()
    val drafts = mutableMapOf<String,HardwareDraft>()
    val guestTabs = mutableStateMapOf<String,Int>()
    var shellOrigin: Pair<Int,JSONObject>? = null
    var notice by mutableStateOf("")
    var noticePath by mutableStateOf<String?>(null)
    var showTask by mutableStateOf<String?>(null)
    var keyOrder by mutableStateOf(emptyList<String>())
    var symbols by mutableStateOf("/-|~_:;&*=!$\\<>[]{}")
    var snippets by mutableStateOf(listOf("uptime","df -h","pveversion -v","pct list","qm list"))
    var resources by mutableStateOf(listOf<JSONObject>())
    var cluster by mutableStateOf(listOf<JSONObject>())
    var taskRevision by mutableIntStateOf(0)
        private set
    private val watchers = mutableSetOf<Job>()
    var tasks by mutableStateOf(listOf<JSONObject>())
    var history by mutableStateOf(listOf<List<Double>>())
    private var previousTraffic: Pair<Long,Double>? = null
    var page by mutableIntStateOf(0)
    var selected by mutableStateOf<JSONObject?>(null)
    var web by mutableStateOf<Web?>(null)
    var message by mutableStateOf("")
    var tasksRestricted by mutableStateOf(false)
    private var profilesLimits by mutableStateOf(emptyMap<String,Thresholds>())
    private fun scope()=checkNotNull(api).let {profileScope(primary.ifBlank {it.host.toString()},it.user)}
    internal val thresholds:Thresholds get()=profilesLimits[scope()] ?: Thresholds()
    internal var limitPage by mutableStateOf<LimitPage?>(null)
    internal fun storeLimits(id:String,values:Map<Metric,Limits>) {
        val updated=thresholds.updated(id,values)
        val key=scope()
        app.watchConfig()?.takeIf { it.str("primary").ifEmpty {it.str("url")}==primary && it.str("owner")==api?.user }?.let {
            it.put("limits",encodeThresholds(mapOf("watch" to updated)))
            app.watchPrefs().edit().putString("auth",encrypted(it.toString())).apply()
        }
        profilesLimits=if(updated.entries.isEmpty()) profilesLimits-key else profilesLimits+(key to updated)
        save()
    }
    private val tracker=HealthTracker()
    private var ignoredProfiles by mutableStateOf(emptyMap<String,List<IgnoredAlert>>())
    private var rawHealth by mutableStateOf(Health())
    internal val ignored get()=if(api==null) emptyList() else ignoredProfiles[scope()].orEmpty()
    internal var health:Health
        get()=rawHealth.filtered(ignored)
        set(value) {rawHealth=value}
    internal fun changeIgnore(rule:IgnoredAlert,ignore:Boolean) {
        val key=scope()
        val now=System.currentTimeMillis()
        val rules=ignored.filter {it.key!=rule.key && it.active(now)}+
            if(ignore && rule.active(now))listOf(rule) else emptyList()
        try {
            app.applyWatchRules(key,rules)
            ignoredProfiles=if(rules.isEmpty())ignoredProfiles-key else ignoredProfiles+(key to rules)
            save()
        } catch(e:Exception) { message="Meldungsregeln konnten nicht gespeichert werden." }
    }
    internal var healthOpen by mutableStateOf(false)
    var warning by mutableStateOf("")
    var busy by mutableStateOf(false)
    val shells = mutableStateListOf<Shell>()
    var active by mutableStateOf<Shell?>(null)
    private var polling: Job? = null
    private var volumeJob:Job?=null
    private var lastSpaceCheck=0L
    private var spaceData=emptyMap<String,SpaceResult>()
    private var operation: Job? = null
    private val pref = stringPreferencesKey("prefs")
    var initialized by mutableStateOf(false)
    init {
        app.clearLegacyReadings()
        Diagnostics.init(app.noBackupFilesDir,android.os.Build.VERSION.SDK_INT,BuildConfig.VERSION_NAME)
        runCatching { network.registerDefaultNetworkCallback(networkEvents) }
            .onFailure { Diagnostics.event("NETWORK unavailable") }
        viewModelScope.launch(Dispatchers.IO) {
            File(app.cacheDir,"spice").listFiles()?.filter {it.lastModified()<System.currentTimeMillis()-60000}?.forEach {it.delete()}
            File(app.cacheDir,"reports").listFiles()?.filter { it.lastModified() < System.currentTimeMillis()-86400000 }
                ?.forEach { it.delete() }
        }
        viewModelScope.launch {
            try {
                app.settings.data.first()[pref]?.let {
                    val bytes = Base64.decode(it,Base64.NO_WRAP)
                    val json = JSONObject(String(cipher(Cipher.DECRYPT_MODE,bytes.copyOf(12))
                        .doFinal(bytes,12,bytes.size - 12)))
                    json.optJSONObject("pins")?.let { stored ->
                        pins = stored.keys().asSequence().associateWith { stored.getString(it) }
                    }
                    json.optJSONObject("ignored")?.let {o->
                        ignoredProfiles=o.keys().asSequence().associateWith {decodeIgnored(o.optJSONArray(it))}
                    }
                    profilesLimits=decodeThresholds(json.optJSONObject("limits"))
                    theme = json.getString("theme")
                    lock = json.getBoolean("lock")
                    locked = lock
                    profiles = json.getJSONArray("profiles").rows().map { p -> Profile(p.str("address"),p.str("user")) }
                    fun strings(k: String) = json.getJSONArray(k).let { a -> List(a.length()) { a.getString(it) } }
                    json.optJSONObject("alternates")?.let {o->alternates=o.keys().asSequence().associateWith {o.str(it)}}
                    if(json.has("vpn")) preferVpn=strings("vpn").toSet()
                    if(json.has("offline")) cacheProfiles=strings("offline").toSet()
                    if(json.has("modules")) modules=orderModules(strings("modules"))
                    if(json.has("hidden")) hiddenModules=strings("hidden").toSet()
                    favorites = strings("favorites").toSet()
                    if (json.has("keyOrder")) keyOrder = strings("keyOrder")
                    shellSize = readShellSize(json)
                    largeKeys = json.optBoolean("largeKeys",false)
                    symbols = json.optString("symbols",symbols)
                    snippets = strings("snippets")
                }
            } catch (e: Exception) { message = "Lokale Einstellungen nicht lesbar." }
            initialized = true
        }
    }
    fun save() {
        val json = JSONObject().put("pins",JSONObject(pins)).put("theme",theme).put("lock",lock)
            .put("profiles",JSONArray(profiles.map { JSONObject().put("address",it.address).put("user",it.user) }))
            .put("alternates",JSONObject(alternates)).put("vpn",JSONArray(preferVpn)).put("offline",JSONArray(cacheProfiles))
            .put("ignored",JSONObject().apply {ignoredProfiles.forEach {(key,rules)->put(key,encodeIgnored(rules))}})
            .put("limits",encodeThresholds(profilesLimits)).put("modules",JSONArray(modules)).put("hidden",JSONArray(hiddenModules))
            .put("shellFontSp",shellSize).put("largeKeys",largeKeys)
            .put("keyOrder",JSONArray(keyOrder)).put("symbols",symbols).put("favorites",JSONArray(favorites)).put("snippets",JSONArray(snippets)).toString()
        viewModelScope.launch {
            try {
                app.settings.edit {
                    val c = cipher(Cipher.ENCRYPT_MODE)
                    it[pref] = Base64.encodeToString(c.iv + c.doFinal(json.toByteArray()),Base64.NO_WRAP)
                }
            } catch (e: Exception) { message = "Speichern fehlgeschlagen" }
        }
    }
    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        operation = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: javax.net.ssl.SSLException) {
                val certificate = e.review()
                if (certificate != null && api == null) review = certificate
                else message = "TLS-Prüfung fehlgeschlagen. Zertifikat, Gültigkeit und Hostnamen prüfen."
            }
            catch (e: Exception) { message = e.message ?: "Fehler" }
            finally { busy = false }
        }
    }
    var realms by mutableStateOf<Pair<String,List<JSONObject>>?>(null)
    var checkingRealms by mutableStateOf(false)
    fun discover(address:String,accepted:ReviewCertificate?=null)=runAction {
        val server=origin(address)
        val saved=pins[server.toString()]
        check(accepted==null || (accepted===review && accepted.server==server && saved==null && accepted.previous==null))
        checkingRealms=true
        review=null
        realms=null
        val fingerprint=saved ?: accepted?.leaf?.sha256()
        val client=Api(server,"",fingerprint=fingerprint)
        try {
            val result=client.request("/access/domains").rows()
            pins=pins+(server.toString() to checkNotNull(fingerprint))
            save()
            realms=server.toString() to result
        } catch(e:Exception) {
            val cert=e.review() ?: throw e
            review=ReviewCertificate(server,cert.leaf,saved)
        } finally {client.close()}
    }
    fun login(profile: Profile, password: String, otp: String, accepted: ReviewCertificate? = null,method:String="totp") = runAction {
        checkingRealms=false
        val server = origin(profile.address)
        val saved = pins[server.toString()]
        check(accepted == null || (accepted === review && accepted.server == server && saved == null && accepted.previous == null))
        review = null
        val fingerprint = saved ?: accepted?.leaf?.sha256()
        var connection = newClient(profile,fingerprint)
        try {
            if('!' in profile.user) {
                connection.setToken(password)
                connection.request("/cluster/resources")
            } else connection.loginWithFactor(password,otp,method)
        } catch (e: Exception) {
            connection.close()
            val certificate = e.review()
            if (certificate != null) {
                if(connection.host!=server) error("Zertifikat der Ausweichadresse prüfen.")
                review = ReviewCertificate(server,certificate.leaf,saved)
                return@runAction
            }
            throw e
        }
        pins = pins + (server.toString() to checkNotNull(fingerprint))
        profiles = (listOf(profile) + profiles).distinct()
        save()
        Diagnostics.event("SESSION login")
        primary=server.toString()
        api = connection
        polling = viewModelScope.launch {
            var cycle = 0
            var failures = 0
            while (isActive) {
                try {
                    if (cycle >= 180) { Diagnostics.event("SESSION renew"); connection.renew(); cycle = 0 }
                    refresh(connection)
                    connection.stale=false
                    if (failures>0) Diagnostics.event("POLL recovered after=$failures")
                    failures=0
                    cycle++
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    tracker.reset()
                    connection.stale=true
                    failures++
                    Diagnostics.event("POLL failed count=$failures ${failureType(e)}")
                    if (e.review() != null) {
                        logout()
                        message = "Zertifikat geändert. Sitzung beendet. Fingerabdruck erneut prüfen."
                        return@launch
                    }
                    if (e is ApiError && e.code == 401) {
                        logout()
                        message = "Sitzung abgelaufen. Bitte erneut anmelden."
                        return@launch
                    }
                    warning = "Daten eventuell veraltet · ${e.message}"
                    if(failures%3==1 && failoverAllowed(e) && shells.isEmpty() && web==null && !busy) {
                        val other=routeFor(profile).singleOrNull {it!=connection.host.toString()}
                        if(other!=null && routeFor(profile).size==2) {
                            val peer=connection.peer(origin(other),checkNotNull(pin(other)))
                            try {
                                peer.request("/cluster/resources")
                                ensureActive()
                                if(shells.isEmpty() && web==null && !busy && other in routeFor(profile)) {
                                    val old=connection
                                    peer.stale=true
                                    volumeJob?.cancel();lastSpaceCheck=0L
                                    connection=peer
                                    api=peer
                                    old.close()
                                    notice="Verbindung über ${peer.host.host}"
                                    continue
                                }
                            } catch(cancel:CancellationException){throw cancel}
                            catch(_:Exception){Diagnostics.event("POLL alternate unavailable")}
                            finally {if(connection!==peer) peer.close()}
                        }
                    }
                }
                delay(5000)
            }
        }
    }
    private suspend fun refresh(client: Api) {
        val started=android.os.SystemClock.elapsedRealtime()
        val timestamp=System.currentTimeMillis()
        val all = client.request("/cluster/resources").rows()
        resources = all
        selected?.let { current ->
            if (current.str("id").isNotBlank()) {
                all.firstOrNull { it.str("id")==current.str("id") }?.let { selected=it }
            }
        }
        val nodes = all.filter { it.kind == "node" }
        fun fraction(a: String, b: String) = nodes.sumOf { it.optDouble(a,0.0) } /
            nodes.sumOf { it.optDouble(b,0.0) }.coerceAtLeast(1.0)
        val now = android.os.SystemClock.elapsedRealtime()
        val traffic = all.filter { it.guest }.sumOf { it.optDouble("netin",0.0)+it.optDouble("netout",0.0) }
        val rate = previousTraffic?.let { (last,total) ->
            (traffic-total).coerceAtLeast(0.0)*1000/(now-last).coerceAtLeast(1)/1048576
        } ?: 0.0
        previousTraffic = now to traffic
        history = (history + listOf(listOf(nodes.map { it.optDouble("cpu",0.0) }.average()
            .takeIf { it.isFinite() } ?: 0.0,fraction("mem","maxmem"),fraction("disk","maxdisk"),rate))).takeLast(60)
        var status:List<JSONObject>?=null
        var recent:List<JSONObject>?=null
        try {
            status = optionalReport { client.request("/cluster/status").rows() }
            cluster = status.orEmpty()
            recent = optionalReport { client.request("/cluster/tasks").rows() }
        } finally {
            if(api===client) {
                val basic=tracker.sample(all,status,recent,started,timestamp,thresholds)
                val targets=spaceTargets(all,thresholds)
                val ids=targets.map {it.base}.toSet()
                spaceData=spaceData.filterKeys {it in ids}
                val extra=targets.flatMap {r->
                    spaceData[r.base]?.let {spaceFindings(r,it,thresholds)}.orEmpty()
                }
                health=basic.copy(findings=(basic.findings+extra).sortedBy {it.level})
                if(targets.isNotEmpty() && volumeJob?.isActive!=true &&
                    (lastSpaceCheck==0L || started-lastSpaceCheck>=60000L)) {
                    volumeJob=viewModelScope.launch {
                        val data=checkSpaces(client,targets)
                        if(api===client) {
                            spaceData=data
                            lastSpaceCheck=android.os.SystemClock.elapsedRealtime()
                        }
                    }
                }
            }
        }
        tasksRestricted = recent == null
        tasks = recent.orEmpty().sortedByDescending { it.optLong("starttime") }
        warning = ""
        val key=scope()
        if(key in cacheProfiles && (cacheTime==0L || started-cacheTime>60000)) {
            cacheTime=started
            runCatching {app.watchCache(key,snapshot(all,timestamp))}
        }
    }
    fun favoriteKey(r: JSONObject) = "${primary.ifBlank {api?.host.toString()}}|${api?.user}|${r.str("id")}"
    fun open(r: JSONObject) {
        if (page != 2) shellOrigin = selected?.let { page to it }
        val shell = Shell(r,api!!)
        shells.add(shell)
        active = shell
        page = 2
        selected = null
        shell.connect(viewModelScope)
        try { app.startForegroundService(Intent(app,ShellService::class.java)) }
        catch (_: Exception) { message = "Hintergrundbetrieb nicht verfügbar" }
    }
    fun reconnect(s: Shell) = s.connect(viewModelScope)
    fun close(s: Shell) {
        s.close()
        shells.remove(s)
        if (active == s) active = shells.lastOrNull()
        if (shells.isEmpty()) app.stopService(Intent(app,ShellService::class.java))
    }
    private fun openBrowser(page: Web) = runAction {
        val session = checkNotNull(api)
        check(!session.tokenMode) {"Web-UI und noVNC benötigen eine Passwortsitzung."}
        // Force a new pinned TLS connection before handing a cookie to Android WebView.
        val check = Api(session.host,session.user,fingerprint=session.fingerprint)
        try {
            withContext(Dispatchers.IO) {
                val head = okhttp3.Request.Builder().url(session.host).head().build()
                check.client.newCall(head).execute().close()
            }
            if (api === session) web = page
        } finally { check.close() }
    }
    fun desktop() = openBrowser(Web(api!!.host.toString() + "?mobile=0","Proxmox VE"))
    fun vnc(r: JSONObject) {
        openBrowser(Web(api!!.host.newBuilder().addQueryParameter("console","kvm")
            .addQueryParameter("novnc","1").addQueryParameter("node",r.node)
            .addQueryParameter("vmid",r.str("vmid")).build().toString(),"VM " + r.str("vmid")))
    }
    fun reportAction(client: Api, title: String, result: Any?) {
        if (client !== api) return
        val path = taskPath(result)
        if (path == null) {
            noticePath = null
            notice = "$title · Anfrage erfolgreich"
            return
        }
        noticePath = path
        notice = "$title · Auftrag läuft"
        val watcher = viewModelScope.launch(start=CoroutineStart.LAZY) {
            val outcome = try {
                withTimeoutOrNull(600_000) {
                    var status: JSONObject
                    do {
                        delay(3000)
                        status=client.request("$path/status") as JSONObject
                    } while(status.str("status")=="running")
                    status.str("exitstatus").takeIf { it.isNotBlank() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
            if (api !== client) return@launch
            taskRevision++
            val note = when(outcome) {
                "OK" -> "$title · abgeschlossen"
                null -> "$title · Ergebnis offen. Bitte unter Tasks prüfen."
                else -> "$title · ${outcome.take(250)}"
            }
            noticePath = path
            notice = note
        }
        watchers.add(watcher)
        watcher.invokeOnCompletion { watchers.remove(watcher) }
        watcher.start()
    }
    fun logout() {
        backupApi?.close()
        backupApi=null
        backupOpen=false
        runningOnly = false
        inventoryQuery = ""
        inventoryType = ""
        inventoryPosition = androidx.compose.foundation.lazy.LazyListState()
        drafts.clear()
        guestTabs.clear()
        shellOrigin = null
        notice = ""
        noticePath = null
        showTask = null
        watchers.toList().forEach { it.cancel() }
        if (api!=null) Diagnostics.event("SESSION closed")
        polling?.cancel()
        volumeJob?.cancel();lastSpaceCheck=0L;spaceData=emptyMap()
        operation?.cancel()
        shells.toList().forEach { close(it) }
        api?.close()
        primary="";cacheTime=0L
        api = null
        web = null
        page = 0
        selected = null
        tracker.reset()
        health = Health()
        healthOpen = false
        limitPage = null
        resources = emptyList()
        history = emptyList()
        previousTraffic = null
        cluster = emptyList()
        tasks = emptyList()
        tasksRestricted = false
        warning = ""
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
    }
    override fun onCleared() {
        runCatching { network.unregisterNetworkCallback(networkEvents) }
        logout()
    }
}

internal suspend fun <T> optionalReport(load: suspend () -> T): T? =
    try { load() } catch (e: ApiError) {
        if (e.code != 403) throw e
        null
    }

internal const val DEFAULT_SHELL_SIZE=9
internal val SHELL_SIZES=6..20
internal fun readShellSize(json:JSONObject):Int {
    // 0.5.0 wrote 10 on every save, even before a font preference was made.
    val previous=json.optInt("shellSize",10).takeUnless { it==10 } ?: DEFAULT_SHELL_SIZE
    return json.optInt("shellFontSp",previous).coerceIn(SHELL_SIZES)
}
