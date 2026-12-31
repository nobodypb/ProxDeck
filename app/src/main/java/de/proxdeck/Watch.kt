package de.proxdeck

import android.app.*
import android.app.job.*
import android.content.*
import android.os.*
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.*
import java.time.LocalTime
import javax.crypto.Cipher

internal fun quiet(h:Int,a:Int,b:Int)=if(a>b) h>=a || h<b else h in a until b
internal fun encrypted(s:String):String {
    val c=cipher(Cipher.ENCRYPT_MODE)
    return Base64.encodeToString(c.iv+c.doFinal(s.toByteArray()),Base64.NO_WRAP)
}
internal fun decrypted(s:String):String {
    val b=Base64.decode(s,Base64.NO_WRAP)
    return String(cipher(Cipher.DECRYPT_MODE,b.copyOf(12)).doFinal(b,12,b.size-12))
}
internal fun Context.watchPrefs()=getSharedPreferences("health_job",0)
internal fun Context.watchConfig(key:String="auth")=runCatching {watchPrefs().getString(key,null)?.let { JSONObject(decrypted(it)) }}.getOrNull()
private const val WATCH=1812
internal fun Context.clearLegacyReadings() {
    val prefs=watchPrefs()
    if(prefs.getInt("measurements",0)<191) {
        prefs.edit().remove("result").remove("sent").putInt("measurements",191).apply()
        getSystemService(NotificationManager::class.java).cancel(WATCH)
        updateWidget()
    }
}
internal fun Context.stopWatch(host:String?=null) {
    if(host!=null && watchConfig()?.let {it.str("url")==host || it.str("primary")==host}!=true) return
    watchPrefs().edit().clear().apply()
    updateWidget()
    getSystemService(JobScheduler::class.java).cancel(WATCH)
    getSystemService(NotificationManager::class.java).cancel(WATCH)
}
internal fun backupIssue(r:JSONObject,rows:List<JSONObject>,hours:Int,now:Long):Finding? {
    val last=rows.filter {it.str("vmid")==r.str("vmid") && isContainerBackup(it)==(r.kind=="lxc")}
        .maxOfOrNull {it.optLong("ctime")} ?: 0L
    if(last>0 && now-last in 0L..hours*3600L) return null
    val known=last in 1..now
    return Finding(if(known)Severity.WARNING else Severity.UNKNOWN,
        r.title()+if(known)" · Backup überfällig" else " · Backup nicht nachweisbar",
        if(known)"Sicherung vor ${(now-last)/3600} h · Ziel $hours h" else "Storage, Rechte und Zeitplan prüfen.",r.str("id"))
}

internal suspend fun checkBackups(api:Api,resources:List<JSONObject>,o:JSONObject):List<Finding> {
    val store=o.str("store")
    if(store.isBlank()) return emptyList()
    val wanted=o.str("ids").split(',').map {it.trim()}.filter {it.isNotBlank()}
    val guests=resources.filter {it.guest && !it.flag("template") && (wanted.isEmpty() || it.str("vmid") in wanted)}
    val result=mutableListOf<Finding>()
    if(guests.isEmpty() || wanted.any {id->guests.none {it.str("vmid")==id}})
        result+=Finding(Severity.UNKNOWN,"Backup-Ziele unvollständig","Gast-IDs und Leserechte prüfen.",condition=alertKey("targets",store,o.str("ids")))
    for((node,group) in guests.groupBy {it.node}) {
        try {
            val rows=api.request("/nodes/${node.segment()}/storage/${store.segment()}/content",fields=mapOf("content" to "backup")).rows()
            result+=group.mapNotNull {backupIssue(it,rows,o.getInt("hours"),System.currentTimeMillis()/1000)?.copy(
                condition=alertKey("backup",store))}
        } catch(e:CancellationException){throw e}
        catch(e:Exception){result+=Finding(Severity.UNKNOWN,"$node · Backup-Status unbekannt","Storage $store · ${failureType(e)}",condition=alertKey("backup-read",store,node,failureType(e)))}
    }
    return result
}

