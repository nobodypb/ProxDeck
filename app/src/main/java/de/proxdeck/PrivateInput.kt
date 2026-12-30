package de.proxdeck

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.input.*
import androidx.compose.foundation.layout.fillMaxWidth

// Called by the scoped termlib instrumentation in app/build.gradle.
fun terminalInput(info: EditorInfo) {
    info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SecretField(label: String, value: String, numeric: Boolean, modifier:Modifier=Modifier, update: (String) -> Unit) {
    val policy = remember {
        PlatformTextInputInterceptor { request, next ->
            next.startInputMethod { info ->
                val connection = request.createInputConnection(info)
                if (info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT) {
                    info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or
                        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                }
                info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
                    EditorInfo.IME_FLAG_NO_EXTRACT_UI
                connection
            }
        }
    }
    InterceptPlatformTextInput(policy) {
        OutlinedTextField(value,update,modifier.fillMaxWidth(),label={ Text(label) },singleLine=true,
            shape=MaterialTheme.shapes.medium,visualTransformation=PasswordVisualTransformation(),
            keyboardOptions=KeyboardOptions(autoCorrectEnabled=false,keyboardType=
                if (numeric) KeyboardType.NumberPassword else KeyboardType.Password))
    }
}
