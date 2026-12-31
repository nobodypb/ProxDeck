package de.proxdeck

import android.app.*
import android.content.Intent
import android.os.*
import android.text.InputType
import android.view.*
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.unit.sp
import org.connectbot.terminal.*

// Isolated device probe. No credentials, network or real terminal session.
class InputProbe : Instrumentation() {
    private var shellMode=""
    private var tools=false
    private var limits=false
    private var health=false
    private var roadmap=false
    private var gallery=false
    private var picker=false
    private var zoom=false
    override fun onCreate(arguments:Bundle?) {
        super.onCreate(arguments)
        shellMode=arguments?.getString("shellReturn").orEmpty()
        tools=arguments?.getString("tools")=="true"
        limits=arguments?.getString("limits")=="true"
        health=arguments?.getString("health")=="true"
        roadmap=arguments?.getString("roadmap")=="true"
        gallery=arguments?.getString("gallery")=="true"
        picker=arguments?.getString("picker")=="true"
        zoom=arguments?.getString("zoom")=="true"
        start()
    }
    private fun editor(v:View):View? {
        if(v.onCheckIsTextEditor()) return v
        if(v is ViewGroup) for(i in 0 until v.childCount) editor(v.getChildAt(i))?.let { return it }
        return null
    }
    override fun onStart() {
        val out=Bundle()
        try {
            val activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            for(mode in listOf("Password","TOTP","Terminal")) {
                runOnMainSync {
                    activity.setContent {
                        MaterialTheme {
                            key(mode) {
                                if(mode=="Terminal") {
                                    val term=remember { TerminalEmulatorFactory.create(onKeyboardInput={},onResize={}) }
                                    Terminal(term,keyboardEnabled=true,showSoftKeyboard=true,initialFontSize=DEFAULT_SHELL_SIZE.sp)
                                } else {
                                    val focus=remember {FocusRequester()}
                                    SecretField(mode,"",mode=="TOTP",Modifier.focusRequester(focus)) {}
                                    LaunchedEffect(Unit) {focus.requestFocus()}
                                }
                            }
                        }
                    }
                }
                var found:EditorInfo?=null
                val start=SystemClock.elapsedRealtime()
                while(found==null && SystemClock.elapsedRealtime()-start<30000) {
                    SystemClock.sleep(350)
                    runOnMainSync {
                        val view=editor(activity.window.decorView)
                        val info=EditorInfo()
                        if(view?.onCreateInputConnection(info)!=null && info.inputType!=0) found=info
                    }
                }
                val info=checkNotNull(found) { "No input connection for $mode" }
                val type=info.inputType
                out.putString(mode,"type=0x${type.toString(16)} flags=0x${info.imeOptions.toString(16)}")
                check(info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING!=0)
                if(mode=="TOTP") {
                    check(type and InputType.TYPE_MASK_VARIATION==InputType.TYPE_NUMBER_VARIATION_PASSWORD)
                } else {
                    check(type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS!=0)
                    val variation=if(mode=="Terminal") InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
                    check(type and InputType.TYPE_MASK_VARIATION==variation)
                }
            }
            if(shellMode.isNotEmpty()) checkShellReturn(activity,shellMode=="live",out)
            if(gallery || picker || roadmap || health || limits || tools) renderExamples(activity,zoom,picker,out,roadmap,health,limits,tools)
            finish(Activity.RESULT_OK,out)
        } catch(e:Throwable) {
            out.putString("failure",e.stackTraceToString().take(900))
            finish(Activity.RESULT_CANCELED,out)
        }
    }
}
