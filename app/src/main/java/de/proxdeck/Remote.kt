package de.proxdeck

import android.content.*
import android.webkit.WebView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import okhttp3.HttpUrl
import org.json.JSONObject
import java.io.File

internal fun spiceProfile(data:JSONObject,server:HttpUrl):String {
    require(data.str("type")=="spice" && data.str("host").isNotBlank() && data.str("password").isNotBlank() &&
        data.optInt("tls-port") in 1..65535) {"Unvollständige SPICE-Antwort"}
    val proxy=server.newBuilder().scheme("http").port(3128).build().toString().trimEnd('/')
    return buildString {
        appendLine("[virt-viewer]")
        for(key in listOf("type","host","tls-port","password","ca","host-subject","secure-attention","title","release-cursor","tls-ciphers")) {
            val value=data.str(key).let {if(key=="ca") it.replace("\r","").replace("\n","\\n") else it}
            require(value.none {it.isISOControl()}) {"Ungültige SPICE-Daten"}
            if(value.isNotEmpty())appendLine("$key=$value")
        }
        appendLine("proxy=$proxy")
        appendLine("delete-this-file=1")
    }
}

@Composable internal fun Spice(d:Deck,r:JSONObject) {
    var ask by remember { mutableStateOf(false) }
    val ctx=androidx.compose.ui.platform.LocalContext.current
    OptionRow("SPICE","Externer Client · Port 3128"){ask=true}
    if(ask)AlertDialog(onDismissRequest={ask=false},title={Heading("SPICE öffnen?")},text={
        Text("Nur einen vertrauenswürdigen Client auswählen. Er erhält ein kurzlebiges Konsolenticket für ${r.title()}. Die VM benötigt eine SPICE-Anzeige.")
    },dismissButton={TextButton({ask=false}) {Text("Abbrechen")}},confirmButton={
        TextButton({
            ask=false
            d.runAction {
                val api=checkNotNull(d.api)
                val profile=spiceProfile(api.request(r.base+"/spiceproxy","POST",mapOf("proxy" to api.host.host)) as JSONObject,api.host)
                if(api!==d.api)return@runAction
                val folder=File(ctx.cacheDir,"spice").apply {mkdirs()}
                val file=File.createTempFile("session-",".vv",folder)
                file.writeText(profile)
                val uri=FileProvider.getUriForFile(ctx,ctx.packageName+".reports",file)
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    d.app.revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    file.delete()
                },60000)
                val intent=Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/x-virt-viewer")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {ctx.startActivity(Intent.createChooser(intent,"SPICE-Client auswählen"))}
                catch(e:Exception){file.delete();error("Kein passender SPICE-Client")}
            }
        }) {Text("Client wählen")}
    })
}

@Composable internal fun MousePad(view:()->WebView?) {
    var held by remember {mutableStateOf(false)}
    // noVNC listens to mouse events on its canvas. Keep coordinates in CSS pixels.
    fun event(kind:String,button:Int=0,dx:Float=0f,dy:Float=0f) {
        val buttons=when {kind=="mouseup"->0;button==2->2;held || kind=="mousedown"->1;else->0}
        view()?.evaluateJavascript("""(()=>{
            const c=document.querySelector('#noVNC_container canvas')||document.querySelector('canvas');
            if(!c)return;
            const r=c.getBoundingClientRect();
            const p=window.pdCursor||(window.pdCursor=[r.width/2,r.height/2]);
            p[0]=Math.max(0,Math.min(r.width-1,p[0]+$dx));
            p[1]=Math.max(0,Math.min(r.height-1,p[1]+$dy));
            const x=p[0]+r.left,y=p[1]+r.top;
            let dot=document.getElementById('pd-cursor');
            if(!dot){dot=document.createElement('span');dot.id='pd-cursor';document.body.appendChild(dot);}
            dot.style.cssText='position:fixed;z-index:2147483647;pointer-events:none;border:2px solid #ff9740;border-radius:50%;width:9px;height:9px;left:'+(x-5)+'px;top:'+(y-5)+'px';
            c.dispatchEvent(new MouseEvent('$kind',{bubbles:true,cancelable:true,clientX:x,clientY:y,button:$button,buttons:$buttons,view:window}));
        })()""",null)
    }
    fun click(button:Int) {if(!held){event("mousedown",button);event("mouseup",button)}}
    DisposableEffect(Unit){onDispose {
        if(held)event("mouseup")
        view()?.evaluateJavascript("document.getElementById('pd-cursor')?.remove()",null)
    }}
    Box(Modifier.fillMaxWidth().height(100.dp).background(MaterialTheme.colorScheme.surfaceVariant)
        .pointerInput(Unit){detectTapGestures(onTap={click(0)},onLongPress={click(2)})}
        .pointerInput(Unit){detectDragGestures {change,amount->change.consume();event("mousemove",dx=amount.x/density*1.6f,dy=amount.y/density*1.6f)}},
        contentAlignment=Alignment.Center) {Muted("Bewegen · Tippen · Halten für Rechtsklick")}
    Strip {
        TextButton({click(0)},enabled=!held){Text("Links")}
        FilterChip(held,{held=!held;event(if(held)"mousedown" else "mouseup")},{Text(if(held)"Loslassen" else "Ziehen")})
        TextButton({click(2)},enabled=!held){Text("Rechts")}
    }
}
