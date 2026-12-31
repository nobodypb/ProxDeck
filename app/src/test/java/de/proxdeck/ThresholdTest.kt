package de.proxdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ThresholdTest {
    private val tracker=HealthTracker()
    private val cluster=listOf(JSONObject("""{"type":"cluster","quorate":1}"""))
    private val node=JSONObject("""{"type":"node","node":"a","id":"node/a","status":"online","disk":60,"maxdisk":100,"cpu":0.74,"mem":40,"maxmem":100}""")
    private val vm=JSONObject("""{"type":"qemu","vmid":42,"node":"a","id":"qemu/42","status":"running","cpu":0.74,"mem":40,"maxmem":100}""")
    private fun read(n:Int,config:Thresholds)=tracker.sample(listOf(node,vm),cluster,emptyList(),n*5000L,200000000,config).findings

    @Test fun inputOutOfRangeAndDisabled() {
        for(pair in listOf("0" to "70","97" to "97","90" to "89","a" to "","" to "101"))
            assertNull(LimitInput(pair.first,pair.second).parsed())
        assertNull(LimitInput("","").parsed()!!.level(1.0))
        assertEquals(Severity.CRITICAL,LimitInput("","100").parsed()!!.level(1.0))
        assertEquals(Severity.WARNING,LimitInput("1","").parsed()!!.level(.01))
        assertEquals(Severity.CRITICAL,Limits(15,29).level(.29))
    }

    @Test fun profileIsolationPersistenceAndDefaultMigration() {
        val scope=profileScope("https://a:8006/","admin@pve")
        val profile=Thresholds().updated("",mapOf(Metric.CPU to Limits(50,null)))
            .updated("qemu/42",mapOf(Metric.CPU to Limits(null,90),Metric.RAM to Limits(null,null)))
        val saved=mapOf(scope to profile)
        val restored=decodeThresholds(JSONObject(encodeThresholds(saved).toString()))
        assertEquals(saved,restored)
        assertFalse(restored.containsKey(profileScope("https://b:8006/","admin@pve")))
        assertFalse(restored.containsKey(profileScope("https://a:8006/","other@pve")))
        assertEquals(Thresholds(),profile.updated("",emptyMap()).updated("qemu/42",emptyMap()))
        assertTrue(decodeThresholds(null).isEmpty())
    }

    @Test fun invalidSettingsDoNotBreakOtherRules() {
        val json=JSONObject("""{"profile":{"node/a":{"CPU":"88/70","RAM":"80/90","DISK":"???","WEAR":"-1/0"}}}""")
        val config=decodeThresholds(json).getValue("profile")
        assertEquals(mapOf(Metric.RAM to Limits(80,90)),config.entries["node/a"])
    }

    @Test fun guestOverrideSurvivesMigrationAndInheritsOtherMetrics() {
        val profile=Thresholds().updated("",mapOf(Metric.CPU to Limits(70,90)))
            .updated("node/a",mapOf(Metric.CPU to Limits(null,null)))
            .updated("qemu/42",mapOf(Metric.RAM to Limits(60,null)))
        read(0,profile)
        read(1,profile)
        vm.put("node","b")
        assertEquals("qemu/42",read(2,profile).single().resource)
        assertEquals(Limits(60,null),profile.get("qemu/42",Metric.RAM))
        assertEquals(Metric.RAM.defaults,profile.get("node/a",Metric.RAM))
        assertEquals(Limits(70,90),profile.updated("node/a",emptyMap()).get("node/a",Metric.CPU))
    }

    @Test fun independentCriticalStreakAndRecovery() {
        val p=Thresholds().updated("node/a",mapOf(Metric.CPU to Limits(70,80)))
        read(0,p)
        read(1,p)
        node.put("cpu",.8)
        assertEquals(Severity.WARNING,read(2,p).single().level)
        assertEquals(Severity.WARNING,read(3,p).single().level)
        assertEquals(Severity.CRITICAL,read(4,p).single().level)
        node.put("cpu",.72)
        assertEquals(Severity.WARNING,read(5,p).single().level)
        assertTrue(read(6,p.updated("node/a",mapOf(Metric.CPU to Limits(71,80)))).isEmpty())
    }

    @Test fun diskWearAndExplicitErrorsAreIndependent() {
        val p=Thresholds().updated("node/a",mapOf(Metric.DISK to Limits(50,60)))
        assertEquals(Severity.CRITICAL,read(0,p).single().level)
        assertTrue(read(1,Thresholds()).isEmpty())
        val drive=JSONObject().put("health","PASSED").put("wearout",45)
        assertEquals(Severity.WARNING,diskFindings(drive,Limits(55,80)).single().level)
        assertTrue(diskFindings(drive,Limits(null,null)).isEmpty())
        drive.put("health","FAILED")
        assertEquals(Severity.CRITICAL,diskFindings(drive,Limits(null,null)).single().level)
    }

    @Test fun onlySupportedMetrics() {
        assertEquals(listOf(Metric.DISK),metricsFor("storage"))
        assertEquals(listOf(Metric.CPU,Metric.RAM,Metric.DISK),metricsFor("qemu"))
        assertEquals(listOf(Metric.CPU,Metric.RAM,Metric.DISK),metricsFor("lxc"))
        assertEquals(Metric.entries,metricsFor("node"))
    }
}
