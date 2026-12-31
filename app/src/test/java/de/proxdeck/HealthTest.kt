package de.proxdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HealthTest {
    private val tracker=HealthTracker()
    private val node=JSONObject("""{"type":"node","node":"one","id":"node/one","status":"online","disk":11,"maxdisk":100,"cpu":0.1,"mem":30,"maxmem":100}""")
    private val cluster=listOf(JSONObject("""{"type":"cluster","quorate":1}"""))
    private val vm=JSONObject("""{"type":"qemu","vmid":42,"node":"one","status":"running","id":"qemu/42","disk":100,"maxdisk":100}""")
    private val storage=JSONObject("""{"type":"storage","node":"one","storage":"local","id":"storage/one/local","status":"available","disk":85,"maxdisk":100}""")
    private fun read(elapsed:Long=0,all:List<JSONObject> = listOf(node),members:List<JSONObject>?=cluster,tasks:List<JSONObject>? = emptyList()) =
        tracker.sample(all,members,tasks,elapsed,200000000)

    @Test fun noFalsePositiveForGuestDiskOrStoppedVm() {
        assertTrue(read(all=listOf(node,vm)).findings.isEmpty())
        vm.put("status","stopped").put("mem",100).put("maxmem",100)
        repeat(4){assertTrue(read(it*5000L,listOf(node,vm)).findings.isEmpty())}
    }

    @Test fun clusterMemberOfflineOnlyReportedOnceAndNoDependentNoise() {
        val member=JSONObject("""{"type":"node","name":"one","online":0}""")
        node.put("status","offline")
        vm.put("status","unknown")
        val results=read(all=listOf(node,vm,storage),members=cluster+member)
        assertEquals(Severity.CRITICAL,results.findings.single().level)
        assertEquals("node/one",results.findings.single().resource)
    }

    @Test fun quorumAndHaComeFirst() {
        cluster[0].put("quorate",0)
        vm.put("hastate","error")
        val state=read(all=listOf(node,storage,vm))
        assertEquals("Kein Quorum",state.findings.first().title)
        assertEquals("2 kritisch · 1 Warnung",state.summary)
        assertEquals(Severity.CRITICAL,state.byResource["qemu/42"]!!.single().level)
    }

    @Test fun storageAndLxcThresholds() {
        fun state()=read(all=listOf(node,storage)).findings
        assertEquals(Severity.WARNING,state().single().level)
        storage.put("disk",95)
        assertEquals(Severity.CRITICAL,state().single().level)
        storage.put("status","disabled")
        assertTrue(state().isEmpty())
        storage.put("status","unknown")
        assertEquals(Severity.UNKNOWN,state().single().level)
        storage.put("status","unavailable")
        assertEquals(Severity.CRITICAL,state().single().level)
        vm.put("type","lxc")
        assertTrue(read(all=listOf(node,vm)).findings.single().title.contains("Root-Disk"))
    }

    @Test fun transientHighLoadGapsAndRecovery() {
        node.put("cpu",.9).put("mem",91)
        assertTrue(read().findings.isEmpty())
        assertTrue(read(5000).findings.isEmpty())
        assertTrue(read(35000).findings.isEmpty())
        assertTrue(read(40000).findings.isEmpty())
        assertEquals(2,read(45000).findings.size)
        tracker.reset()
        assertTrue(read(50000).findings.isEmpty())
        read(55000)
        node.put("cpu",.8)
        assertTrue(read(60000).findings.single().title.contains("RAM"))
        node.put("mem",70)
        assertTrue(read(65000).findings.isEmpty())
    }

    @Test fun missingDataAndFreshness() {
        node.put("maxmem",0).put("cpu","n/a")
        val h=read(members=null,tasks=null)
        assertEquals(Severity.UNKNOWN,h.findings.single().level)
        assertTrue(h.findings.single().detail.contains("RAM"))
        assertFalse(h.stale(29999))
        assertTrue(h.stale(30000))
        assertTrue(read(all=emptyList()).findings.isNotEmpty())
    }

    @Test fun recentCompletedTasksOnly() {
        fun task(end:Long,status:String)=JSONObject().put("type","vzdump").put("node","one").put("endtime",end)
            .put("status",status).put("upid","UPID:one:123:")
        val h=read(tasks=listOf(task(199900,"OK"),task(0,"pending"),task(113600,"error"),
            task(199500,"WARNINGS: 1"),task(199800,"disk full"),task(210000,"future")))
        assertEquals(2,h.findings.size)
        assertTrue(h.findings.first().title.contains("Backup fehlgeschlagen"))
        assertTrue(h.findings.last().title.contains("mit Warnung"))
        assertTrue(h.findings.first().log!!.startsWith("/nodes/one/tasks/"))
    }

    @Test fun pveReportsRemainingEndurance() {
        fun disk(v:Any)=JSONObject().put("health","PASSED").put("wearout",v)
        assertEquals(2.0,ssdWear(disk("98")))
        assertEquals(0.0,ssdWear(disk(100)))
        assertTrue(diskFindings(disk(98)).isEmpty())
        assertEquals(Severity.CRITICAL,diskFindings(disk(0)).single().level)
        assertEquals(101.0,ssdWear(disk(-1)))
        assertEquals(4.5,ssdWear(disk(95.5)))
        assertNull(ssdWear(disk("N/A")))
        assertNull(ssdWear(disk(101)))
        assertNull(ssdWear(JSONObject()))
    }

    @Test fun smartAndWear() {
        val disk=JSONObject().put("health","PASSED").put("wearout","N/A")
        assertTrue(diskFindings(disk).isEmpty())
        assertEquals(Severity.WARNING,diskFindings(disk.put("wearout",20)).single().level)
        assertEquals(Severity.CRITICAL,diskFindings(disk.put("wearout",5)).single().level)
        assertEquals(Severity.CRITICAL,diskFindings(disk.put("health","FAILED")).first().level)
    }
}
