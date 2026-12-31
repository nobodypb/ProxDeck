package de.proxdeck

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PbsTest {
    private val seen=mutableListOf<Request>()
    private fun client(vararg responses:String,user:String="lab@pbs"):Api {
        val b=OkHttpClient.Builder().addInterceptor {chain->
            val req=chain.request()
            val body=responses[seen.size]
            seen.add(req)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"data":$body}""".toResponseBody()).build()
        }
        return Api(backupOrigin("pbs.invalid"),user,b,pbs=true)
    }
    private fun form(index:Int)=(seen[index].body as FormBody).run {(0 until size).associate {name(it) to value(it)}}

    @Test fun loginAndIsolation() {
        assertEquals(8007,backupOrigin("pbs.invalid").port)
        assertEquals(8006,origin("pbs.invalid").port)
        assertEquals(443,backupOrigin("pbs.invalid:443").port)
        assertTrue(runCatching {backupOrigin("http://pbs.invalid")}.isFailure)
        val api=client("""{"ticket":"PBS:!tfa!example"}""","""{"ticket":"PBS:lab@pbs:a+b/c=","CSRFPreventionToken":"csrf"}""","null")
        try {
            runBlocking {
                api.login("test","123456")
                api.request("/demo","PUT",mapOf("x" to "a"))
            }
            assertEquals("totp:123456",form(1)["password"])
            assertEquals("PBS:!tfa!example",form(1)["tfa-challenge"])
            assertEquals("PBSAuthCookie=PBS%3Alab%40pbs%3Aa%2Bb%2Fc%3D",seen.last().header("Cookie"))
            assertEquals("csrf",seen.last().header("CSRFPreventionToken"))
        } finally {api.close()}
    }

    @Test fun pbsTokenAndDryRun() {
        val api=client("""[{"keep":true,"backup-time":11}]""",user="lab@pbs!read")
        val group=BackupPath("data","one/two","vm","123")
        try {
            api.setToken("secret")
            assertTrue(runBlocking {group.preview(api,2)}.single().getBoolean("keep"))
            assertEquals("PBSAPIToken=lab@pbs!read:secret",seen.single().header("Authorization"))
            assertNull(seen.single().header("Cookie"))
            assertEquals("/api2/json/admin/datastore/data/prune",seen.single().url.encodedPath)
            assertEquals("1",form(0)["dry-run"])
            assertEquals("one/two",form(0)["ns"])
            assertEquals("2",form(0)["keep-last"])
            assertTrue(runCatching {runBlocking {group.preview(api,0)}}.isFailure)
            assertTrue(runCatching {runBlocking {group.change(api,BackupAction.Verify)}}.isFailure)
            assertEquals(1,seen.size)
        } finally {api.close()}
    }

    @Test fun protectAndVerifyOnlyOneSnapshot() {
        val api=client("null","null","\"UPID:test\"")
        val path=BackupPath("data","","host","lab",12)
        try {
            runBlocking {
                path.change(api,BackupAction.Protect)
                path.change(api,BackupAction.Release)
                assertEquals("UPID:test",path.change(api,BackupAction.Verify))
            }
            assertEquals("1",form(0)["protected"])
            assertEquals("0",form(1)["protected"])
            assertEquals("0",form(2)["ignore-verified"])
            for(i in 0..2) {
                assertEquals("12",form(i)["backup-time"])
                assertFalse(form(i).containsKey("ns"))
            }
        } finally {api.close()}
    }
}
