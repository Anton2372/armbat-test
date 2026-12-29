package dev.armbat

import android.os.SystemClock
import android.view.KeyEvent

/**
 * The soft keyboard's text, handed to the archive's own activity.
 *
 * An archive that extends android.view.inputmethod.BaseInputConnection (ABK's
 * XGSVirtualKeyboard -- Angry Birds Go) reads the keyboard from its activity's
 * dispatchKeyEvent: the engine takes the unicode char from there through a
 * native callback and from nowhere else. The system IME, though, commits the text
 * to the InputConnection. The container's BaseInputConnection stand-in forwards
 * what the IME commits here, and this delivers it to the archive's activity as
 * the key events it is waiting for.
 */
object GuestIme {
    private const val TAG = "Armbat"

    /** Where a key event goes; set while an archive is on screen. */
    @Volatile
    private var sink: ((KeyEvent) -> Unit)? = null

    fun install(sink: ((KeyEvent) -> Unit)?) {
        this.sink = sink
        ArmbatLog.i(TAG, "ime: sink ${if (sink != null) "installed" else "cleared"}")
    }

    /** A trace line from the stand-in (see android.view.inputmethod.BaseInputConnection). */
    @JvmStatic
    fun note(message: String) {
        ArmbatLog.i(TAG, "ime: $message")
    }

    /** One key event the IME delivered to the archive's field. */
    @JvmStatic
    fun key(event: KeyEvent) {
        ArmbatLog.i(TAG, "ime: key code=${event.keyCode} action=${event.action}")
        sink?.invoke(event)
    }

    /**
     * The text the IME committed, as the key event an engine of the era reads:
     * a key event carrying characters, the shape a keyboard without a composing
     * region sends.
     */
    @JvmStatic
    @Suppress("DEPRECATION")
    fun committedText(text: CharSequence) {
        val sink = sink
        ArmbatLog.i(TAG, "ime: committed \"$text\" sink=${sink != null}")
        if (sink == null) {
            return
        }
        sink(KeyEvent(SystemClock.uptimeMillis(), text.toString(), 0, 0))
    }
}
