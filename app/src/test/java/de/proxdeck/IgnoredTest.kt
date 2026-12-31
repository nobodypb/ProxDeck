package de.proxdeck

import org.json.*
import org.junit.Assert.*
import org.junit.Test

class IgnoredTest {
    private val vm=JSONObject("""{"type":"qemu","vmid":42,"node":"one","id":"qemu/42","status":"running"}""")
    private val node=JSONObject("""{"type":"node","node":"one","id":"node/one","status":"online","disk":86,"maxdisk":100,"cpu":0.1,"mem":30,"maxmem":100}""")
    private val cluster=listOf(JSONObject("""{"type":"cluster","quorate":1}"""))

    @Test fun changingMeasurementsAndEscalation() {
        fun read(used:Int)=HealthTracker().sample(listOf(node.put("disk",used)),cluster,emptyList(),10,100)
        val rules=listOf(read(86).findings.single().ignoreRule())
        val silent=read(93).filtered(rules)
        assertTrue(silent.byResource.isEmpty())
        assertEquals("1 ignoriert",silent.watchSummary())
        assertEquals(Severity.CRITICAL,read(95).filtered(rules).findings.single().level)
        assertEquals("1 Warnung",read(86).filtered(emptyList()).summary)
        assertNotEquals(profileScope("a","u"),profileScope("a","v"))
    }

    @Test fun mountAndGuestIsolation() {
        fun read(mount:String,used:Long)=spaceFindings(vm,SpaceResult(listOf(Space(mount,used,100))),Thresholds()).single()
        val rules=listOf(read("/",87).ignoreRule())
        assertTrue(Health(listOf(read("/",90))).filtered(rules).findings.isEmpty())
        val other=listOf(read("/data",87),read("/",95),read("/",87).copy(resource="qemu/43"))
        assertEquals(other,Health(other).filtered(rules).findings)
    }

    @Test fun taskIsSpecificAndExpires() {
        fun read(id:String)=HealthTracker().sample(listOf(node.put("disk",1)),cluster,listOf(
            JSONObject().put("type","vzdump").put("node","one").put("endtime",100).put("status","failed")
                .put("upid","UPID:one:$id:")),10,105000)
        val rules=listOf(read("a").findings.single().ignoreRule())
        assertTrue(read("a").filtered(rules,105000).findings.isEmpty())
        assertEquals(1,read("b").filtered(rules,105000).findings.size)
        assertTrue(decodeIgnored(encodeIgnored(rules),86500000).isEmpty())
    }

    @Test fun backgroundRoundTripAndRestore() {
        val raw=Finding(Severity.UNKNOWN,"SMART fehlt","Keine Daten","node/one",condition="smart")
        val rules=listOf(raw.ignoreRule())
        val restored=decodeIgnored(JSONArray(encodeIgnored(rules).toString()))
        assertEquals(rules,restored)
        val report=JSONObject().put("time",1234).put("findings",reportRows(listOf(raw)))
        val h=reportHealth(JSONObject(report.toString()))
        assertEquals("1 ignoriert",h.filtered(restored).watchSummary())
        assertEquals(1234L,h.filtered(restored).wallTime)
        assertEquals(listOf(raw),h.filtered(emptyList()).findings)
        assertTrue(decodeIgnored(JSONArray("[null,{},1]")).isEmpty())
    }

    @Test fun diskIdentityIncludesHardwareAndCondition() {
        fun read(path:String,serial:String,wear:Int)=diskAlerts(node,JSONObject().put("devpath",path)
            .put("serial",serial).put("health","UNKNOWN").put("wearout",wear),Metric.WEAR.defaults)
        val rules=listOf(read("/dev/sda","a",19).last().ignoreRule())
        assertEquals(1,Health(read("/dev/sda","a",17)).filtered(rules).findings.size)
        assertEquals(2,Health(read("/dev/sdb","a",17)).filtered(rules).findings.size)
        assertEquals(2,Health(read("/dev/sda","b",17)).filtered(rules).findings.size)
        assertEquals(2,Health(read("/dev/sda","a",2)).filtered(rules).findings.size)
    }
}