private suspend fun scan(api:Api,o:JSONObject):Health {
    val thresholds=decodeThresholds(o.optJSONObject("limits"))["watch"] ?: Thresholds()
    val tracker=HealthTracker()
    val cluster=optionalReport {api.request("/cluster/status").rows()}
    val tasks=optionalReport {api.request("/cluster/tasks").rows()}
    var resources=listOf<JSONObject>()
    var health=Health()
    repeat(3) { i->
        if(i>0) delay(5000)
        resources=api.request("/cluster/resources").rows()
        health=tracker.sample(resources,cluster,tasks,SystemClock.elapsedRealtime(),System.currentTimeMillis(),thresholds)
    }
    val extra=checkBackups(api,resources,o).toMutableList()
    val targets=spaceTargets(resources,thresholds)
    val measurements=checkSpaces(api,targets)
    for(r in targets)extra+=spaceFindings(r,measurements.getValue(r.base),thresholds)
    if(o.optBoolean("smart")) for(node in resources.filter { it.kind=="node" && it.str("status")=="online" }) {
        try {
            for(disk in api.request(node.base+"/disks/list").rows()) extra+=diskAlerts(
                node,disk,thresholds.get(node.str("id"),Metric.WEAR))
        } catch(e:CancellationException){throw e}
        catch(e:Exception){extra+=Finding(Severity.UNKNOWN,"${node.node} · SMART fehlt",failureType(e),node.str("id"),condition=alertKey("smart-read",failureType(e)))}
    }
    return health.copy(findings=(health.findings+extra).sortedBy {it.level})
}

// Keep the raw report encrypted so restoring a rule can show the previous
// result immediately. Never change its timestamp merely because a rule changed.
private fun Context.storeResult(raw:Health,time:Long=System.currentTimeMillis()):Health {
    clearLegacyReadings()
    val shown=raw.filtered(decodeIgnored(watchConfig()?.optJSONArray("ignored")))
    val report=JSONObject().put("summary",shown.watchSummary()).put("time",time)
        .put("findings",reportRows(raw.findings))
    watchPrefs().edit().putString("result",encrypted(report.toString())).apply()
    updateWidget()
    return shown
}

internal fun Context.applyWatchRules(scope:String,rules:List<IgnoredAlert>) {
    val config=watchConfig() ?: return
    if(profileScope(config.str("primary").ifEmpty {config.str("url")},config.str("owner"))!=scope)return
    val report=watchConfig("result")
    val raw=report?.let {reportHealth(it)}
    val before=raw?.filtered(decodeIgnored(config.optJSONArray("ignored")))
    config.put("ignored",encodeIgnored(rules))
    watchPrefs().edit().putString("auth",encrypted(config.toString())).apply()
    if(raw!=null && before!=raw.filtered(rules)) {
        storeResult(raw,report.getLong("time"))
        getSystemService(NotificationManager::class.java).cancel(WATCH)
        watchPrefs().edit().remove("sent").apply()
    }
}

