package de.proxdeck

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class UpdateFeedTest {
    private val digest="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val abis=listOf("arm64-v8a","armeabi-v7a")
    private fun metadata()=JSONObject().apply {
        put("tag_name","v1.10.0")
        put("draft",false)
        put("prerelease",false)
        put("assets",JSONArray(listOf("universal","armeabi-v7a","arm64-v8a").map {abi->
            val file="ProxDeck-1.10.0-$abi.apk"
            JSONObject().put("name",file).put("size",3L).put("state","uploaded")
                .put("digest","sha256:$digest")
                .put("browser_download_url","https://github.com/nobodypb/ProxDeck/releases/download/v1.10.0/$file")
        }))
    }
    private fun read(json:JSONObject=metadata())=parseRelease(json.toString(),"1.9.1",abis)

    @Test fun comparesNumericVersionsAndIgnoresUnstableBuilds() {
        assertTrue(isNewer("1.10.0","1.9.1"))
        assertTrue(isNewer("2.0.0","1.99.99"))
        assertTrue(isNewer("1.10.11","1.10.9"))
        assertNull(parseRelease(metadata().toString(),"1.10.0",abis))
        assertNull(parseRelease(metadata().toString(),"1.11.0",abis))
        assertNull(read(metadata().put("prerelease",true)))
        assertNull(read(metadata().put("draft",true)))
        listOf("1.10.0","v1.10","v1.10.0-beta","v../2.0.0","v1.2.99999999999").forEach {
            assertThrows(UpdateProblem::class.java){read(metadata().put("tag_name",it))}
        }
    }

    @Test fun prefersDeviceOrderThenFallsBackToUniversal() {
        assertEquals("arm64-v8a",read()!!.abi)
        assertEquals("armeabi-v7a",parseRelease(metadata().toString(),"1.8.1",abis.reversed())!!.abi)
        assertEquals("universal",parseRelease(metadata().toString(),"1.8.1",listOf("x86"))!!.abi)
        assertThrows(UpdateProblem::class.java){read(metadata().put("assets",JSONArray()))}
        val partial=metadata()
        partial.getJSONArray("assets").getJSONObject(2).put("state","starter")
        assertEquals("armeabi-v7a",read(partial)!!.abi)
    }

    @Test fun rejectsBadAssetMetadata() {
        for((field,value) in listOf("size" to 0,"size" to 200000000,"digest" to "sha256:0",
            "digest" to JSONObject.NULL,"browser_download_url" to "https://github.com/other/app.apk")) {
            val obj=metadata()
            obj.getJSONArray("assets").getJSONObject(2).put(field,value)
            assertThrows(UpdateProblem::class.java){read(obj)}
        }
    }

    @Test fun rejectsUntrustedRedirects() {
        assertTrue(trustedUpdateUrl(RELEASE_API.toHttpUrl()))
        assertTrue(trustedUpdateUrl(read()!!.download.toHttpUrl()))
        assertTrue(trustedUpdateUrl("https://release-assets.githubusercontent.com/path".toHttpUrl()))
        listOf("http://github.com/","https://github.com.example.org/","https://github.com@other.org",
            "https://user@github.com","https://github.com:8006","https://127.0.0.1").forEach {
            assertFalse(trustedUpdateUrl(it.toHttpUrl()))
        }
    }

    @Test fun rejectsTruncatedOversizedAndChangedFiles() {
        val item=read()!!
        val output=ByteArrayOutputStream()
        var progress=0f
        verifyStream("abc".byteInputStream(),output,item){progress=it}
        assertEquals("abc",output.toString())
        assertEquals(1f,progress,0f)
        for(s in listOf("","ab","abcd","abd")) {
            assertThrows(UpdateProblem::class.java){verifyStream(s.byteInputStream(),null,item)}
        }
    }

    @Test fun requiresSamePackageAndSignerWithHigherCode() {
        val key=byteArrayOf(1,2,3)
        fun check(id:String="de.proxdeck",version:String="1.10.0",code:Long=28,signer:ByteArray?=key)=
            verifyIdentity(id,version,code,signer,"de.proxdeck","1.10.0",27,key.copyOf())
        check()
        assertThrows(UpdateProblem::class.java){check(id="de.proxdeck.debug")}
        assertThrows(UpdateProblem::class.java){check(version="1.9.1")}
        assertThrows(UpdateProblem::class.java){check(code=27)}
        assertThrows(UpdateProblem::class.java){check(code=10)}
        assertThrows(UpdateProblem::class.java){check(signer=null)}
        assertThrows(UpdateProblem::class.java){check(signer=byteArrayOf(4))}
    }

    @Test fun automaticChecksAreThrottledEvenOnFailure() {
        val now=1000000000L
        assertTrue(updateDue(now,0,0))
        assertFalse(updateDue(now,now-86399999,0))
        assertTrue(updateDue(now,now-86400000,now-86400000))
        assertFalse(updateDue(now,0,now-1799999))
        assertTrue(updateDue(now,0,now-1800000))
        assertTrue(updateDue(now,now+1,now+1))
    }
}
