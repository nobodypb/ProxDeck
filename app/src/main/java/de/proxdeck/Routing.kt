package de.proxdeck

import android.net.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import org.json.*
import java.io.IOException
import javax.net.ssl.SSLException

internal fun Deck.onVpn():Boolean {
    val cm=app.getSystemService(ConnectivityManager::class.java)
    return cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)==true
}
internal fun failoverAllowed(e:Exception)=e is IOException && e !is SSLException && e.review()==null &&
    (e !is ApiError || e.code in listOf(502,503,504,596))

internal fun Deck.routeFor(p:Profile):List<String> {
    val primary=origin(p.address).toString()
    val key=profileScope(primary,p.user)
    val backup=alternates[key]?.takeIf { saved->profiles.any { it.user==p.user && origin(it.address).toString()==saved } && pin(saved)!=null }
    if(backup==null || pin(primary)==null)return listOf(primary)
    return if(key in preferVpn && onVpn())listOf(backup,primary) else listOf(primary,backup)
}

internal suspend fun Deck.newClient(profile:Profile,pin:String?):Api {
    val routes=routeFor(profile)
    if(routes.size==1)return Api(origin(profile.address),profile.user,fingerprint=pin)
    val first=Api(origin(routes.first()),profile.user,fingerprint=pin(routes.first()))
    try {
        first.request("/access/domains")
        return first
    } catch(e:Exception) {
        first.close()
        if(!failoverAllowed(e))throw e
        return Api(origin(routes.last()),profile.user,fingerprint=pin(routes.last()))
    }
}

@Composable internal fun ConnectionSettings(d:Deck) {
    var show by remember { mutableStateOf(false) }
    val api=checkNotNull(d.api)
    val primary=d.primary.ifBlank {api.host.toString()}
    val scope=profileScope(primary,api.user)
    val candidates=d.profiles.filter {it.user==api.user && d.pin(it.address)!=null}.map {origin(it.address).toString()}.distinct()-primary
    var pending by remember {mutableStateOf("")}
    Panel {
        OptionRow("Verbindung und Offline-Daten",api.host.toString()+if(d.onVpn())" · VPN" else ""){show=!show}
        if(show) {
            Muted("Primär · $primary")
            if(candidates.isEmpty()) Muted("Für eine Ausweichadresse zuerst einen weiteren Knoten desselben Clusters mit demselben Konto anmelden.")
            for(host in candidates) {
                val selected=d.alternates[scope]==host
                OptionRow(host,if(selected)"Verknüpft · Zum Entfernen antippen" else "Als Ausweichadresse verwenden") {
                    if(!selected) pending=host else {
                        d.alternates=d.alternates-scope;d.preferVpn=d.preferVpn-scope;d.save()
                    }
                }
            }
            if(d.alternates[scope]!=null) OptionRow("Bei VPN Ausweichadresse bevorzugen",if(scope in d.preferVpn)"Ein" else "Aus"){
                d.preferVpn=if(scope in d.preferVpn)d.preferVpn-scope else d.preferVpn+scope
                d.save()
            }
            Muted("Automatische Auswahl beim Login und bei Verbindungsfehlern im Dashboard. Aktive Shells und Webansichten bleiben an ihren Host gebunden.")
            OptionRow("Letzte Übersicht lokal behalten",if(scope in d.cacheProfiles)"Aktiv · auf dem Anmeldebildschirm sichtbar" else "Aus"){
                if(scope in d.cacheProfiles){ d.cacheProfiles=d.cacheProfiles-scope;d.app.watchCache(scope,null) }
                else d.cacheProfiles=d.cacheProfiles+scope
                d.save()
            }
        }
    }
    if(pending.isNotEmpty()) AlertDialog(onDismissRequest={pending=""},title={Text("Adressen verknüpfen?")},
        text={Text("Nur bestätigen, wenn $pending zu demselben Cluster wie $primary gehört. ProxDeck darf Anmeldedaten oder Sitzungstickets an beide geprüften Adressen senden.")},
        confirmButton={TextButton({d.alternates=d.alternates+(scope to pending);d.save();pending=""}){Text("Verknüpfen")}},
        dismissButton={TextButton({pending=""}){Text("Abbrechen")}})
}

internal fun android.content.Context.watchCache(scope:String,data:String?) {
    getSharedPreferences("offline",0).edit().putString(scope,data?.let {encrypted(it)}).apply()
}
internal fun snapshot(rows:List<JSONObject>,time:Long)=JSONObject().put("time",time)
    .put("rows",JSONArray(rows.map {r->JSONObject().apply {
        for(k in listOf("type","node","status","name","vmid","storage","cpu","mem","maxmem","disk","maxdisk"))
            if(!r.isNull(k)) put(k,r.get(k))
    }})).toString()

@Composable internal fun Offline(d:Deck,p:Profile) {
    val scope=remember(p) {runCatching {profileScope(origin(p.address).toString(),p.user)}.getOrNull()} ?: return
    if(scope !in d.cacheProfiles)return
    var open by remember(scope) {mutableStateOf(false)}
    val data=remember(scope) {runCatching { d.app.getSharedPreferences("offline",0).getString(scope,null)?.let { JSONObject(decrypted(it)) } }.getOrNull()} ?: return
    TextButton({open=true}) {Text("Offline-Übersicht · letzter Stand")}
    if(open)AlertDialog(onDismissRequest={open=false},title={Heading("Offline · nur Lesen")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("${p.address} · ${java.util.Date(data.getLong("time"))}")
            data.getJSONArray("rows").rows().forEach {r->
                HorizontalDivider()
                Text(r.title()+" · "+r.str("status").statusLabel())
                Muted(listOf("mem","disk").mapNotNull {key->r.ratio(key)?.let {key+" %.0f %%".format(it*100)}}.joinToString(" · "))
            }
        }
    },confirmButton={TextButton({open=false}){Text("Schließen")}})
}
