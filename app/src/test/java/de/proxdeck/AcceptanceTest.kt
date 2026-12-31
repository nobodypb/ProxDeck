package de.proxdeck

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class AcceptanceTest {
    private fun local(reply:(Request)->String)=Api(origin("lab.invalid"),"user@pve",
        OkHttpClient.Builder().addInterceptor {chain->
            val req=chain.request()
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(reply(req).toResponseBody()).build()
        })

    @Test fun factorOnlyAfterChallenge() {
        for((method,code) in mapOf("recovery" to "abcd-1234","yubico" to "c".repeat(44))) {
            var step=0
            val api=local {req->
                assertEquals("/api2/json/access/ticket",req.url.encodedPath)
                val form=req.body as FormBody
                val fields=(0 until form.size).associate {form.name(it) to form.value(it)}
                if(step++==0) {
                    assertEquals("first",fields["password"])
                    """{"data":{"ticket":"PVE:!tfa!challenge"}}"""
                } else {
                    assertEquals("$method:$code",fields["password"])
                    assertEquals("PVE:!tfa!challenge",fields["tfa-challenge"])
                    """{"data":{"ticket":"PVE:session","CSRFPreventionToken":"test-token"}}"""
                }
            }
            runBlocking {api.loginWithFactor("first",code,method)}
            assertEquals(2,step)
            api.close()
        }
    }

    @Test fun networkChangesAreReadOutsideDataAndCheckedAgain() {
        val path="/nodes/n/network"
        val api=local {r->
            assertEquals("GET",r.method)
            assertEquals("/api2/json$path",r.url.encodedPath)
            """{"data":[{"iface":"vmbr1"}],"changes":"+vmbr1"}"""
        }
        runBlocking {
            assertEquals("vmbr1",api.request(path).rows().single().str("iface"))
            networkCommit("n",path,"+vmbr1",true).before(api,emptyMap())
        }
        assertThrows(IllegalArgumentException::class.java){
            runBlocking {networkCommit("n",path,"+vmbr2",false).before(api,emptyMap())}
        }
        api.close()
    }

    @Test fun liveMigrationWithLocalVolumes() {
        val r=JSONObject("""{"type":"qemu","node":"a","vmid":101}""")
        val api=local {req->
            if(req.url.encodedPath.endsWith("/nodes")) """{"data":[{"node":"b","status":"online"}]}"""
            else {
                assertEquals("b",req.url.queryParameter("target"))
                """{"data":{"running":1,"local_disks":[{"volid":"local-lvm:vm-101-disk-0"}]}}"""
            }
        }
        val fields=mapOf("target" to "b","online" to "1")
        runBlocking {
            assertTrue(migrationCheck(api,r,fields).problems.isNotEmpty())
            assertTrue(migrationCheck(api,r,fields+("with-local-disks" to "1")).problems.isEmpty())
        }
        assertThrows(IllegalArgumentException::class.java){runBlocking {migrationCheck(api,r,mapOf("target" to "a"))}}
        api.close()
    }

    @Test fun clusterJoinRechecksLocalGuests() {
        val join=clusterForm(true,"lab")
        val api=local {req->
            if(req.url.encodedPath.endsWith("/status")) """{"data":[{"type":"node","name":"lab"}]}"""
            else """{"data":[{"type":"lxc","vmid":105}]}"""
        }
        assertThrows(IllegalArgumentException::class.java){runBlocking {join.before(api,emptyMap())}}
        api.close()
    }
}
