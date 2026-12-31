package de.proxdeck

import org.json.JSONObject

internal enum class Severity(val label:String) {
    CRITICAL("Kritisch"), WARNING("Warnung"), UNKNOWN("Ungeklärt")
}

internal data class Finding(
    val level:Severity, val title:String, val detail:String,
    val resource:String?=null, val log:String?=null,
    val condition:String="", val expires:Long=0
)

internal const val STALE_MS=30_000L
internal data class Health(
    val findings:List<Finding> = emptyList(),
    val sampled:Long?=null,
    val wallTime:Long?=null,
    val hiddenCount:Int=0
) {
    val byResource=findings.filter { it.resource!=null }.groupBy { it.resource }
    fun stale(now:Long)=sampled!=null && now-sampled>=STALE_MS
    val summary=Severity.entries.mapNotNull { level ->
        val count=findings.count { it.level==level }
        when {
            count==0 -> null
            level==Severity.WARNING -> if(count==1) "1 Warnung" else "$count Warnungen"
            else -> "$count ${level.label.lowercase()}"
        }
    }.joinToString(" · ")
}

internal fun JSONObject.ratio(field:String):Double? {
    val used=optDouble(field)
    val max=optDouble("max$field")
    if(!used.isFinite() || !max.isFinite() || used<0 || max<=0) return null
    return (used/max).takeIf { it.isFinite() }
}

private fun percent(value:Double)="%.1f %%".format(value*100)

// Only consecutive, successful samples count. Each server session has its own tracker.
internal class HealthTracker {
    private var last:Long?=null
    private var streaks=emptyMap<String,Int>()
    fun reset() { last=null; streaks=emptyMap() }

