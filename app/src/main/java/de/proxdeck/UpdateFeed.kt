package de.proxdeck

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal const val RELEASES_URL="https://github.com/nobodypb/ProxDeck/releases"
internal const val RELEASE_API="https://api.github.com/repos/nobodypb/ProxDeck/releases/latest"
private const val MAX_APK=100L*1024*1024
private const val MAX_METADATA=512*1024
private val architectures=setOf("arm64-v8a","armeabi-v7a","x86_64","x86")

internal class UpdateProblem(message:String):IOException(message)

internal fun updateDue(now:Long,lastSuccess:Long,lastAttempt:Long):Boolean {
    fun elapsed(time:Long,interval:Long)=time<=0 || now<time || now-time>=interval
    return elapsed(lastSuccess,TimeUnit.DAYS.toMillis(1)) && elapsed(lastAttempt,TimeUnit.MINUTES.toMillis(30))
}

private fun versionParts(version:String):List<Int> {
    if(!version.matches(Regex("""[0-9]{1,9}([.][0-9]{1,9}){2}""")))
        throw UpdateProblem("Die Versionsnummer ist ungültig.")
    return version.split('.').map {it.toInt()}
}

internal fun isNewer(version:String,installed:String):Boolean {
    val a=versionParts(version)
    val b=versionParts(installed)
    for(i in a.indices) if(a[i]!=b[i])return a[i]>b[i]
    return false
}

internal data class AppRelease(val version:String,val abi:String,val bytes:Long,val digest:String) {
    val name get()="ProxDeck-$version-$abi.apk"
    val download get()="$RELEASES_URL/download/v$version/$name"
    val page get()="$RELEASES_URL/tag/v$version"
}

// Use the repository and file name we expect, never an arbitrary URL supplied by a release.
internal fun parseRelease(json:String,installed:String,abis:List<String>):AppRelease? {
    val release=JSONObject(json)
    if(release.getBoolean("draft") || release.getBoolean("prerelease"))return null
    val tag=release.getString("tag_name")
    if(!tag.startsWith("v"))throw UpdateProblem("Unbekanntes Release-Format.")
    val version=tag.drop(1)
    if(!isNewer(version,installed))return null
    val files=release.getJSONArray("assets")
    for(abi in abis.filter {it in architectures }+"universal") {
        val name="ProxDeck-$version-$abi.apk"
        val file=(0 until files.length()).mapNotNull {files.optJSONObject(it)}
            .firstOrNull {it.optString("name")==name && it.optString("state")=="uploaded"} ?: continue
        val digest=file.optString("digest")
        val bytes=file.optLong("size")
        if(!digest.matches(Regex("sha256:[0-9a-f]{64}")) || bytes !in 1..MAX_APK)
            throw UpdateProblem("GitHub liefert keine gültige Prüfsumme oder Dateigröße.")
        val result=AppRelease(version,abi,bytes,digest.removePrefix("sha256:"))
        if(file.getString("browser_download_url")!=result.download)
            throw UpdateProblem("Unerwartete Downloadadresse.")
        return result
    }
    throw UpdateProblem("Für dieses Gerät ist noch keine passende APK verfügbar.")
}

internal fun trustedUpdateUrl(url:HttpUrl):Boolean =
    url.isHttps && url.port==443 && url.username.isEmpty() && url.password.isEmpty() &&
        url.host in setOf("api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com")

internal fun verifyStream(input:InputStream,output:OutputStream?,release:AppRelease,progress:(Float)->Unit={}) {
    val hash=MessageDigest.getInstance("SHA-256")
    val buffer=ByteArray(32768)
    var total=0L
    while(true) {
        val n=input.read(buffer)
        if(n<0)break
        total+=n
        if(total>release.bytes)throw UpdateProblem("Die APK ist größer als angekündigt.")
        hash.update(buffer,0,n)
        output?.write(buffer,0,n)
        progress(total.toFloat()/release.bytes)
    }
    if(total!=release.bytes)throw UpdateProblem("Download unvollständig. Bitte erneut versuchen.")
    val digest=hash.digest().joinToString("") {"%02x".format(it)}
    if(digest!=release.digest)throw UpdateProblem("Prüfsumme falsch. Die APK wurde verworfen.")
}

internal fun verifyIdentity(id:String,version:String?,code:Long,signer:ByteArray?,
                            expectedId:String,expectedVersion:String,installedCode:Long,installedSigner:ByteArray?) {
    if(id!=expectedId || version!=expectedVersion || code<=installedCode)
        throw UpdateProblem("Paket oder Version passt nicht zur installierten App.")
    if(signer==null || installedSigner==null || !signer.contentEquals(installedSigner))
        throw UpdateProblem("Die APK wurde mit einem anderen Schlüssel signiert.")
}

// Independent client. No Proxmox tickets, profile settings, WebView cookies or cluster fallback.
internal object UpdateFeed {
    private val http=OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS)
        .readTimeout(20,TimeUnit.SECONDS).callTimeout(3,TimeUnit.MINUTES)
        .followRedirects(false).build()

    fun read(url:String,receive:(InputStream)->Unit) {
        var request=Request.Builder().url(url).header("User-Agent","ProxDeck-Android").build()
        repeat(5) {
            if(!trustedUpdateUrl(request.url))throw UpdateProblem("Unsichere Weiterleitung blockiert.")
            http.newCall(request).execute().use {response->
                if(response.isRedirect) {
                    val next=response.header("Location")?.let {request.url.resolve(it)}
                        ?: throw UpdateProblem("Ungültige Weiterleitung von GitHub.")
                    request=request.newBuilder().url(next).build()
                } else {
                    if(response.code==403 || response.code==429)
                        throw UpdateProblem("GitHub begrenzt den Zugriff. Bitte später erneut prüfen.")
                    if(response.code!=200)throw UpdateProblem("GitHub meldet HTTP ${response.code}. Bitte später erneut versuchen.")
                    receive(response.body!!.byteStream())
                    return
                }
            }
        }
        throw UpdateProblem("Zu viele Weiterleitungen beim Update.")
    }

    fun latest():String {
        val out=ByteArrayOutputStream()
        read(RELEASE_API) {stream->
            val buffer=ByteArray(8192)
            while(true) {
                val n=stream.read(buffer)
                if(n<0)break
                if(out.size()+n>MAX_METADATA)throw UpdateProblem("Die GitHub-Antwort ist zu groß.")
                out.write(buffer,0,n)
            }
        }
        return out.toString("UTF-8")
    }
}
