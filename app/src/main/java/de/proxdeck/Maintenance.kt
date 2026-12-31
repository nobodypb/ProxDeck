package de.proxdeck

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import org.json.JSONObject

internal data class Plan(val surviving:Int,val votesNeeded:Int?,val spare:Long?,val required:Long?,
    val threads:Int?,val assigned:Int?,val targets:Map<String,String>,val guests:List<JSONObject>)

internal fun simulate(node:String,all:List<JSONObject>,cluster:List<JSONObject>):Plan {
    val others=all.filter {it.kind=="node" && it.node!=node && it.str("status")=="online"}
    val members=cluster.filter {it.kind=="node"}
    val total=cluster.firstOrNull {it.kind=="cluster"}?.optInt("nodes") ?: 0
    val majority=if(total>1 && members.size==total && members.any {it.str("name")==node})total/2+1 else null
    val free=others.associate {it.node to (it.optLong("maxmem")-it.optLong("mem")).coerceAtLeast(0)}.toMutableMap()
    val available=free.values.sum().takeIf {others.all { it.optLong("maxmem")>0 && it.optLong("mem",-1)>=0 }}
    val current=all.filter { it.guest && !it.flag("template") && it.str("status") in listOf("running","paused") }
    val guests=current.filter {it.node==node}.sortedByDescending {it.optLong("maxmem")}
    val required=guests.sumOf {it.optLong("maxmem")}.takeIf {guests.all {it.optLong("maxmem")>0}}
    val targets=mutableMapOf<String,String>()
    if(available!=null && required!=null)for(r in guests) {
        val n=r.optLong("maxmem")
        val best=free.maxByOrNull {it.value} ?: break
        if(best.value>=n) {
            targets[r.str("id")]=best.key
            free[best.key]=best.value-n
        }
    }
    fun cores(items:List<JSONObject>)=items.sumOf {it.optInt("maxcpu")}.takeIf {items.all {it.optInt("maxcpu")>0}}
    return Plan(others.size,majority,available,required,cores(others),cores(current),targets,guests)
}

@Composable internal fun Maintenance(d:Deck,r:JSONObject) {
    var show by remember {mutableStateOf(false)}
    OptionRow("Ausfall simulieren","Restkapazität und Gäste vor der Wartung prüfen"){show=!show}
    if(!show)return
    val api=checkNotNull(d.api)
    val p=simulate(r.node,d.resources,d.cluster)
    val remaining=p.spare
    val need=p.required
    val enough=remaining!=null && need!=null && remaining>=need && p.targets.size==p.guests.size
    Fact("Online ohne ${r.node}",p.surviving.toString())
    Fact("Mehrheit",p.votesNeeded?.let {"$it Knoten bei gleicher Stimmenzahl"} ?: "Unbekannt")
    if(p.votesNeeded!=null && p.surviving<p.votesNeeded) WarningLine("Einfache Mehrheit würde fehlen.")
    Fact("Freier RAM",remaining?.let {sizeText(it.toDouble())} ?: "Unbekannt")
    Fact("Gastbedarf",need?.let {sizeText(it.toDouble())} ?: "Unbekannt")
    Fact("vCPU / Threads","${p.assigned ?: "?"} / ${p.threads ?: "?"}")
    if(!enough || p.surviving==0) WarningLine("Keine vollständige RAM-Zuordnung möglich.")
    Muted("Schätzung mit sichtbaren laufenden Gästen und maximalem RAM, ohne Reserve. QDevice, Stimmengewicht, HA-Regeln, CPU-Kompatibilität und Storage separat prüfen. Keine Quorum- oder Startgarantie.")
    var migration by remember {mutableStateOf<Pair<JSONObject,Action>?>(null)}
    p.guests.forEach {g->key(g.base) {
        val target=p.targets[g.str("id")]
        val vm=g.kind=="qemu"
        var inspect by remember {mutableStateOf(false)}
        OptionRow(g.title(),target?.let {"Zielvorschlag · $it"} ?: "Kein passendes Ziel ermittelt"){inspect=!inspect}
        if(inspect) {
            if(target!=null)Fetch(g.base to target,{
                migrationCheck(api,g,mapOf("target" to target,(if(vm)"online" else "restart") to "1"))
            }) {check->
                check.problems.forEach {WarningLine(it)}
                check.notes.forEach {Muted(it)}
                if(check.problems.isEmpty()) Muted("Keine Blockade in der Vorprüfung gemeldet.")
            }
            OutlinedButton({
                val action=actions(g,JSONObject()).first {it.path.endsWith("/migrate")}
                migration=g to action.copy(inputs=action.inputs.map {if(it.key=="target")it.copy(initial=target.orEmpty()) else it})
            }) {Text("Migration vorbereiten")}
        }
    }}
    migration?.let {(guest,a)->GuestEditor(d,guest,a,JSONObject()){migration=null}}
}

