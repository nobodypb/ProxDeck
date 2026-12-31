package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.*

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

internal typealias Values=Map<String,String>
internal data class FormField(val key:String,val label:String,val initial:String="",val optional:Boolean=false,
    val choices:Values=emptyMap(),val secret:Boolean=false,val allowText:Boolean=false)
internal data class AdminForm(val title:String,val subject:String,val path:String,val method:String,
    val fields:List<FormField> = emptyList(),val fixed:Values=emptyMap(),val warning:String="",
    val token:Boolean=false,val clearFields:Boolean=false,val validate:(Values)->Unit={},val before:suspend (Api,Values)->Unit={_,_->})

internal fun AdminForm.payload(values:Values):Values {
    val result=fixed.toMutableMap()
    fields.forEach { f ->
        val v=values[f.key].orEmpty().let {if(f.secret) it else it.trim()}
        require(v.isNotEmpty() || f.optional) {"${f.label} fehlt"}
        require(f.allowText || f.choices.isEmpty() || v in f.choices || (v.isEmpty() && f.optional)) {"${f.label} prüfen"}
        if(v.isNotEmpty() || f.initial.isNotBlank()) result[f.key]=v
    }
    if(clearFields) {
        val removed=result.filterValues {it.isBlank()}.keys.toList()
        removed.forEach {result.remove(it)}
        if(removed.isNotEmpty()) result["delete"]=removed.joinToString(",")
    }
    validate(result)
    return result
}

@Composable internal fun AdminDialog(d:Deck,form:AdminForm,close:(Boolean)->Unit) {
    val api=checkNotNull(d.api)
    val values=remember(form){mutableStateMapOf<String,String>().apply {form.fields.forEach {put(it.key,it.initial)}}}
    var review by remember(form) {mutableStateOf(form.fields.isEmpty())}
    var failure by remember(form) {mutableStateOf("")}
    var secret by remember {mutableStateOf("")}
    val danger=form.method=="DELETE" || form.warning.isNotEmpty()
    fun finish() {if(!d.busy) {values.clear();close(secret.isNotEmpty());secret=""}}
    AlertDialog(onDismissRequest={finish()},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={Text(if(secret.isNotEmpty()) "Token einmalig sichern" else form.title)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Muted(api.host.host+" · "+form.subject)
            if(secret.isNotEmpty()) {
                Text("Nur jetzt sichtbar. Übergib den Wert direkt an deinen Passwortmanager.")
                SelectionContainer {Text(secret,fontFamily=FontFamily.Monospace)}
            } else {
                if(form.warning.isNotBlank()) WarningLine(form.warning)
                if(form.method=="DELETE") WarningLine("Nach dem Löschen ist eine Wiederherstellung möglicherweise ausgeschlossen.")
                form.fields.forEach {f->
                    val v=values[f.key].orEmpty()
                    val set:(String)->Unit={values[f.key]=it;failure=""}
                    if(review) {
                        if(v.isNotBlank() || f.initial.isNotBlank()) Fact(f.label,
                            if(f.secret)"••••••" else f.choices[v] ?: v.ifEmpty {"Entfernen"})
                    } else {
                        if(f.choices.isEmpty() || f.allowText) Field(f.label,v,f.secret,set)
                        else Muted(f.label)
                        if(f.choices.isNotEmpty()) Choices(v,f.choices,set)
                    }
                }
                if(failure.isNotEmpty()) WarningLine(failure)
            }
        }
    },confirmButton={
        if(secret.isNotEmpty()) TextButton({finish()}) {Text("Gesichert")}
        else TextButton({
            try {
                val params=form.payload(values)
                if(!review) review=true
                else d.runAction {
                    try {
                        form.before(api,params)
                        if(api!==d.api) return@runAction
                        val path=if(form.token) form.path+"/"+params.getValue("_token").segment() else form.path
                        val result=api.request(path,form.method,params.filterKeys {!it.startsWith("_")})
                        values.clear()
                        if(form.token) {
                            val data=result as JSONObject
                            secret=data.getString("full-tokenid")+"\n"+data.getString("value")
                        } else close(true)
                        d.reportAction(api,form.title,result)
                    } catch(e:CancellationException) {throw e}
                    catch(e:Exception) {
                        failure=if(form.fields.any {it.secret} && e is ApiError) "HTTP ${e.code} · Zugriff oder Eingaben prüfen"
                            else e.message ?: "Anfrage fehlgeschlagen"
                    }
                }
            } catch(e:Exception){failure=e.message.orEmpty()}
        },enabled=!d.busy) {
            if(review && danger) Text(if(form.method=="DELETE") "Löschen" else "Ausführen",color=MaterialTheme.colorScheme.error)
            else Text(if(review)"Bestätigen" else "Prüfen")
        }
    },dismissButton={
        if(secret.isEmpty()) TextButton({
            if(review && form.fields.isNotEmpty()) {review=false;failure=""} else finish()
        },enabled=!d.busy){Text(if(review && form.fields.isNotEmpty()) "Zurück" else "Abbrechen")}
    })
}

internal val yesNo=mapOf("1" to "Ja","0" to "Nein")
internal fun JSONObject.listText(key:String)=optJSONArray(key)?.let {a->
    (0 until a.length()).joinToString(","){a.optString(it)}
} ?: str(key)
internal fun validateName(name:String) {
    require(name.matches(Regex("[a-zA-Z][a-zA-Z0-9._-]*"))) {"Namen mit Buchstaben beginnen. Keine Leerzeichen oder Pfade."}
}
