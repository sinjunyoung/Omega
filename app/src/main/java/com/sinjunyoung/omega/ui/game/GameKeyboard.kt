package com.sinjunyoung.omega.ui.game

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.text.SpannableStringBuilder
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.sinjunyoung.omega.core.KeyboardCodes

@Composable
fun GameKeyboard(visible: Boolean, onText: (String) -> Unit, onKey: (Int) -> Unit, onOpened: () -> Unit, onDismissed: () -> Unit) {
    AndroidView(
        modifier = Modifier.size(1.dp),
        factory = { KeyboardSinkView(it) },
        update = { view ->
            view.onText = onText
            view.onKey = onKey
            view.onOpened = onOpened
            view.onDismissed = onDismissed
            view.setActive(visible)
        },
    )
}

private class KeyboardSinkView(context: Context) : View(context) {
    var onText: (String) -> Unit = {}
    var onKey: (Int) -> Unit = {}
    var onOpened: () -> Unit = {}
    var onDismissed: () -> Unit = {}
    private var active = false
    private var imeSeen = false
    private val content: Editable = SpannableStringBuilder()

    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        if (!active) {
            return@OnGlobalLayoutListener
        }
        val visible = ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) ?: return@OnGlobalLayoutListener
        if (visible) {
            imeSeen = true
        } else if (imeSeen) {
            Log.d(TAG, "ime dismissed")
            imeSeen = false
            onDismissed()
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    private val inputMethods: InputMethodManager
        get() = context.getSystemService(InputMethodManager::class.java)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        super.onDetachedFromWindow()
    }

    fun setActive(value: Boolean) {
        if (value == active) {
            return
        }
        active = value
        imeSeen = false
        if (value) {
            content.clear()
            Selection.setSelection(content, 0)
            onOpened()
            requestFocus()
            inputMethods.restartInput(this)
            post {
                inputMethods.showSoftInput(this, 0)
                activity()?.window?.let { WindowCompat.getInsetsController(it, this).show(WindowInsetsCompat.Type.ime()) }
            }
        } else {
            activity()?.window?.let { WindowCompat.getInsetsController(it, this).hide(WindowInsetsCompat.Type.ime()) }
            inputMethods.hideSoftInputFromWindow(windowToken, 0)
            clearFocus()
        }
    }

    private fun activity(): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) {
                return current
            }
            current = current.baseContext
        }
        return null
    }

    private fun publish(source: String) {
        Log.d(TAG, "$source -> '$content'")
        onText(content.toString())
    }

    private fun deleteBeforeCursor() {
        val start = Selection.getSelectionStart(content)
        val end = Selection.getSelectionEnd(content)
        when {
            start >= 0 && start != end -> content.delete(minOf(start, end), maxOf(start, end))
            end > 0 -> content.delete(Character.offsetByCodePoints(content, end, -1), end)
            else -> onKey(KeyboardCodes.BACKSPACE)
        }
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        outAttrs.initialSelStart = Selection.getSelectionStart(content).coerceAtLeast(0)
        outAttrs.initialSelEnd = Selection.getSelectionEnd(content).coerceAtLeast(0)
        return object : BaseInputConnection(this, true) {
            override fun getEditable(): Editable = content

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val handled = super.commitText(text, newCursorPosition)
                publish("commit '$text'")
                return handled
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val handled = super.setComposingText(text, newCursorPosition)
                publish("compose '$text'")
                return handled
            }

            override fun finishComposingText(): Boolean {
                val handled = super.finishComposingText()
                publish("finish")
                return handled
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                val handled = super.deleteSurroundingText(beforeLength, afterLength)
                publish("delete $beforeLength,$afterLength")
                return handled
            }

            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                val handled = super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
                publish("deleteCodePoints $beforeLength,$afterLength")
                return handled
            }

            override fun setComposingRegion(start: Int, end: Int): Boolean {
                val handled = super.setComposingRegion(start, end)
                publish("region $start,$end")
                return handled
            }

            override fun setSelection(start: Int, end: Int): Boolean {
                val handled = super.setSelection(start, end)
                publish("selection $start,$end")
                return handled
            }

            override fun performEditorAction(editorAction: Int): Boolean {
                finishComposingText()
                Log.d(TAG, "action $editorAction")
                onKey(KeyboardCodes.RETURN)
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action != KeyEvent.ACTION_DOWN) {
                    return true
                }
                Log.d(TAG, "key ${event.keyCode}")
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> {
                        deleteBeforeCursor()
                        publish("del")
                        inputMethods.updateSelection(
                            this@KeyboardSinkView,
                            Selection.getSelectionStart(content),
                            Selection.getSelectionEnd(content),
                            BaseInputConnection.getComposingSpanStart(content),
                            BaseInputConnection.getComposingSpanEnd(content),
                        )
                    }
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> performEditorAction(EditorInfo.IME_ACTION_DONE)
                    else -> event.unicodeChar.takeIf { it > 0 }?.let { commitText(String(Character.toChars(it)), 1) }
                }
                return true
            }
        }
    }

    private companion object {
        const val TAG = "OmegaKeyboard"
    }
}
