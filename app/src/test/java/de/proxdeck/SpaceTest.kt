package de.proxdeck

import org.json.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody

class SpaceTest {
    private val vm=JSONObject("""{"type":"qemu","id":"qemu/181","node":"n","name":"srv","vmid":181,"status":"running","disk":0,"maxdisk":8000}""")
    private val data=JSONObject("""{"result":[
        {"mountpoint":"/","type":"ext4","total-bytes":10000,"used-bytes":9500},
        {"mountpoint":"/data","type":"xfs","total-bytes":500,"used-bytes":430},
        {"mountpoint":"/unknown","total-bytes":100},
        {"mountpoint":"/invalid","total-bytes":10,"used-bytes":11},
        {"mountpoint":"/dev","type":"tmpfs","total-bytes":100,"used-bytes":100}
    ]}""")
    @Test fun separateMeasurementsAndAlerts() {
        val fs=guestVolumes(data)
        assertEquals(2,fs.size)
        assertEquals(500L,fs.first().free)
        assertEquals(70L,fs.last().free)
        val results=spaceFindings(vm,SpaceResult(fs),Thresholds())
        assertEquals(listOf(Severity.CRITICAL,Severity.WARNING),results.map {it.level})
        assertTrue(results.last().title.contains("/data"))
        assertTrue(results.last().detail.contains("frei"))
        val custom=Thresholds().updated("qemu/181",mapOf(Metric.DISK to Limits(90,null)))
        assertEquals(Severity.WARNING,spaceFindings(vm,SpaceResult(fs),custom).single().level)
        assertEquals(Severity.UNKNOWN,spaceFindings(vm,SpaceResult(note="fehlend"),custom).single().level)
        assertTrue(spaceFindings(vm.put("status","stopped"),SpaceResult(fs),custom).isEmpty())
    }
    @Test fun apiAndDisabledChecks() {
        val api=Api(origin("n.invalid"),"user@pve",OkHttpClient.Builder().addInterceptor {c->
            val req=c.request()
            assertEquals("/api2/json/nodes/n/qemu/181/agent/get-fsinfo",req.url.encodedPath)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(JSONObject().put("data",data).toString().toResponseBody()).build()
        })
        try {
            val ct=JSONObject("""{"type":"lxc","node":"n","vmid":182,"id":"lxc/182","status":"running","disk":512,"maxdisk":2048}""")
            val targets=spaceTargets(listOf(vm,ct),Thresholds())
            assertEquals(listOf(vm),targets)
            assertTrue(spaceTargets(listOf(vm),Thresholds().updated("",mapOf(Metric.DISK to Limits(null,null)))).isEmpty())
            runBlocking {
                val map=checkSpaces(api,targets)
                assertEquals(500L,map.getValue(vm.base).volumes.first().free)
                assertEquals(1536L,readSpace(api,ct).volumes.single().free)
                assertTrue(readSpace(api,vm.put("status","stopped")).volumes.isEmpty())
            }
        } finally {api.close()}
    }
}
