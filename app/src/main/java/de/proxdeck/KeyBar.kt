package de.proxdeck

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.connectbot.terminal.VTermKey as K

@Composable private fun RowScope.Cap(
    label: String, equal: Boolean=true, active: Boolean=false, locked: Boolean=false,
    repeat: Boolean=false, hold: (() -> Unit)?=null, action: () -> Unit
) {
    val tap by rememberUpdatedState(action)
    val longTap by rememberUpdatedState(hold)
    var down by remember { mutableStateOf(false) }
    val background=when {
        down -> Color(0xFF50647D)
        locked -> Color(0xFFFFA363)
        active -> Color(0xFF60DBCA)
        else -> Color(0xFF202C3D)
    }
    val width = if(equal) Modifier.weight(1f) else Modifier.widthIn(min=46.dp)
    Box(width.height(42.dp).padding(1.dp).background(background,RoundedCornerShape(6.dp))
        .semantics {
            role=Role.Button
            selected=active
            if (locked) stateDescription="Festgestellt"
            onClick { tap(); true }
            if (hold!=null) onLongClick { longTap?.invoke(); true }
        }
        .pointerInput(label,repeat,hold!=null) {
            detectTapGestures(
                onLongPress=if(hold==null) null else { _ -> longTap?.invoke() },
                onPress={
                    down=true
                    if (repeat) tap()
                    try {
                        coroutineScope {
                            val timer=if(repeat) launch {
                                delay(410)
                                while(isActive) { tap(); delay(72) }
                            } else null
                            try { tryAwaitRelease() } finally { timer?.cancel() }
                        }
                    } finally { down=false }
                },
                onTap={ if(!repeat) tap() }
            )
        },contentAlignment=Alignment.Center) {
        Text(label,color=if(active && !down) Color.Black else Color.White,
            fontSize=if(label.length==1) 18.sp else 12.sp,maxLines=1)
    }
}

@Composable fun KeyBar(s: Shell, symbols: String, tools: Boolean, toggleTools: ()->Unit, keyboard: ()->Unit) {
    var fn by remember { mutableStateOf(false) }
    val m=s.mods
    @Composable fun RowScope.mod(name:String,bit:Int) =
        Cap(name,active=m.mask and bit!=0,locked=m.locked and bit!=0,hold={m.hold(bit)}) {m.tap(bit)}
    Column(Modifier.fillMaxWidth().background(Color(0xFF0C131F)).padding(2.dp)) {
        Row {
            Cap("Esc") {s.special(K.ESCAPE)}
            Cap("Tab") {s.special(K.TAB)}
            mod("Ctrl",4)
            mod("Alt",2)
            Cap("←",repeat=true) {s.special(K.LEFT)}
            Cap("↓",repeat=true) {s.special(K.DOWN)}
            Cap("↑",repeat=true) {s.special(K.UP)}
            Cap("→",repeat=true) {s.special(K.RIGHT)}
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.width(90.dp)) {
                mod("⇧",1)
                Cap("Fn",active=fn) {fn=!fn}
            }
            key(fn) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    if (fn) {
                        listOf("Home" to K.HOME,"End" to K.END,"PgUp" to K.PAGEUP,"PgDn" to K.PAGEDOWN,
                            "Ins" to K.INS,"Del" to K.DEL).forEach { (name,keyCode) ->
                            Cap(name,equal=false) {s.special(keyCode)}
                        }
                        for (i in 1..12) Cap("F$i",equal=false) {s.special(K.FUNCTION_0+i)}
                    } else {
                        symbols.forEach { ch -> Cap(ch.toString(),equal=false) {s.symbol(ch)} }
                    }
                }
            }
            Row(Modifier.width(90.dp)) {
                Cap("···",active=tools) {toggleTools()}
                Cap("⌨") {keyboard()}
            }
        }
    }
}
