package de.proxdeck

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okio.*
import org.json.JSONObject

@Composable fun StorageTransfer(d: Deck, storage: JSONObject) {
    val api = d.api!!
    var action by remember { mutableStateOf<Action?>(null) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri!=null) d.runAction {
            val provider=d.app.contentResolver
            val (name,size)=provider.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)
                ?.use { cursor ->
                    require(cursor.moveToFirst() && !cursor.isNull(1)) {"Dateigröße fehlt"}
                    cursor.getString(0) to cursor.getLong(1)
                } ?: error("Datei nicht lesbar")
            require(name.endsWith(".iso",true)) { "ISO-Datei auswählen" }
            val file=object: RequestBody() {
                override fun contentType()="application/octet-stream".toMediaType()
                override fun contentLength()=size
                override fun writeTo(sink: BufferedSink) {
                    checkNotNull(provider.openInputStream(uri)).source().use {sink.writeAll(it)}
                }
            }
            val body=MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("content","iso").addFormDataPart("filename",name,file).build()
            api.request(storage.base+"/upload","POST",upload=body)
            d.message="Upload übermittelt. Status unter Tasks prüfen."
        }
    }
    Panel {
        Heading("Transfer")
        OutlinedButton({picker.launch(arrayOf("*/*"))},enabled=!d.busy) {Text("ISO hochladen")}
        for(type in listOf("iso","vztmpl")) TextButton({
            action=Action("Download · $type",storage.base+"/download-url",fixed=mapOf("content" to type),
                inputs=listOf(Input("url","Download-URL"),Input("filename","Dateiname")))
        }) {Text("Auf Server laden · $type")}
    }
    action?.let { Confirm(d,it,storage.title()) {action=null} }
}
