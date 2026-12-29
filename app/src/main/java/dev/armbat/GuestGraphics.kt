package dev.armbat

import android.content.Context

/**
 * The graphics choices that trade picture sharpness for GPU load and heat.
 *
 * A guest renders into a buffer the window's size and the compositor stretches
 * that buffer to the panel, so the number of pixels the engine actually shades
 * is a choice of the container and not of the archive. Reducing it leaves the
 * layout untouched -- the guest still lays its interface out in the same pixels
 * and still receives touches in the same coordinate space, because the
 * downscale is applied to the surface buffer and not to the view tree -- and
 * only the buffer handed to the GPU gets smaller, which is what pulls a heavy
 * 3D title back from thermal throttling and micro-stutter on a mid-range SoC.
 *
 * The swap interval and the Android Dynamic Performance Framework hints belong
 * to the same theme: both decide how the finished frames are paced, and both
 * are read once, before the guest's world is built, so nothing has to change
 * under a half-drawn frame. Like the screen and refresh choices these are
 * properties of the container; a game menu cannot see them.
 */
object GuestGraphics {
    private const val PREFS = "armbat.graphics"
    private const val KEY_SCALE = "scale"
    private const val KEY_SWAP = "swap"
    private const val KEY_HINTS = "hints"

    /**
     * The render scales offered, in percent of the window's pixels.
     *
     * [SCALE_FULL] is the default: the buffer is the window's own size and the
     * compositor only ever stretches it to the panel, exactly as before. The
     * smaller values are the ones people pick for a struggling game, and none
     * of them changes the guest's layout, its resources or its touch mapping.
     * The list runs from a coarse pixel cut for a heavy 3D title up to a slight
     * oversample for one that has headroom, so a picker can trade heat for
     * sharpness in small steps on either side of the full one.
     */
    val SCALES = listOf(25, 35, 50, 60, 70, 75, 80, 85, 90, 95, 100, 110, 125, 150)
    const val SCALE_FULL = 100

    /**
     * How a guest's own request for a vertical sync is treated.
     *
     * [AUTO] leaves the archive in charge, which is the behaviour of every
     * build before this setting existed. [OFF] forces `eglSwapInterval(0)`, the
     * "render as fast as possible" mode a benchmark wants and the one that tells
     * a capped engine to stop waiting for the display. [ON] forces
     * `eglSwapInterval(1)`, which keeps a guest that asked for no sync from
     * tearing its picture on a panel that does not adapt.
     */
    enum class SwapInterval(val stored: Int) {
        AUTO(-1),
        OFF(0),
        ON(1),
        ;

        companion object {
            fun of(value: Int): SwapInterval =
                entries.firstOrNull { it.stored == value } ?: AUTO
        }
    }

    /**
     * The percentage of the window a guest renders into, [SCALE_FULL] by
     * default. A value that is not one of [SCALES] is treated as the default,
     * so a store written by a later build cannot leave the buffer at zero.
     *
     * A package's own choice wins over the global one; a package without an
     * entry follows the global setting as it changes, exactly like the screen
     * and rate choices (see GuestScreen).
     */
    fun resolutionScale(context: Context, packageName: String? = null): Int {
        if (packageName != null) {
            resolutionScaleOverride(context, packageName)?.let { return it }
        }
        val value = prefs(context).getInt(KEY_SCALE, SCALE_FULL)
        return if (value in SCALES) value else SCALE_FULL
    }

    fun setResolutionScale(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_SCALE, percent).commit()
    }

    /** The scale chosen for this package alone, or null when it follows the global one. */
    fun resolutionScaleOverride(context: Context, packageName: String): Int? {
        val prefs = prefs(context)
        val key = "$KEY_SCALE.$packageName"
        if (!prefs.contains(key)) return null
        val value = prefs.getInt(key, SCALE_FULL)
        return if (value in SCALES) value else null
    }

    /** Writes a scale for a package, or null to put it back on the global one. */
    fun setResolutionScale(context: Context, packageName: String?, percent: Int?) {
        val key = if (packageName == null) KEY_SCALE else "$KEY_SCALE.$packageName"
        val editor = prefs(context).edit()
        if (percent == null) editor.remove(key) else editor.putInt(key, percent)
        editor.commit()
    }

    /**
     * The vertical sync policy of every guest; [SwapInterval.AUTO] by default.
     * A package's own choice wins over the global one when it has one.
     */
    fun swapInterval(context: Context, packageName: String? = null): SwapInterval {
        if (packageName != null) {
            swapIntervalOverride(context, packageName)?.let { return it }
        }
        return SwapInterval.of(prefs(context).getInt(KEY_SWAP, SwapInterval.AUTO.stored))
    }

    fun setSwapInterval(context: Context, interval: SwapInterval) {
        prefs(context).edit().putInt(KEY_SWAP, interval.stored).commit()
    }

    /** The vsync policy chosen for this package alone, or null when it follows the global one. */
    fun swapIntervalOverride(context: Context, packageName: String): SwapInterval? {
        val prefs = prefs(context)
        val key = "$KEY_SWAP.$packageName"
        return if (prefs.contains(key)) {
            SwapInterval.of(prefs.getInt(key, SwapInterval.AUTO.stored))
        } else {
            null
        }
    }

    /** Writes a vsync policy for a package, or null to put it back on the global one. */
    fun setSwapInterval(context: Context, packageName: String?, interval: SwapInterval?) {
        val key = if (packageName == null) KEY_SWAP else "$KEY_SWAP.$packageName"
        val editor = prefs(context).edit()
        if (interval == null) editor.remove(key) else editor.putInt(key, interval.stored)
        editor.commit()
    }

    /**
     * Whether the guest's threads are handed to the Android Dynamic Performance
     * Framework. On by default and a no-op below API 31, where the platform has
     * no such service: on a modern SoC the frame hint keeps the scheduler from
     * parking the render thread between frames, which is the micro-stutter the
     * system would otherwise leave in a bursty engine.
     */
    fun performanceHints(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HINTS, true)

    fun setPerformanceHints(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_HINTS, on).commit()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
