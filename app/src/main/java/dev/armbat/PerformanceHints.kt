package dev.armbat

import android.content.Context
import android.os.Build
import android.os.Process
import android.view.Choreographer

/**
 * The Android Dynamic Performance Framework (ADPF) hint session of a running
 * guest.
 *
 * A guest renders in a loop the platform knows nothing about: its frames come
 * from native code or from a `SurfaceView` renderer of its own, never from the
 * host's view tree, so the scheduler has no idea a frame is in flight and is
 * free to park the render thread and drop the CPU/GPU clocks between frames.
 * That shows up on Android 12+ as micro-stutter even when the average frame
 * rate looks fine.
 *
 * `PerformanceHintManager` is the supported way to say otherwise: a hint
 * session names the threads that make up a frame and carries a target duration
 * per frame, and every completed frame reports how long it really took. The
 * system then holds the clocks the frame needs and lets them fall when it does
 * not, without the guest having to ask for a fixed frequency.
 *
 * The real work duration is measured between presented frames, counted the same
 * way the FPS counter counts them, so one implementation covers a native swap
 * and a Java one. The class is a no-op below API 31 and when the service is
 * absent; the [Adpf] holder is only touched there, so the older platform never
 * resolves a class it does not have.
 */
object PerformanceHints {
    private const val TAG = "Armbat"

    /** The rate a hint session targets when the guest did not ask for one. */
    private const val FALLBACK_HZ = 60f

    fun start(context: Context, targetHz: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Adpf.start(context, targetHz)
        }
    }

    fun stop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Adpf.stop()
        }
    }

    /**
     * The API 31+ half, loaded only when the platform has the service. Keeping
     * it in a holder of its own is what lets the entry points above be called on
     * any device without a `NoClassDefFoundError` on an older one.
     */
    private object Adpf {
        private var session: android.os.PerformanceHintManager.Session? = null
        private var targetNanos = 0L
        private var running = false
        private var lastFrames = 0
        private var lastFrameNanos = 0L

        fun start(context: Context, targetHz: Float) {
            if (running) {
                return
            }
            val hz = if (targetHz > 0f) targetHz else FALLBACK_HZ
            val manager = runCatching {
                context.getSystemService(android.os.PerformanceHintManager::class.java)
            }.getOrNull()
            if (manager == null) {
                ArmbatLog.i(TAG, "performance hints: no service on this device")
                return
            }
            val target = (1_000_000_000.0 / hz).toLong()
            val thread = Process.myTid()
            val created = runCatching {
                manager.createHintSession(intArrayOf(thread), target)
            }.getOrNull()
            if (created == null) {
                ArmbatLog.i(TAG, "performance hints: session refused")
                return
            }
            session = created
            targetNanos = target
            running = true
            lastFrames = presentedFrames()
            lastFrameNanos = System.nanoTime()
            Choreographer.getInstance().postFrameCallback(frame)
            ArmbatLog.i(
                TAG,
                "performance hints: active target=${target}ns thread=$thread",
            )
        }

        fun stop() {
            if (!running) {
                return
            }
            running = false
            runCatching { Choreographer.getInstance().removeFrameCallback(frame) }
            runCatching { session?.close() }
            session = null
            ArmbatLog.i(TAG, "performance hints: stopped")
        }

        /**
         * One vsync of the host, which is where the hint is aimed: the session
         * targets the thread that drives the guest, and every accepted frame
         * reports the interval that produced it. The counter is read rather
         * than hooked so a native swap and a Java one are measured alike.
         */
        private val frame = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!running) {
                    return
                }
                val now = System.nanoTime()
                val frames = presentedFrames()
                val produced = frames - lastFrames
                if (produced > 0) {
                    val perFrame = (now - lastFrameNanos) / produced
                    report(perFrame)
                    lastFrames = frames
                    lastFrameNanos = now
                }
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

        private fun report(actualNanos: Long) {
            val active = session ?: return
            // The framework only consumes a duration within a sane band around
            // the target; a frame measured outside it is a stall, not the work
            // the session should be told to reserve clocks for.
            val lower = targetNanos / 2
            val upper = targetNanos * 2
            val clamped = actualNanos.coerceIn(lower, upper)
            runCatching { active.reportActualWorkDuration(clamped) }
        }
    }

    /** Frames this run has presented, native swaps and Java ones together. */
    private fun presentedFrames(): Int =
        (runCatching { GuestNatives.presentedFrames() }.getOrDefault(0) +
            GuestPresent.presentedFrames.get())
}
