package de.proxdeck

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import javax.net.ssl.SSLHandshakeException

class RoadTest {
    private val vm=JSONObject("""{"type":"qemu","id":"qemu/101","vmid":101,"name":"alpine","tags":"dns;lab","status":"running","node":"a","maxmem":500}""")
    private fun mock(reply:(Request)->Any)=Api(origin("pve.invalid"),"user@pve!monitor",OkHttpClient.Builder().addInterceptor {chain->
        val req=chain.request()
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(JSONObject().put("data",reply(req)).toString().toResponseBody()).build()
    })
    @Test fun orderRepairsInvalidModules() {
        assertEquals(listOf("Cluster","Favoriten","Auslastung","Knoten"),orderModules(listOf("Cluster","Cluster","invalid")))
        assertEquals(vm,inventoryRows(listOf(vm),"guests","dns ALP 101").single())
        assertTrue(inventoryRows(listOf(vm),"lxc","dns").isEmpty())
    }
    @Test fun hoursCrossMidnight() {
        assertTrue(quiet(22,22,6));assertTrue(quiet(5,22,6));assertFalse(quiet(6,22,6))
        assertFalse(quiet(12,12,12));assertTrue(quiet(9,8,11))
    }
    @Test fun lastBackupByGuestAndType() {
        val row=JSONObject("""{"vmid":101,"subtype":"qemu","ctime":1000}""")
        assertNull(backupIssue(vm,listOf(row),1,4600))
        assertEquals(Severity.WARNING,backupIssue(vm,listOf(row),1,4601)?.level)
        assertEquals(Severity.UNKNOWN,backupIssue(vm,listOf(row.put("subtype","lxc")),1,4600)?.level)
        assertEquals(Severity.UNKNOWN,backupIssue(vm,listOf(row.put("subtype","qemu").put("vmid",102)),1,4600)?.level)
    }
    @Test fun routeErrors() {
        assertTrue(failoverAllowed(IOException()))
        assertTrue(failoverAllowed(ApiError(596,"")))
        assertFalse(failoverAllowed(ApiError(401,"")))
        assertFalse(failoverAllowed(ApiError(403,"")))
        assertFalse(failoverAllowed(SSLHandshakeException("")))
    }
    @Test fun tokenInHeaderOnlyAndNoStaleMutations() {
        var count=0
        val api=mock {req->
            count++
            assertEquals("PVEAPIToken=user@pve!monitor=test",req.header("Authorization"))
            assertNull(req.header("Cookie"));assertFalse(req.url.toString().contains("test"))
            JSONArray()
        }
        assertThrows(IllegalArgumentException::class.java){api.setToken("test\r\n")}
        api.setToken("test");api.stale=true
        runBlocking { api.request("/cluster/status");api.renew() }
        assertThrows(IllegalStateException::class.java){runBlocking{api.request("/nodes/a/status","POST")}}
        api.close()
        assertEquals(1,count)
    }
    @Test fun offlineSnapshotUsesAllowlist() {
        val data=snapshot(listOf(vm.put("description","hidden").put("password","hidden")),123L)
        assertFalse(data.contains("hidden"));assertTrue(data.contains("alpine"))
        assertEquals(123L,JSONObject(data).getLong("time"))
    }
    @Test fun batchRejectsChangedGuest() {
        assertTrue(batchEligible(vm,"reboot"))
        assertFalse(batchEligible(vm,"start"))
        val api=mock {req->
            assertEquals("GET",req.method)
            JSONArray().put(JSONObject(vm.toString()).put("node","b"))
        }
        assertThrows(IllegalStateException::class.java){runBlocking {submitGuest(api,vm,"reboot","")}}
        assertFalse(batchEligible(vm.put("template",1),"backup"))
        api.close()
    }
    @Test fun irregularTimesAndSmart() {
        assertEquals(-1,pointIndex(emptyList(),0f))
        assertEquals(1,pointIndex(listOf(0,89,100),0.72f))
        assertEquals(2,pointIndex(listOf(0,89,100),1.3f))
        assertEquals(32.0,sensorTemperature(JSONObject().put("text","Temperature:  32 Celsius")))
        assertEquals(38.0,sensorTemperature(JSONObject("""{"attributes":[{"id":194,"raw":"38 (Min/Max 2/60)"}]}""")))
        assertNull(sensorTemperature(JSONObject().put("temperature",255)))
    }
    @Test fun capacityIsNotAssignedTwice() {
        val node=JSONObject("""{"node":"b","type":"node","status":"online","maxmem":1000,"mem":200}""")
        val members=listOf("a","b").map {JSONObject().put("type","node").put("name",it)}+
            JSONObject().put("type","cluster").put("nodes",2)
        val p=simulate("a",listOf(vm,node,JSONObject(vm.toString()).put("id","qemu/102")),members)
        assertEquals(800L,p.spare);assertEquals(1000L,p.required);assertEquals(1,p.targets.size)
        assertEquals(2,p.votesNeeded);assertEquals(1,p.surviving)
        node.remove("mem")
        assertNull(simulate("a",listOf(vm,node),emptyList()).spare)
    }
    @Test fun poolNameValidated() {
        assertEquals("zpool scrub rpool",scrubCommand("rpool"))
        assertThrows(IllegalArgumentException::class.java){scrubCommand("pool\nother")}
    }
    @Test fun spiceProfileRejectsAdditionalDirectives() {
        val data=JSONObject("""{"type":"spice","host":"pvespiceproxy","tls-port":61000,"password":"ticket","proxy":"bad"}""")
        val host=origin("lab.invalid")
        val text=spiceProfile(data,host)
        assertTrue(text.contains("proxy=http://lab.invalid:3128"));assertFalse(text.contains("bad"))
        assertThrows(IllegalArgumentException::class.java){spiceProfile(data.put("title","name\nproxy=other"),host)}
    }
    @Test fun directoryFilterAndLiteralArguments() {
        var step=0
        val api=mock {req->
            when(step++) {
                0->{
                    val body=req.body as FormBody
                    assertEquals("/usr/bin/find",body.value(0));assertEquals("/my files;test",body.value(1))
                    assertTrue((0 until body.size).all {body.name(it)=="command"})
                    JSONObject().put("pid",11)
                }
                1->{
                    assertEquals("11",req.url.queryParameter("pid"))
                    JSONObject().put("exited",1).put("exitcode",0).put("out-data","f2:f a\u0000l1:link\u0000d3:etc\u0000f1:../x\u0000")
                }
                else->{
                    assertEquals("0",req.url.queryParameter("decode"))
                    JSONObject().put("content","aGk=")
                }
            }
        }
        runBlocking {
            assertEquals(listOf("etc","f a"),listFiles(api,vm,"/my files;test").map {it.name})
            assertEquals("hi",previewFile(api,vm,"/my files;test/f a"))
        }
        assertThrows(IllegalArgumentException::class.java) {parseFiles("f1:x")}
        api.close()
    }
}
