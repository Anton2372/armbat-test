package dev.armbat

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.TextView
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * A frame counter the player can drag anywhere over the game.
 *
 * It lives in a panel window of its own, so it stays above the guest's surface
 * and takes neither the focus nor the touches outside itself. It counts the
 * eglSwapBuffers calls of the guest's native code, the frames presented from
 * Java which [GuestPresent] sees, and falls back to Window FrameMetrics for
 * engines (such as legacy UnityPlayer) that present via SurfaceView directly.
 */
class FpsOverlay(private val activity: Activity) {

    private var view: TextView? = null
    private var lastFrames = 0
    private var lastTime = 0L

    private val fallbackFrames = AtomicInteger(0)
    private var frameMetricsListener: Window.OnFrameMetricsAvailableListener? = null

    private val tick = object : Runnable {
        override fun run() {
            val label = view ?: return
            val now = SystemClock.uptimeMillis()
            val primaryFrames = runCatching { GuestNatives.presentedFrames() }.getOrDefault(0) +
                GuestPresent.presentedFrames.get()
            val frames = if (primaryFrames > 0) primaryFrames else fallbackFrames.get()
            // The archive is known only once it is prepared, so asked each tick.
            label.visibility = if (AppCounter.simple(activity)) View.VISIBLE else View.GONE
            val count = frames - lastFrames
            label.text = if (count > 0 && lastTime != 0L) {
                "FPS ${(count * 1000f / (now - lastTime)).roundToInt()}"
            } else {
                "FPS —"
            }
            lastFrames = frames
            lastTime = now
            label.postDelayed(this, 500)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (view != null) {
            return
        }
        val token = activity.window.decorView.windowToken ?: return
        val prefs = activity.getSharedPreferences("armbat.fps", Context.MODE_PRIVATE)
        val density = activity.resources.displayMetrics.density
        val padding = (6 * density).toInt()
        val label = TextView(activity).apply {
            setTextColor(Color.GREEN)
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            typeface = Typeface.MONOSPACE
            textSize = 14f
            setPadding(padding, padding / 2, padding, padding / 2)
            text = "FPS —"
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        )
        params.token = token
        params.gravity = Gravity.TOP or Gravity.START
        params.x = prefs.getInt("x", padding * 4)
        params.y = prefs.getInt("y", padding)
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        label.setOnTouchListener { touched: View, event: MotionEvent ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - touchX).toInt()
                    params.y = startY + (event.rawY - touchY).toInt()
                    runCatching { activity.windowManager.updateViewLayout(touched, params) }
                }
                MotionEvent.ACTION_UP ->
                    prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
            }
            true
        }
        runCatching { activity.windowManager.addView(label, params) }
            .onSuccess {
                view = label
                lastTime = 0L
                lastFrames = 0
                fallbackFrames.set(0)
                attachFrameMetrics()
                label.post(tick)
            }
            .onFailure { ArmbatLog.w("Armbat", "fps overlay: $it") }
    }

    private fun attachFrameMetrics() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        if (frameMetricsListener != null) return
        val listener = Window.OnFrameMetricsAvailableListener { _, _, dropCount ->
            if (dropCount == 0) {
                fallbackFrames.incrementAndGet()
            }
        }
        runCatching {
            activity.window.addOnFrameMetricsAvailableListener(
                listener,
                Handler(Looper.getMainLooper()),
            )
            frameMetricsListener = listener
        }
    }

    private fun detachFrameMetrics() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val listener = frameMetricsListener ?: return
        frameMetricsListener = null
        runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
    }

    companion object {
        // A file and not a preference: the switch is flipped in the library's
        // process and read in the guest's, which would cache the preference.
        private fun offMarker(context: Context) = java.io.File(context.filesDir, "fps-off")

        fun isEnabled(context: Context): Boolean = !offMarker(context).exists()

        fun setEnabled(context: Context, on: Boolean) {
            if (on) offMarker(context).delete() else offMarker(context).createNewFile()
        }
    }

    fun hide() {
        val label = view ?: return
        view = null
        detachFrameMetrics()
        label.removeCallbacks(tick)
        runCatching { activity.windowManager.removeViewImmediate(label) }
    }
}
