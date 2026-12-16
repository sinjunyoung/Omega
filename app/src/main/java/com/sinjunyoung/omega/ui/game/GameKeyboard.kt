package com.sinjunyoung.omega.ui.game

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sinjunyoung.omega.core.KeyboardCodes

@Composable
fun GameKeyboard(visible: Boolean, onText: (String) -> Unit, onKey: (Int) -> Unit) {
    AndroidView(
        modifier = Modifier.size(1.dp),
        factory = { KeyboardSinkView(it) },
        update = { view ->
            view.onText = onText
            view.onKey = onKey
            view.setActive(visible)
        },
    )
}

private class KeyboardSinkView(context: Context) : View(context) {
    var onText: (String) -> Unit = {}
    var onKey: (Int) -> Unit = {}
    private var active = false
    private var composing = ""

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    private val inputMethods: InputMethodManager
        get() = context.getSystemService(InputMethodManager::class.java)

    fun setActive(value: Boolean) {
        if (value == active) {
            return
        }
        active = value
        if (value) {
            requestFocus()
            post { inputMethods.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT) }
        } else {
            flushComposing()
            inputMethods.hideSoftInputFromWindow(windowToken, 0)
            clearFocus()
        }
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT
        outAttrs.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                composing = ""
                text?.toString()?.takeIf { it.isNotEmpty() }?.let(onText)
                return true
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                composing = text?.toString().orEmpty()
                return true
            }

            override fun finishComposingText(): Boolean {
                flushComposing()
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(beforeLength) { onKey(KeyboardCodes.BACKSPACE) }
                return true
            }

            override fun performEditorAction(editorAction: Int): Boolean {
                flushComposing()
                onKey(KeyboardCodes.RETURN)
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action != KeyEvent.ACTION_DOWN) {
                    return true
                }
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> onKey(KeyboardCodes.BACKSPACE)
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        flushComposing()
                        onKey(KeyboardCodes.RETURN)
                    }
                    else -> event.unicodeChar.takeIf { it > 0 }?.let { onText(String(Character.toChars(it))) }
                }
                return true
            }
        }
    }

    private fun flushComposing() {
        val pending = composing
        composing = ""
        if (pending.isNotEmpty()) {
            onText(pending)
        }
    }
}
