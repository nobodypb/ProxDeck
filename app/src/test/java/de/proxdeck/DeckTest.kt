package de.proxdeck

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DeckTest {
    @Test fun serverAddresses() {
        assertEquals("https://pve.local:8006/",origin("pve.local").toString())
        assertEquals(443,origin("https://server:443").port)
        assertEquals(8443,origin("[::1]:8443").port)
        for (invalid in listOf("http://server","https://user@server","server/pve","host?x=3"))
            assertThrows(IllegalArgumentException::class.java) { origin(invalid) }
    }
    @Test fun webIsolation() {
        val api=Api(origin("lab.example"),"user@pam")
        assertTrue(api.sameOrigin("https://lab.example:8006/?mobile=0"))
        assertFalse(api.sameOrigin("https://lab.example/"))
        assertFalse(api.sameOrigin("https://lab.example.attacker.invalid:8006/"))
        assertFalse(api.sameOrigin("file:///data/data"))
    }
    @Test fun terminalBytes() {
        assertEquals("0:5:ä€",String(frame("ä€".toByteArray())))
        val mods=ShellModifiers()
        mods.tap(4)
        mods.tap(2)
        assertEquals(6,mods.mask)
        mods.clearTransients()
        assertEquals(0,mods.mask)
        mods.hold(4)
        mods.tap(1)
        assertEquals(5,mods.mask)
        mods.clearTransients()
        assertTrue(mods.isCtrlActive())
        mods.tap(4)
        assertEquals(0,mods.mask)
    }
    @Test fun networkFields() {
        val raw="virtio=AA:00:11:22:33:44,bridge=vmbr0,tag=42,queues=4"
        val updated=updateProperty(updateProperty(raw,"bridge","vmbr1"),"tag","")
        assertEquals("virtio=AA:00:11:22:33:44,bridge=vmbr1,queues=4",updated)
        assertEquals("1",properties(updateProperty(updated,"firewall","1"))["firewall"])
        assertThrows(IllegalArgumentException::class.java) {updateProperty(raw,"bridge","bad,tag=4")}
    }
    @Test fun diagnosticsBoundedAndRedacted() {
        val log=LogBuffer(2)
        log.add("a")
        log.add("b")
        log.add("c")
        assertEquals("b\nc",log.snapshot())
        log.clear()
        assertEquals("",log.snapshot())
        assertEquals("NODE_API",operationName("/nodes/private/qemu/123/config"))
        assertEquals("HTTP_401",failureType(ApiError(401,"private")))
        assertEquals("TIMEOUT",failureType(java.net.SocketTimeoutException("private")))
        assertEquals("DNS",failureType(java.net.UnknownHostException("private")))
    }
    @Test fun paths() {
        val vm=JSONObject("""{"node":"pve-1","type":"qemu","vmid":123}""")
        assertEquals("/nodes/pve-1/qemu/123",vm.base)
        assertEquals("store%3Abackup%2Ffile", "store:backup/file".segment())
        assertTrue(actions(vm,JSONObject()).any { it.path==vm.base+"/status/shutdown" })
    }
    @Test fun creation() {
        val node=JSONObject("""{"node":"pve","type":"node"}""")
        val lxc=createGuest(node,false)
        assertEquals("/nodes/pve/lxc",lxc.path)
        assertEquals("1",lxc.fixed["unprivileged"])
        assertThrows(IllegalArgumentException::class.java) { lxc.params(emptyMap(),JSONObject()) }
        val vm=createGuest(node,true)
        val fields=vm.inputs.associate { it.key to it.initial }+mapOf("vmid" to "101","name" to "lab")
        assertEquals("local-lvm:32",vm.params(fields,JSONObject())["scsi0"])
    }
    @Test fun slotProtection() {
        val config=JSONObject("""{"net0":"virtio","digest":"v1"}""")
        val add=actions(JSONObject("""{"node":"n","type":"lxc","vmid":100}"""),config)
            .first { it.inputs.any { field -> field.key=="_key" } }
        fun params(slot:String)=add.params(mapOf("_key" to slot,"_value" to "name=eth1"),config)
        assertThrows(IllegalArgumentException::class.java) {params("net0")}
        assertThrows(IllegalArgumentException::class.java) {params("delete")}
        assertEquals("v1",params("net1")["digest"])
    }
    @Test fun ticketAndTotp() {
        val requests=mutableListOf<Request>()
        val api=Api(origin("lab.invalid"),"ops@pam",OkHttpClient.Builder().addInterceptor { chain ->
            val req=chain.request()
            requests.add(req)
            val payload=when(requests.size) {
                1 -> """{"ticket":"PVE:!tfa!challenge"}"""
                2 -> """{"ticket":"PVE:session","CSRFPreventionToken":"test-token"}"""
                else -> "null"
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"data":$payload}""".toResponseBody()).build()
        })
        runBlocking {
            api.login("example","123456")
            api.request("/cluster/status")
            api.request("/nodes/n/qemu/100/status/start","POST")
        }
        val form=Buffer().apply {requests[1].body!!.writeTo(this)}.readUtf8()
        assertTrue(form.contains("password=totp%3A123456"))
        assertTrue(form.contains("tfa-challenge=PVE%3A%21tfa%21challenge"))
        assertFalse(form.contains("example"))
        assertEquals("PVEAuthCookie=PVE:session",requests[2].header("Cookie"))
        assertNull(requests[2].header("CSRFPreventionToken"))
        assertEquals("test-token",requests[3].header("CSRFPreventionToken"))
    }

    @Test fun noChallengeTicketAsCookie() {
        val api=Api(origin("lab.example"),"ops@pam",OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"data":{"ticket":"PVE:!tfa!pending"}}""".toResponseBody()).build()
        })
        assertThrows(IllegalArgumentException::class.java) {runBlocking {api.login("example")}}
        assertThrows(IllegalStateException::class.java) {api.cookie}
    }
    @Test fun deniedOperation() {
        val api=Api(origin("lab.example"),"ops@pam",OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden")
                .body("""{"data":null}""".toResponseBody()).build()
        })
        val error=assertThrows(ApiError::class.java) {runBlocking {api.request("/cluster/status")}}
        assertEquals(403,error.code)
    }

    @Test fun exportedReportExcludesSecrets() = runBlocking {
        Diagnostics.clear()
        val path="/nodes/PRIVATE-node/qemu/101/config"
        var attempts=0
        val api=Api(origin("PRIVATE-server.invalid"),"PRIVATE-user@pam",OkHttpClient.Builder().addInterceptor { chain ->
            val req=chain.request()
            val payload=when (++attempts) {
                1 -> """{"ticket":"PVE:PRIVATE-ticket","CSRFPreventionToken":"PRIVATE-token"}"""
                2 -> throw java.net.SocketTimeoutException("PRIVATE-server.invalid PRIVATE-ticket")
                else -> """{"name":"PRIVATE-guest"}"""
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("PRIVATE-message")
                .body("""{"data":$payload}""".toResponseBody()).build()
        })
        try {
            api.login("PRIVATE-password")
            val result=runCatching {api.request(path,fields=mapOf("query" to "PRIVATE-param"))}
            assertTrue(result.exceptionOrNull() is java.net.SocketTimeoutException)
            api.request(path)
            val snapshot=Diagnostics.report()
            assertFalse(snapshot.contains("private",ignoreCase=true))
            assertTrue(snapshot.contains("POST AUTH HTTP_200"))
            assertTrue(snapshot.contains("GET NODE_API TIMEOUT"))
            assertTrue(snapshot.indexOf("GET NODE_API HTTP_200")>snapshot.indexOf("GET NODE_API TIMEOUT"))
            assertTrue(Diagnostics.clear())
            assertFalse(Diagnostics.report().contains("NODE_API"))
        } finally {api.close()}
    }

    @Test fun terminalLayoutOrder() {
        val original=orderedKeys(emptyList(),"/-~")
        assertEquals(listOf("ESC","/","|","-","HOME","↑","END","BLDO"),original.take(8))
        assertEquals(listOf("TAB","CTRL","ALT","←","↓","→","BLDU"),original.drop(8).take(7))
        val moved=swapKeys(original,"CTRL","/")
        assertEquals("/",moved[9])
        assertEquals(moved,orderedKeys(moved,"/-~"))
        val restored=orderedKeys(moved + "CTRL","-#")
        assertFalse("~" in restored)
        assertTrue("#" in restored)
        assertEquals(1,restored.count {it=="CTRL"})
        assertEquals(original,swapKeys(moved,"CTRL","/"))
    }
}