internal fun scrubCommand(name:String):String {
    require(name.matches(Regex("[a-zA-Z][a-zA-Z0-9._:-]*")))
    return "zpool scrub $name"
}

@Composable internal fun Pools(d:Deck,r:JSONObject) {
    val api=checkNotNull(d.api)
    var tab by remember {mutableStateOf("")}
    var version by remember {mutableIntStateOf(0)}
    var action by remember {mutableStateOf<Action?>(null)}
    Panel {
        OptionRow("Ceph und ZFS",if(tab.isEmpty())"Pools, Zustand und Scrub" else "Einklappen") {tab=if(tab.isEmpty())"zfs" else ""}
        if(tab.isEmpty())return@Panel
        Choices(tab,mapOf("zfs" to "ZFS","ceph" to "Ceph")){tab=it}
        val b=r.base
        if(tab=="zfs")Fetch("zfs" to version,{api.request("$b/disks/zfs").rows()}) {rows->
            if(rows.isEmpty())Muted("Keine sichtbaren ZFS-Pools")
            rows.forEach {pool->key(pool.str("name")) {
                val name=pool.str("name")
                var expand by remember {mutableStateOf(false)}
                OptionRow("$name · "+pool.str("health"),sizeText(pool.optDouble("free"))+" frei · Fragmentierung "+pool.str("frag")+" %"){expand=!expand}
                if(pool.str("health")!="ONLINE") WarningLine("Poolzustand prüfen · "+pool.str("health"))
                if(expand)Fetch(name to version,{api.request("$b/disks/zfs/${name.segment()}") as JSONObject}) {data->
                    for(k in listOf("scan","errors","status","action")) Fact(k,data.str(k))
                    data.optJSONArray("children").rows().forEach {Fact(it.str("name"),it.str("state"))}
                    if(runCatching {scrubCommand(name)}.isSuccess) OutlinedButton({
                        d.open(r);d.active?.suggestion=scrubCommand(name)
                    }) {Text("Scrub in Shell vorbereiten")}
                    Muted("Vor dem Einfügen prüfen. Enter startet den Scrub und erzeugt zusätzliche I/O-Last.")
                }
            }}
        } else {
            Fetch("ceph" to version,{
                try {api.request("/cluster/ceph/status") as JSONObject}
                catch(e:ApiError) {
                    if(e.code==500 && e.message.orEmpty().contains("binary not installed"))error("Ceph ist auf diesem Server nicht installiert.")
                    throw e
                }
            }) {s->
                val status=s.optJSONObject("health")
                val label=status?.str("status").orEmpty()
                if(label=="HEALTH_OK") StatusLabel(label) else WarningLine(label.ifBlank {"Ceph-Zustand unbekannt"})
                status?.optJSONObject("checks")?.let {checks->for(k in checks.keys())Fact(k,checks.optJSONObject(k)?.optJSONObject("summary")?.str("message") ?: k)}
                Fact("Monitore",s.str("quorum_names"))
                Fact("PGs",s.optJSONObject("pgmap")?.str("num_pgs").orEmpty())
                Fetch("pools" to version,{api.request("$b/ceph/pool").rows()}) {pools->
                    for(pool in pools) Fact(pool.str("pool_name"),sizeText(pool.optDouble("bytes_used"))+" · PG "+pool.str("pg_num"))
                }
                Reports(d,listOf("OSD-Baum" to "$b/ceph/osd"))
                var id by remember {mutableStateOf("")}
                Field("OSD-ID für Scrub",id){id=it}
                if(id.toIntOrNull() in 0..999999) Strip {
                    for(deep in listOf(false,true)) {
                        val label=if(deep)"Deep Scrub" else "Scrub"
                        OutlinedButton({ action=Action(label,"$b/ceph/osd/${id.toInt()}/scrub",fixed=mapOf("deep" to if(deep)"1" else "0"),target="OSD $id · Erhöhte I/O-Last möglich.") }){Text(label)}
                    }
                }
            }
        }
        TextButton({version++}) {Text("Aktualisieren")}
    }
    action?.let {Confirm(d,it,r.title()){action=null;version++}}
}
