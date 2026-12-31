package de.proxdeck

import org.json.JSONArray
import org.json.JSONObject

// Component lengths keep guest-controlled names, paths and task IDs unambiguous.
internal fun alertKey(vararg parts:String)=parts.joinToString("") {"${it.length}:$it"}

internal data class IgnoredAlert(val key:String,val level:Severity,val label:String,val until:Long=0) {
    fun active(now:Long)=until==0L || until>now
}

internal fun Finding.ignoreKey()=alertKey(resource.orEmpty(),condition.ifBlank {title},level.name)
internal fun Finding.ignoreRule()=IgnoredAlert(ignoreKey(),level,title,expires)
internal fun Health.filtered(rules:List<IgnoredAlert>,now:Long=System.currentTimeMillis()):Health {
    if(rules.isEmpty())return this
    val keys=rules.filter {it.active(now)}.mapTo(hashSetOf()) {it.key}
    val visible=findings.filterNot {it.ignoreKey() in keys}
    return copy(findings=visible,hiddenCount=hiddenCount+findings.size-visible.size)
}

internal fun encodeIgnored(rules:List<IgnoredAlert>)=JSONArray(rules.map {
    JSONObject().put("key",it.key).put("level",it.level.name).put("label",it.label).put("until",it.until)
})
internal fun decodeIgnored(rows:JSONArray?,now:Long=System.currentTimeMillis()):List<IgnoredAlert> =
    (0 until (rows?.length() ?: 0)).mapNotNull {i->
        val r=rows?.optJSONObject(i) ?: return@mapNotNull null
        val level=Severity.entries.firstOrNull {it.name==r.str("level")} ?: return@mapNotNull null
        IgnoredAlert(r.str("key"),level,r.str("label"),r.optLong("until")).takeIf {
            it.key.isNotBlank() && it.label.isNotBlank() && it.active(now)
        }
    }.distinctBy {it.key}

internal fun Health.watchSummary()=listOfNotNull(
    summary.takeIf {it.isNotBlank()},
    if(hiddenCount>0)"$hiddenCount ignoriert" else null
).joinToString(" · ").ifBlank {"Keine Auffälligkeiten"}

internal fun reportRows(findings:List<Finding>)=JSONArray(findings.map {f->
    JSONObject().put("level",f.level.name).put("title",f.title).put("detail",f.detail)
        .put("resource",f.resource).put("condition",f.condition).put("expires",f.expires)
})
internal fun reportHealth(report:JSONObject)=Health(report.optJSONArray("findings").rows().map {
    Finding(Severity.valueOf(it.getString("level")),it.str("title"),it.str("detail"),
        it.str("resource").ifBlank {null},condition=it.str("condition"),expires=it.optLong("expires"))
},wallTime=report.optLong("time"))

internal fun diskAlerts(node:JSONObject,disk:JSONObject,limits:Limits,data:JSONObject=disk):List<Finding> =
    diskFindings(data,limits).map {
        val path=disk.str("devpath")
        it.copy(resource=node.str("id"),title="${node.node} · $path · ${it.title}",
            condition=alertKey("drive",path,disk.str("serial"),it.condition.ifEmpty {it.title}))
    }
