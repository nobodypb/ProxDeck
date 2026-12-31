package de.proxdeck

import org.json.JSONObject

internal data class Limits(val warning:Int?,val critical:Int?) {
    init {
        require(warning==null || warning in 1..100)
        require(critical==null || critical in 1..100)
        require(warning==null || critical==null || warning<critical)
    }
    fun level(ratio:Double):Severity?=when {
        !ratio.isFinite() -> null
        critical!=null && ratio>=critical/100.0 -> Severity.CRITICAL
        warning!=null && ratio>=warning/100.0 -> Severity.WARNING
        else -> null
    }
}

internal enum class Metric(val label:String,val defaults:Limits) {
    CPU("CPU",Limits(90,null)), RAM("Arbeitsspeicher",Limits(90,null)),
    DISK("Speicherbelegung",Limits(85,95)), WEAR("SSD-Verschleiß",Limits(80,95))
}

internal fun metricsFor(kind:String)=when(kind) {
    "node","" -> Metric.entries.toList()
    "qemu" -> listOf(Metric.CPU,Metric.RAM)
    "lxc" -> listOf(Metric.CPU,Metric.RAM,Metric.DISK)
    "storage" -> listOf(Metric.DISK)
    else -> emptyList()
}

internal data class LimitInput(val warn:String,val critical:String) {
    constructor(l:Limits):this(l.warning?.toString().orEmpty(),l.critical?.toString().orEmpty())
    fun parsed():Limits? {
        fun valid(s:String)=s.isEmpty() || s.toIntOrNull() in 1..100
        if(!valid(warn) || !valid(critical)) return null
        return runCatching { Limits(warn.toIntOrNull(),critical.toIntOrNull()) }.getOrNull()
    }
}

// Empty ID is the profile default. Guest IDs remain stable across a migration.
internal data class Thresholds(val entries:Map<String,Map<Metric,Limits>> = emptyMap()) {
    fun get(id:String,m:Metric)=entries[id]?.get(m) ?: entries[""]?.get(m) ?: m.defaults
    fun updated(id:String,values:Map<Metric,Limits>)=Thresholds(
        if(values.isEmpty()) entries-id else entries+(id to values))
}

internal fun profileScope(server:String,user:String)="${server.length}:$server$user"

internal fun encodeThresholds(all:Map<String,Thresholds>)=JSONObject().apply {
    for((scope,profile) in all) put(scope,JSONObject().apply {
        for((id,metrics) in profile.entries) put(id,JSONObject().apply {
            for((m,v) in metrics) put(m.name,"${v.warning ?: 0}/${v.critical ?: 0}")
        })
    })
}

internal fun decodeThresholds(json:JSONObject?):Map<String,Thresholds> = buildMap {
    if(json==null) return@buildMap
    for(scope in json.keys()) {
        val profile=json.optJSONObject(scope) ?: continue
        var parsed=Thresholds()
        for(id in profile.keys()) {
            val row=profile.optJSONObject(id) ?: continue
            val metrics=mutableMapOf<Metric,Limits>()
            for(m in Metric.entries) {
                val parts=row.str(m.name).split('/')
                if(parts.size!=2 || parts.any {it.toIntOrNull() !in 0..100}) continue
                LimitInput(parts[0].removePrefix("0"),parts[1].removePrefix("0")).parsed()?.let { metrics[m]=it }
            }
            if(metrics.isNotEmpty()) parsed=parsed.updated(id,metrics)
        }
        if(parsed.entries.isNotEmpty()) put(scope,parsed)
    }
}
