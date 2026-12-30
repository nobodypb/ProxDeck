package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.connectbot.terminal.VTermKey as K

private val LocalKeyHeight=compositionLocalOf { 48.dp }
@Composable private fun RowScope.Cap(
    label: String, weight: Float=1f, active: Boolean=false, locked: Boolean=false,
    repeat: Boolean=false, hold: (() -> Unit)?=null, action: () -> Unit
) {
    val tap by rememberUpdatedState(action)
    val longTap by rememberUpdatedState(hold)
    var down by remember { mutableStateOf(false) }
    val background=when {
        down -> Color(0xFF35616B)
        locked -> Color(0xFFFFA363)
        active -> Color(0xFF60DBCA)
        else -> Color(0xFF1B454F)
    }
    Box(Modifier.weight(weight).height(LocalKeyHeight.current).background(background)
        .semantics {
            role=Role.Button
            selected=active
            if (locked) stateDescription="Festgestellt" else if(active) stateDescription="Aktiv"
            contentDescription=when(label) {
                "⌨" -> "Android-Tastatur umschalten"
                "↑" -> "Pfeil hoch"
                "↓" -> "Pfeil runter"
                "←" -> "Pfeil links"
                "→" -> "Pfeil rechts"
                "BLDO" -> "Bild auf"
                "BLDU" -> "Bild ab"
                else -> label
            }
            onClick { tap(); true }
            if (hold!=null) onLongClick { longTap?.invoke(); true }
        }
        .pointerInput(label,repeat,hold!=null) {
            detectTapGestures(
                onLongPress=if(hold==null) null else { _ -> longTap?.invoke() },
                onPress={
                    down=true
                    var repeated=false
                    try {
                        coroutineScope {
                            val timer=if(repeat) launch {
                                delay(410)
                                while(isActive) { repeated=true; tap(); delay(72) }
                            } else null
                            try {
                                if (tryAwaitRelease() && repeat && !repeated) tap()
                            } finally { timer?.cancel() }
                        }
                    } finally { down=false }
                },
                onTap={ if(!repeat) tap() }
            )
        },contentAlignment=Alignment.Center) {
        val ink=if(active && !down) Color(0xFF062C36) else Color(0xFFF1F2ED)
        if (locked) Canvas(Modifier.align(Alignment.TopEnd).padding(4.dp).size(7.dp)) {
            drawCircle(ink)
        }
        if(label=="⌨") {
            Canvas(Modifier.size(21.dp,15.dp).semantics {contentDescription="Android-Tastatur umschalten"}) {
                val u=size.width/13
                drawRoundRect(ink,cornerRadius=androidx.compose.ui.geometry.CornerRadius(u))
                for(row in 0..1) for(col in 0..4) {
                    drawRect(background,Offset((1.3f+2.25f*col)*u,(1.4f+2.25f*row)*u),Size(1.35f*u,1.35f*u))
                }
                drawRect(background,Offset(3*u,6.2f*u),Size(7*u,1.35f*u))
            }
        } else Text(label,color=ink,fontWeight=FontWeight.Medium,
            fontSize=if(label.length==1) 20.sp else 12.sp,maxLines=1,softWrap=false)
    }
}

private val specialKeys = mapOf(
    "ESC" to K.ESCAPE, "TAB" to K.TAB, "←" to K.LEFT, "↑" to K.UP,
    "↓" to K.DOWN, "→" to K.RIGHT, "HOME" to K.HOME, "END" to K.END,
    "BLDO" to K.PAGEUP, "BLDU" to K.PAGEDOWN, "Ins" to K.INS, "Del" to K.DEL,
    "↵" to K.ENTER, "⌫" to K.BACKSPACE
) + (1..12).associate { "F$it" to K.FUNCTION_0+it }

@Composable fun KeyBar(s: Shell, keys: List<String>, large:Boolean, height:Dp, keyboard: ()->Unit) {
    val m=s.mods
    var fn by remember { mutableStateOf(false) }
    @Composable fun RowScope.keyCap(name:String,weight:Float=1f) {
        val bit=when(name) {"CTRL"->4; "ALT"->2; "⇧"->1; else->0}
        val code=specialKeys[name]
        when {
            bit!=0 -> Cap(name,weight,active=m.mask and bit!=0,locked=m.locked and bit!=0,
                hold={m.hold(bit)}) {m.tap(bit)}
            code!=null -> Cap(name,weight,repeat=code in listOf(K.LEFT,K.UP,K.DOWN,K.RIGHT,K.BACKSPACE)) {
                s.special(code)
            }
            else -> Cap(name,weight) {s.symbol(name.single())}
        }
    }
    CompositionLocalProvider(LocalKeyHeight provides height) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF1B454F))) {
        keyRows(keys,large,fn).forEachIndexed { row, names ->
            Row(Modifier.fillMaxWidth()) {
                names.forEachIndexed { i,name ->
                    when(name) {
                        "FN" -> Cap("FN",active=fn) { fn=!fn }
                        "⌨" -> Cap("⌨",action=keyboard)
                        else -> keyCap(name,if(!large && !fn && row==0 && i in 1..3) 2f/3f else 1f)
                    }
                }
            }
        }
        if(fn) Row(Modifier.horizontalScroll(rememberScrollState())) {
            val extra=(listOf("⇧","↵","⌫")+keys.drop(15)).distinct().filter { it !in keyRows(keys,large,true).flatten() && !it.matches(Regex("F[0-9]+")) }
            extra.forEach { name -> Row(Modifier.width(46.dp)) {keyCap(name)} }
        }
    }
}
}