    fun sample(resources:List<JSONObject>,cluster:List<JSONObject>?,tasks:List<JSONObject>?,
               elapsed:Long,wallTime:Long,thresholds:Thresholds=Thresholds()):Health {
        val issues=mutableListOf<Finding>()
        val next=mutableMapOf<String,Int>()
        val consecutive=last?.let { elapsed-it in 1 until STALE_MS }==true
        val nodes=resources.filter {it.kind=="node"}.associateBy {it.node}
        val offline=mutableSetOf<String>()
        val missing=mutableListOf<String>()
        if(nodes.isEmpty()) missing.add("keine Knoten sichtbar")
        if(cluster.isNullOrEmpty()) missing.add("Clusterstatus fehlt")
        if(tasks==null) missing.add("Tasks nicht sichtbar")
        val info=cluster.orEmpty().firstOrNull {it.kind=="cluster"}
        if(info!=null) when(info.str("quorate")) {
            "0","false" -> issues.add(Finding(Severity.CRITICAL,"Kein Quorum","Cluster nicht beschlussfähig. Knoten und Corosync prüfen."))
            "1","true" -> Unit
            else -> missing.add("Quorum unbekannt")
        }
        val members=cluster.orEmpty().filter {it.kind=="node"}
        if(info==null && (nodes.size>1 || members.size>1) && !cluster.isNullOrEmpty()) missing.add("Quorum unbekannt")
        members.filter {it.str("online") in listOf("0","false")}.forEach { offline.add(it.str("name")) }
        nodes.values.filter {it.str("status")=="offline"}.forEach { offline.add(it.node) }
        for(name in offline) {
            issues.add(Finding(Severity.CRITICAL,"$name · Offline","Knotenverbindung und Stromversorgung prüfen.",nodes[name]?.str("id")))
        }

        for(r in resources) {
            val node=r.kind=="node"
            val storage=r.kind=="storage"
            if(!node && !storage && !r.guest) continue
            val id=r.str("id")
            val title=if(r.guest) "${r.typeLabel()} ${r.title()}" else r.title()
            fun report(level:Severity,reason:String,detail:String,condition:String=reason) {
                issues.add(Finding(level,"$title · $reason",detail,id,condition=condition))
            }
            if(r.str("hastate")=="error") report(Severity.CRITICAL,"HA-Fehler","HA-Status und letzte Aktionen prüfen.")
            if(r.node in offline || r.flag("template")) continue
            val state=r.str("status")
            if(storage && (state=="disabled" || r.flag("disable"))) continue
            when {
                state in listOf("error","offline","unavailable","failed") ->
                    report(Severity.CRITICAL,if(storage)"Storage nicht verfügbar" else "Fehler","Proxmox meldet „$state“. Status und Tasks prüfen.")
                state.isBlank() || state=="unknown" ->
                    report(Severity.UNKNOWN,"Status unbekannt","Erreichbarkeit und Rechte prüfen.")
                else -> {
                    if(node && state!="online" || storage && state!="available" || r.guest && state!="running") continue
                    // QEMU disk usage in cluster/resources is not guest filesystem usage.
                    if(r.kind!="qemu") {
                        val disk=r.ratio("disk")
                        if(disk==null && (node || storage)) missing.add("$title · Disk")
                        if(disk!=null) thresholds.get(id,Metric.DISK).level(disk)?.let { severity ->
                            val label=if(node)"Systemdisk" else if(storage)"Storage" else "Root-Disk"
                            report(severity,
                                "$label ${percent(disk)}","${sizeText(r.optDouble("maxdisk")-r.optDouble("disk"))} frei. Belegung prüfen und Speicher freigeben.","disk")
                        }
                    }
                    if(storage) continue
                    fun load(metric:Metric,value:Double?) {
                        if(value==null) {
                            if(node) missing.add("$title · $metric")
                            return
                        }
                        val limits=thresholds.get(id,metric)
                        fun sustained(limit:Int?,level:Severity):Boolean {
                            if(limit==null || value<limit/100.0) return false
                            val key="$id/$metric/$level/$limit"
                            val n=if(consecutive) (streaks[key] ?: 0)+1 else 1
                            next[key]=n.coerceAtMost(3)
                            return n>=3
                        }
                        // Track both independently. A single spike cannot escalate an existing warning.
                        val warn=sustained(limits.warning,Severity.WARNING)
                        val critical=sustained(limits.critical,Severity.CRITICAL)
                        if(warn || critical) report(if(critical) Severity.CRITICAL else Severity.WARNING,
                            "$metric ${percent(value)}","Mindestens drei Messwerte in Folge ab ${if(critical) limits.critical else limits.warning} %. Verlauf prüfen.",metric.name)
                    }
                    load(Metric.CPU,r.optDouble("cpu").takeIf {it.isFinite() && it>=0})
                    load(Metric.RAM,r.ratio("mem"))
                }
            }
        }
        if(missing.isNotEmpty()) issues.add(Finding(Severity.UNKNOWN,"Daten unvollständig",
            missing.take(5).joinToString(" · ")+if(missing.size>5)" und ${missing.size-5} weitere" else "",
            condition=alertKey("missing",*missing.sorted().toTypedArray())))
        for(t in tasks.orEmpty().sortedByDescending {it.optLong("endtime")}) {
            val end=t.optLong("endtime")
            if(end<=0 || wallTime/1000-end !in 0L..86399L) continue
            val status=t.str("status").trim()
            if(status.isEmpty() || status in listOf("OK","running","stopped")) continue
            val warning=status.startsWith("WARNINGS",true)
            val name=if(t.kind=="vzdump")"Backup" else t.kind.ifBlank {"Task"}
            val target=listOf(t.node,t.str("id"),name).filter {it.isNotBlank()}.joinToString(" · ")
            val time=java.text.SimpleDateFormat("HH:mm",java.util.Locale.GERMANY).format(java.util.Date(end*1000))
            issues.add(Finding(Severity.WARNING,target+if(warning)" mit Warnung" else " fehlgeschlagen",
                "$time Uhr · ${status.take(160)}",log=taskPath(t.str("upid")),
                condition=alertKey("task",t.str("upid"),end.toString(),target),expires=(end+86400)*1000))
        }
        last=elapsed
        streaks=next
        return Health(issues.sortedBy {it.level},elapsed,wallTime)
    }
}

// PVE Diskmanage reports remaining endurance. Proxmox's disk grid subtracts
// this field from 100. NVMe Percentage Used may exceed the rated lifetime.
internal fun ssdWear(disk:JSONObject):Double? =
    disk.optDouble("wearout").takeIf {it.isFinite() && it in -155.0..100.0}?.let {100.0-it}

internal fun diskFindings(disk:JSONObject,limits:Limits=Metric.WEAR.defaults):List<Finding> = buildList {
    val status=disk.str("health").uppercase()
    when {
        status in listOf("FAILED","FAIL","FAILING","BAD","CRITICAL") || status.startsWith("FAILED!") ->
            add(Finding(Severity.CRITICAL,"SMART meldet $status","Backup prüfen und Laufwerk untersuchen."))
        status in listOf("","UNKNOWN","N/A") -> add(Finding(Severity.UNKNOWN,"SMART unbekannt","Kein Gesundheitswert verfügbar."))
        status !in listOf("PASSED","OK","HEALTHY") -> add(Finding(Severity.WARNING,"SMART · $status","Laufwerksdaten prüfen."))
    }
    val wear=ssdWear(disk) ?: return@buildList
    limits.level(wear/100)?.let { level -> add(Finding(level,
        "SSD-Verschleiß ${percent(wear/100)}","Ersatz einplanen und Backup prüfen.",condition="wear")) }
}
