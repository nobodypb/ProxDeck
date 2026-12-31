package de.proxdeck

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File

internal class AppUpdates(private val app:Application,private val scope:CoroutineScope) {
    private val prefs=app.getSharedPreferences("app_updates",0)
    private val folder=File(app.cacheDir,"updates")
    private val sameInstall=prefs.getInt("installed",0)==BuildConfig.VERSION_CODE
    var automatic by mutableStateOf(prefs.getBoolean("automatic",!BuildConfig.DEBUG))
        private set
    var checked by mutableLongStateOf(if(sameInstall)prefs.getLong("checked",0) else 0)
        private set
    private var attempted=if(sameInstall)prefs.getLong("attempted",0) else 0
    var release by mutableStateOf(if(sameInstall)prefs.getString("release",null)?.let {
        runCatching {parse(it)}.getOrNull()
    } else null)
        private set
    var dismissed by mutableStateOf(prefs.getString("dismissed",null))
        private set
    var open by mutableStateOf(false)
    var error by mutableStateOf("")
    var checking by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    private var transfer by mutableStateOf<Job?>(null)
    val downloading get()=transfer!=null
    var ready by mutableStateOf(release?.let {apk(it).isFile}==true)
        private set
    val showHint get()=release?.version?.let {it!=dismissed}==true

    private fun parse(json:String)=parseRelease(json,BuildConfig.VERSION_NAME,Build.SUPPORTED_ABIS.toList())
    private fun apk(item:AppRelease)=File(folder,"${item.digest}.apk")

    init {
        if(!sameInstall)prefs.edit().putInt("installed",BuildConfig.VERSION_CODE)
            .remove("checked").remove("attempted").remove("release").apply()
        val keep=release?.let(::apk)
        val leftovers=folder.listFiles()?.filter {it!=keep}.orEmpty()
        if(leftovers.isNotEmpty())scope.launch(Dispatchers.IO) {
            leftovers.forEach {it.delete()}
        }
    }

    fun dismissHint() {
        dismissed=release?.version
        prefs.edit().putString("dismissed",dismissed).apply()
    }

    fun enable(value:Boolean) {
        automatic=value
        prefs.edit().putBoolean("automatic",value).apply()
        if(value)check()
    }

    fun check(manual:Boolean=false) {
        val now=System.currentTimeMillis()
        if(checking || downloading || !manual && (!automatic || !updateDue(now,checked,attempted)))return
        attempted=now
        prefs.edit().putLong("attempted",now).apply()
        checking=true
        error=""
        scope.launch {
            try {
                val (json,next)=withContext(Dispatchers.IO) {
                    val text=UpdateFeed.latest()
                    text to parse(text)
                }
                checked=System.currentTimeMillis()
                release=next
                ready=next?.let {apk(it).isFile}==true
                prefs.edit().putLong("checked",checked).putInt("installed",BuildConfig.VERSION_CODE)
                    .putString("release",if(next==null)null else json).apply()
            } catch(e:CancellationException) {throw e}
            catch(e:Exception) {error=(e as? UpdateProblem)?.message ?: "Updateprüfung fehlgeschlagen. Internetzugang zu GitHub prüfen."}
            finally {checking=false}
        }
    }

    fun cancel() { transfer?.cancel() }

    fun download() {
        val item=release ?: return
        if(checking || downloading || ready || BuildConfig.DEBUG)return
        progress=0f
        error=""
        transfer=scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    folder.mkdirs()
                    val temp=File.createTempFile("download-", ".apk",folder)
                    try {
                        UpdateFeed.read(item.download) {input->
                            temp.outputStream().use {output->
                                verifyStream(input,output,item) {fraction->ensureActive();progress=fraction}
                            }
                        }
                        ensureActive()
                        verifyApk(temp,item)
                        ensureActive()
                        if(!temp.renameTo(apk(item)))throw UpdateProblem("Die geprüfte APK konnte nicht gespeichert werden.")
                    } finally {temp.delete()}
                }
                ready=true
            } catch(e:CancellationException) {throw e}
            catch(e:Exception) {error=(e as? UpdateProblem)?.message ?: "Download fehlgeschlagen. Verbindung und freien Speicher prüfen."}
            finally {transfer=null}
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyApk(file:File,item:AppRelease) {
        val pm=app.packageManager
        val flags=PackageManager.GET_SIGNING_CERTIFICATES
        val installed=pm.getPackageInfo(app.packageName,flags)
        val candidate=pm.getPackageArchiveInfo(file.absolutePath,flags)
            ?: throw UpdateProblem("Android kann die APK nicht prüfen.")
        fun PackageInfo.signer()=signingInfo?.apkContentsSigners?.singleOrNull()?.toByteArray()
        verifyIdentity(candidate.packageName,candidate.versionName,candidate.longVersionCode,candidate.signer(),
            installed.packageName,item.version,installed.longVersionCode,installed.signer())
    }

    // Recheck the cached file after returning from Android settings or process recreation.
    suspend fun installerFile(item:AppRelease):File? {
        if(item!=release || !ready || BuildConfig.DEBUG)return null
        val file=apk(item)
        return try {
            withContext(Dispatchers.IO) {
                file.inputStream().use {verifyStream(it,null,item)}
                verifyApk(file,item)
                file
            }
        } catch(e:CancellationException) {throw e}
        catch(e:Exception) {
            file.delete()
            ready=false
            error=(e as? UpdateProblem)?.message ?: "Datei fehlt oder ist ungültig. Bitte neu laden."
            null
        }
    }
}