class HealthService:JobService() {
    private var running:Job?=null
    override fun onStartJob(params:JobParameters):Boolean {
        running=CoroutineScope(Dispatchers.IO).launch {
            try {
                val o=watchConfig() ?: return@launch
                val api=Api(origin(o.getString("url")),o.getString("id"),fingerprint=o.getString("pin"))
                val health=try {api.setToken(o.getString("secret"));scan(api,o)}
                catch(e:CancellationException){throw e}
                catch(e:Exception){Health(listOf(Finding(Severity.UNKNOWN,"Abruf fehlgeschlagen",failureType(e),condition=alertKey("scan",failureType(e)))))}
                finally {api.close()}
                withContext(Dispatchers.Main) {
                    if(watchConfig()?.str("revision")==o.str("revision")) publish(o,health)
                }
            } finally { if(isActive) jobFinished(params,false) }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {running?.cancel();return false}
    @Suppress("MissingPermission")
    private fun publish(o:JSONObject,raw:Health) {
        val prefs=watchPrefs()
        val health=storeResult(raw)
        val findings=health.findings
        val summary=health.watchSummary()
        if(findings.isEmpty() && health.hiddenCount>0) {
            getSystemService(NotificationManager::class.java).cancel(WATCH)
            prefs.edit().remove("sent").apply()
            return
        }
        if(findings.none {it.level==Severity.CRITICAL} && quiet(LocalTime.now().hour,o.getInt("from"),o.getInt("to"))) return
        val signature=findings.map {it.level.name+it.title.replace(Regex("[0-9]+[.,][0-9]+ %"),"%")}.sorted().joinToString("|").hashCode()
        if(signature==prefs.getInt("sent",0)) return
        val nm=getSystemService(NotificationManager::class.java)
        if(!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel("watch","Systemzustand",NotificationManager.IMPORTANCE_DEFAULT))
        val intent=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        nm.notify(WATCH,Notification.Builder(this,"watch").setSmallIcon(R.drawable.logo)
            .setContentTitle("ProxDeck · "+if(findings.isEmpty())"Wieder in Ordnung" else summary)
            .setContentText(findings.firstOrNull()?.title ?: "Keine Auffälligkeiten mehr")
            .setContentIntent(intent).setAutoCancel(true).setVisibility(Notification.VISIBILITY_SECRET).build())
        prefs.edit().putInt("sent",signature).apply()
    }
}

@Composable internal fun WatchSettings(d:Deck) {
    val api=checkNotNull(d.api)
    val context=d.app
    var show by remember {mutableStateOf(false)}
    var saved by remember {mutableStateOf(context.watchConfig())}
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {if(!it)d.message="Benachrichtigungen in Android erlauben."}
    Panel {
        OptionRow("Hintergrundprüfung",saved?.let {"Aktiv · "+origin(it.str("url")).host} ?: "Aus · Alarme, Ruhezeiten und Backup-Alter") {show=!show}
        if(!show) return@Panel
        val current=saved?.takeIf {it.str("primary").ifEmpty {it.str("url")}==d.primary && it.str("owner")==api.user}
        var id by remember {mutableStateOf(current?.str("id").orEmpty())}
        var secret by remember {mutableStateOf("")}
        var from by remember {mutableStateOf(current?.str("from") ?: "22")}
        var to by remember {mutableStateOf(current?.str("to") ?: "7")}
        var store by remember {mutableStateOf(current?.str("store").orEmpty())}
        var ids by remember {mutableStateOf(current?.str("ids").orEmpty())}
        var hours by remember {mutableStateOf(current?.str("hours") ?: "36")}
        var smart by remember {mutableStateOf(current?.optBoolean("smart") ?: false)}
        if(saved!=null) {
            if(current!=null) {
                val revision=current.str("revision")
                var reading by remember { mutableStateOf(false) }
                var result by remember(revision) { mutableStateOf(context.watchConfig("result")) }
                DisposableEffect(revision) {
                    val prefs=context.watchPrefs()
                    val listener=SharedPreferences.OnSharedPreferenceChangeListener {_,key->
                        if(key=="result" || key==null) result=context.watchConfig("result")
                    }
                    prefs.registerOnSharedPreferenceChangeListener(listener)
                    onDispose {prefs.unregisterOnSharedPreferenceChangeListener(listener)}
                }
                OutlinedButton({
                    d.runAction {
                        reading=true
                        val client=Api(origin(current.str("url")),current.str("id"),fingerprint=current.str("pin"))
                        try {
                            client.setToken(current.str("secret"))
                            val findings=scan(client,current)
                            if(context.watchConfig()?.str("revision")==revision) {
                                context.storeResult(findings)
                                result=context.watchConfig("result")
                            }
                        } finally {client.close();reading=false}
                    }
                },enabled=!d.busy) {Text(if(reading)"Prüfung läuft …" else "Jetzt prüfen")}
                result?.let {res->
                    Muted(java.util.Date(res.getLong("time")).toString())
                    Heading(res.str("summary"))
                    val findings=reportHealth(res).filtered(d.ignored).findings
                    for(item in findings.take(40)) AlertRow(d,item)
                    if(findings.size>40)Muted("Weitere Meldungen: ${findings.size-40}")
                    IgnoredList(d)
                } ?: Muted("Erste Prüfung steht aus.")
            }
            OutlinedButton({context.stopWatch();saved=null;secret="";show=false}) {Text("Abschalten und Token löschen")}
        }
        Muted("Ein Profil pro Gerät. Nur Lesetoken mit Audit-Rechten verwenden. Die App speichert ihn verschlüsselt und prüft auch nach Abmeldung etwa alle 15 Minuten, soweit Android und Netzwerk es zulassen.")
        Field("Token-ID · nutzer@pve!monitor",id){id=it}
        Field("Token-Geheimnis",secret,true){secret=it}
        Field("Backup-Storage · leer für Aus",store){store=it.trim()}
        if(store.isNotEmpty()) {
            Field("Gast-IDs mit Komma · leer für alle",ids){ids=it}
            Field("Maximales Backup-Alter in Stunden",hours){hours=it}
        }
        OptionRow("SMART prüfen",if(smart)"Ein" else "Aus"){smart=!smart}
        Muted("Ruhezeit außer bei kritischen Alarmen. Gleiche Stunden deaktivieren die Ruhezeit.")
        Field("Von · 0 bis 23 Uhr",from){from=it}
        Field("Bis · 0 bis 23 Uhr",to){to=it}
        Button({
            if(Build.VERSION.SDK_INT>=33 && !context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            d.runAction {
                require(from.toIntOrNull() in 0..23 && to.toIntOrNull() in 0..23) {"Stunden von 0 bis 23 eingeben"}
                require(store.isBlank() || (hours.toIntOrNull() in 1..87600 && (ids.isBlank() || ids.split(',').all {it.trim().toIntOrNull() in 100..999999999}))) {"Backup-Alter und Gast-IDs prüfen"}
                val key=secret.ifEmpty {current?.takeIf {it.str("id")==id && it.str("url")==api.host.toString() && it.str("pin")==api.fingerprint}?.str("secret").orEmpty()}
                require(key.isNotBlank()) {"Für diese Adresse und Token-ID das Geheimnis eingeben."}
                val pin=checkNotNull(api.fingerprint)
                val test=Api(api.host,id,fingerprint=pin)
                try {test.setToken(key);require(test.request("/cluster/resources").rows().isNotEmpty()) {"Keine Ressourcen sichtbar"}}
                finally {test.close()}
                if(api!==d.api)return@runAction
                val o=JSONObject().put("primary",d.primary).put("url",api.host.toString()).put("pin",pin).put("owner",api.user)
                    .put("id",id).put("secret",key).put("from",from.toInt()).put("to",to.toInt()).put("store",store)
                    .put("hours",hours.toIntOrNull() ?: 36).put("ids",ids).put("smart",smart).put("revision",java.util.UUID.randomUUID().toString())
                    .put("limits",encodeThresholds(mapOf("watch" to d.thresholds))).put("ignored",encodeIgnored(d.ignored))
                val auth=encrypted(o.toString())
                val job=JobInfo.Builder(WATCH,ComponentName(context,HealthService::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(900000L).setPersisted(true).build()
                context.stopWatch()
                context.watchPrefs().edit().putString("auth",auth).apply()
                if(context.getSystemService(JobScheduler::class.java).schedule(job)!=JobScheduler.RESULT_SUCCESS) {
                    context.stopWatch();error("Android konnte die Prüfung nicht planen.")
                }
                saved=o;secret="";show=false
            }
        },enabled=!d.busy) {Text(if(saved==null)"Prüfen und aktivieren" else "Prüfen und ersetzen")}
    }
}
