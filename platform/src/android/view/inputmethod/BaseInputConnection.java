package android.view.inputmethod;

import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.view.KeyEvent;
import android.view.View;

import java.lang.reflect.Constructor;

/**
 * The container's android.view.inputmethod.BaseInputConnection.
 *
 * An archive that implements its own text field extends this class to receive
 * the keyboard's text. The platform's class only knows the view tree: the IME
 * calls commitText() and the text is put in the field's Editable. An engine of
 * the 2.x era does not read an Editable, it reads the keyboard's key events in
 * its activity's dispatchKeyEvent -- ABK's XGSVirtualKeyboard forwards the
 * unicode char to native from there, and only from there.
 *
 * This stand-in keeps the real BaseInputConnection as a delegate, so a field
 * that does use the Editable is unaffected, and additionally hands whatever the
 * IME commits to the container, which delivers it to the archive's activity as
 * the key events it is waiting for (see dev.armbat.GuestIme).
 *
 * It carries the platform name, so it cannot extend the platform class of the
 * same name: the platform dex is compiled and dexed on its own, and the guest
 * class loader defines this class for the name.
 */
public class BaseInputConnection implements InputConnection {
    private final InputConnection delegate;

    public BaseInputConnection(View targetView, boolean fullEditor) {
        note("BaseInputConnection(View, " + fullEditor + ")");
        // The archive's own connection is a non-editor one (fullEditor=false):
        // its engine reads the keyboard from its activity, not from an Editable.
        // An IME treats a non-editor connection as not editable and never
        // commits, so the container presents an editor one and takes the text
        // here instead (see committedText).
        delegate = createReal(View.class, targetView, true);
    }

    public BaseInputConnection(Editable editable, boolean fullEditor) {
        note("BaseInputConnection(Editable, " + fullEditor + ")");
        delegate = createReal(Editable.class, editable, true);
    }

    private static InputConnection createReal(Class<?> first, Object value, boolean fullEditor) {
        try {
            ClassLoader parent = BaseInputConnection.class.getClassLoader().getParent();
            Class<?> real = Class.forName("android.view.inputmethod.BaseInputConnection", false, parent);
            Constructor<?> constructor = real.getConstructor(first, boolean.class);
            return (InputConnection) constructor.newInstance(value, fullEditor);
        } catch (Throwable error) {
            return null;
        }
    }

    private static void note(String message) {
        try {
            Class<?> relay = Class.forName("dev.armbat.GuestIme");
            relay.getMethod("note", String.class).invoke(null, message);
        } catch (Throwable error) {
            android.util.Log.i("ArmbatIme", message);
        }
    }

    private static void committedText(CharSequence text) {
        if (text == null || text.length() == 0) {
            return;
        }
        note("commitText \"" + text + "\"");
        try {
            Class<?> relay = Class.forName("dev.armbat.GuestIme");
            relay.getMethod("committedText", CharSequence.class).invoke(null, text);
        } catch (Throwable error) {
            note("commitText relay failed: " + error);
        }
    }

    private static void key(KeyEvent event) {
        if (event == null) {
            return;
        }
        note("sendKeyEvent " + event.getKeyCode());
        try {
            Class<?> relay = Class.forName("dev.armbat.GuestIme");
            relay.getMethod("key", KeyEvent.class).invoke(null, event);
        } catch (Throwable error) {
            note("sendKeyEvent relay failed: " + error);
        }
    }

    private static boolean notedReads;

    @Override
    public CharSequence getTextBeforeCursor(int n, int flags) {
        if (!notedReads) {
            notedReads = true;
            note("getTextBeforeCursor (the IME is reading this connection)");
        }
        return delegate == null ? null : delegate.getTextBeforeCursor(n, flags);
    }

    @Override
    public CharSequence getTextAfterCursor(int n, int flags) {
        return delegate == null ? null : delegate.getTextAfterCursor(n, flags);
    }

    @Override
    public CharSequence getSelectedText(int flags) {
        return delegate == null ? null : delegate.getSelectedText(flags);
    }

    @Override
    public int getCursorCapsMode(int reqModes) {
        return delegate == null ? 0 : delegate.getCursorCapsMode(reqModes);
    }

    @Override
    public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
        return delegate == null ? null : delegate.getExtractedText(request, flags);
    }

    @Override
    public boolean deleteSurroundingText(int beforeLength, int afterLength) {
        return delegate != null && delegate.deleteSurroundingText(beforeLength, afterLength);
    }

    @Override
    public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
        return delegate != null && delegate.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
    }

    @Override
    public boolean setComposingText(CharSequence text, int newCursorPosition) {
        committedText(text);
        return delegate != null && delegate.setComposingText(text, newCursorPosition);
    }

    @Override
    public boolean setComposingRegion(int start, int end) {
        return delegate != null && delegate.setComposingRegion(start, end);
    }

    @Override
    public boolean finishComposingText() {
        return delegate != null && delegate.finishComposingText();
    }

    @Override
    public boolean commitText(CharSequence text, int newCursorPosition) {
        committedText(text);
        return delegate != null && delegate.commitText(text, newCursorPosition);
    }

    @Override
    public boolean commitCompletion(CompletionInfo text) {
        return delegate != null && delegate.commitCompletion(text);
    }

    @Override
    public boolean commitCorrection(CorrectionInfo correctionInfo) {
        return delegate != null && delegate.commitCorrection(correctionInfo);
    }

    @Override
    public boolean setSelection(int start, int end) {
        return delegate != null && delegate.setSelection(start, end);
    }

    @Override
    public boolean performEditorAction(int editorAction) {
        return delegate != null && delegate.performEditorAction(editorAction);
    }

    @Override
    public boolean performContextMenuAction(int id) {
        return delegate != null && delegate.performContextMenuAction(id);
    }

    @Override
    public boolean beginBatchEdit() {
        return delegate != null && delegate.beginBatchEdit();
    }

    @Override
    public boolean endBatchEdit() {
        return delegate != null && delegate.endBatchEdit();
    }

    @Override
    public boolean sendKeyEvent(KeyEvent event) {
        key(event);
        return delegate != null && delegate.sendKeyEvent(event);
    }

    @Override
    public boolean clearMetaKeyStates(int states) {
        return delegate != null && delegate.clearMetaKeyStates(states);
    }

    @Override
    public boolean reportFullscreenMode(boolean enabled) {
        return delegate != null && delegate.reportFullscreenMode(enabled);
    }

    @Override
    public boolean performPrivateCommand(String action, Bundle data) {
        return delegate != null && delegate.performPrivateCommand(action, data);
    }

    @Override
    public boolean requestCursorUpdates(int cursorUpdateMode) {
        return delegate != null && delegate.requestCursorUpdates(cursorUpdateMode);
    }

    @Override
    public Handler getHandler() {
        return delegate == null ? null : delegate.getHandler();
    }

    @Override
    public SurroundingText getSurroundingText(int beforeLength, int afterLength, int flags) {
        return delegate == null ? null : delegate.getSurroundingText(beforeLength, afterLength, flags);
    }

    @Override
    public boolean performSpellCheck() {
        return delegate != null && delegate.performSpellCheck();
    }

    @Override
    public void closeConnection() {
        if (delegate != null) {
            delegate.closeConnection();
        }
    }

    @Override
    public boolean commitContent(InputContentInfo inputContentInfo, int flags, Bundle opts) {
        return delegate != null && delegate.commitContent(inputContentInfo, flags, opts);
    }
}
