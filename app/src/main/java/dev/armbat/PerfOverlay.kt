package dev.armbat

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.os.SystemClock
import android.os.Build
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Region
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.TypedValue
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.Gravity
import android.graphics.PixelFormat
import java.io.File
import java.util.Arrays
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Stores which performance overlay sections are shown. */
object PerfOverlay {
    private const val PREFS = "armbat.overlay"

    /** Optional overlay sections; each one can be hidden independently. */
    enum class Part(val key: String) {
        Device("device"),
        Fps("fps"),
        FrameTime("frame_time"),
        Cpu("cpu"),
        Ram("ram"),
        Gpu("gpu"),
        Battery("battery"),
        Display("display"),
    }

    /** Resolved sections passed to a standalone launch in another process. */
    data class Launch(val parts: Set<Part>)

    fun show(context: Context, part: Part): Boolean =
        prefs(context).getBoolean(part.key, false)

    fun setShow(context: Context, part: Part, shown: Boolean) {
        prefs(context).edit().putBoolean(part.key, shown).commit()
    }

    fun shown(context: Context): Set<Part> =
        if (isEnabled(context)) Part.entries.filter { show(context, it) }.toSet() else emptySet()

    // A file for the same reason as FpsOverlay's: the guest's process reads it.
    private fun offMarker(context: Context) = File(context.filesDir, "perf-off")

    fun isEnabled(context: Context): Boolean = !offMarker(context).exists()

    fun setEnabled(context: Context, on: Boolean) {
        if (on) offMarker(context).delete() else offMarker(context).createNewFile()
    }

    /** How the panel looks; percentages but for [rgb]. */
    fun size(context: Context): Int = prefs(context).getInt("size", 100)
    fun background(context: Context): Int = prefs(context).getInt("background", 0)
    fun textOpacity(context: Context): Int = prefs(context).getInt("text_opacity", 100)
    fun rgbSpeed(context: Context): Int = prefs(context).getInt("rgb_speed", 50)
    fun rgb(context: Context): Boolean = prefs(context).getBoolean("rgb", false)

    fun setNumber(context: Context, key: String, value: Int) {
        prefs(context).edit().putInt(key, value).commit()
    }

    fun setRgb(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("rgb", on).commit()
    }

    fun flag(context: Context, key: String, default: Boolean): Boolean =
        prefs(context).getBoolean(key, default)

    fun setFlag(context: Context, key: String, on: Boolean) {
        prefs(context).edit().putBoolean(key, on).commit()
    }

    fun number(context: Context, key: String, default: Int): Int =
        prefs(context).getInt(key, default)

    // Written by the game's process: a file of its own, so the library's cached
    // copy of the settings cannot overwrite it.
    fun position(context: Context) =
        context.getSharedPreferences("armbat.overlay.position", Context.MODE_PRIVATE)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Holo Dark performance panel drawn above the guest surfaces. */
class PerfOverlayView(
    context: Context,
    private val targetRate: Float,
    parts: Set<PerfOverlay.Part>,
    // The buffer the guest renders into, from the frame that owns the surfaces:
    // the DISP row reports this instead of the panel, so a 720p profile or a
    // render scale is what the counter shows. Null falls back to the panel.
    private val renderSize: (() -> IntArray)? = null,
) : View(context) {
    private var showFps = PerfOverlay.Part.Fps in parts
    private var showFrameTime = PerfOverlay.Part.FrameTime in parts
    private var showCpu = PerfOverlay.Part.Cpu in parts
    private var showRam = PerfOverlay.Part.Ram in parts
    private var showGpu = PerfOverlay.Part.Gpu in parts
    private var showBattery = PerfOverlay.Part.Battery in parts
    private var showDisplay = PerfOverlay.Part.Display in parts
    private var showDevice = PerfOverlay.Part.Device in parts
    private val scale = PerfOverlay.size(context) / 100f
    private val backgroundAlpha = PerfOverlay.background(context) * 255 / 100
    private val textAlpha = PerfOverlay.textOpacity(context) * 255 / 100
    private val rgb = PerfOverlay.rgb(context)
    // One turn of the colours takes from 12 seconds down to 1.
    private val rgbPeriod = 12_000L - PerfOverlay.rgbSpeed(context) * 110L
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var batteryDegrees: Float? = null
    private val format = PerfOverlay.number(context, "format", 2)
    private val valuesRight = PerfOverlay.flag(context, "values_right", false)
    private val fpsColors = PerfOverlay.flag(context, "fps_colors", true)
    private val rounded = PerfOverlay.flag(context, "rounded", true)
    private val showAverage = PerfOverlay.flag(context, "average", true)
    private val showTemperature = PerfOverlay.flag(context, "temperature", true)
    private val draggable = PerfOverlay.flag(context, "drag", false)
    private val interval = PerfOverlay.number(context, "interval", 400)
    private val accent = PerfOverlay.number(context, "accent", 0xFF33B5E5.toInt())
    private val sensors = Sensors(PerfOverlay.flag(context, "root", false), interval.toLong())
    private var due = 0L
    private var memoryPercent: Int? = null
    private var memoryNumber: String? = null
    private var batteryPercent: Int? = null
    private var batteryCharge: String? = null
    private var gpuBusy: Long? = null
    private var gpuMhz: Long? = null
    private val panel = android.graphics.RectF()
    private var grip: View? = null
    private val density = resources.displayMetrics.density * scale
    private val scaledDensity = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics,
    ) * scale
    private val labelSize = 9f * scaledDensity
    private val valueSize = 9.5f * scaledDensity
    private val rightLineHeight = labelSize * 1.35f
    private val rowHeight = valueSize * 1.5f

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = labelSize
        color = COLOR_LABEL
        setShadowLayer(1.5f * density, 0f, 0.5f * density, COLOR_SHADOW)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = valueSize
        color = COLOR_TEXT
        setShadowLayer(1.5f * density, 0f, 0.5f * density, COLOR_SHADOW)
    }
    private val dimValuePaint = Paint(valuePaint).apply { color = COLOR_DIM }
    private val statusPaint = Paint(valuePaint)
    private val unitPaint = Paint(labelPaint)
    private val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textSize = 20f * scaledDensity
        color = COLOR_TEXT
        setShadowLayer(2f * density, 0f, 0.5f * density, COLOR_SHADOW)
    }
    private val accentPaint = Paint().apply {
        color = COLOR_ACCENT
        style = Paint.Style.FILL
    }
    private val graphPaint = Paint().apply {
        color = COLOR_GRAPH_BG
        style = Paint.Style.FILL
    }
    private val graphBorderPaint = Paint().apply {
        color = COLOR_GRAPH_BORDER
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val graphLinePaint = Paint().apply {
        color = COLOR_GRAPH_LINE
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    private val barPaint = Paint().apply { style = Paint.Style.FILL }

    private val handler = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext
    private val cpuSampler = CpuSampler()
    private val gpuReader = GpuReader()
    private val hasGpu: Boolean
        get() = showGpu && gpuReader.available

    private val frameTimes = LongArray(512)
    private val intervals = FloatArray(512)
    private val intervalEnds = LongArray(512)
    private val sortScratch = FloatArray(512)

    private var active = false
    private var attached = false
    private var ticks = 0

    private var liveFps: Float? = null
    private var avgFps: Float? = null
    private var lowFps: Float? = null
    private var frameMs: Float? = null
    private var intervalCount = 0

    private var cpuText = "—"
    private var displayText = "—"

    private val ticker = object : Runnable {
        override fun run() {
            if (!active || !attached) return
            sample()
            invalidate()
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    private val shimmer = object : Runnable {
        override fun run() {
            if (!active || !attached) return
            val hue = (SystemClock.uptimeMillis() % rgbPeriod) * 360f / rgbPeriod
            accentPaint.color = Color.HSVToColor(floatArrayOf(hue, 0.85f, 1f))
            invalidate()
            handler.postDelayed(this, 50L)
        }
    }

    init {
        accentPaint.color = accent
        graphLinePaint.color = (accent and 0xFFFFFF) or (0xCC shl 24)
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    // Keep the overlay from subtracting a full-screen rect from the SurfaceView transparent hole.
    override fun gatherTransparentRegion(region: Region?): Boolean = false

    fun setActive(active: Boolean) {
        if (this.active == active) return
        this.active = active
        if (active && attached) {
            startTicker()
        } else {
            handler.removeCallbacks(ticker)
            handler.removeCallbacks(shimmer)
            sensors.stop()
            removeGrip()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        if (active) startTicker()
    }

    override fun onDetachedFromWindow() {
        attached = false
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(shimmer)
        sensors.stop()
        removeGrip()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    private fun startTicker() {
        handler.removeCallbacks(ticker)
        if (showTemperature || format != 0) sensors.start()
        ticker.run()
        if (rgb) {
            handler.removeCallbacks(shimmer)
            shimmer.run()
        }
    }

    private fun sample() {
        val now = SystemClock.uptimeMillis()
        val numbers = now >= due
        if (numbers) due = now + interval - INTERVAL_MS / 2
        if (showFps || showFrameTime || showAverage) {
            // The graph moves on every tick, the numbers at the chosen pace.
            val live = liveFps
            val average = avgFps
            val low = lowFps
            val frame = frameMs
            sampleFrames()
            if (!numbers && live != null && liveFps != null) {
                liveFps = live
                avgFps = average
                lowFps = low
                frameMs = frame
            }
        }
        if (!numbers) return
        if (showCpu) cpuSampler.sample()?.let { cpuText = it }
        if (ticks % 3 == 0) {
            if (showRam) sampleMemory()
            if (showBattery) sampleBattery()
            if (showDisplay) sampleDisplay()
        }
        if (hasGpu) {
            gpuReader.read()?.let {
                gpuBusy = it.first
                gpuMhz = it.second
            }
        }
        ticks++
    }

    private fun sampleFrames() {
        var count = runCatching { GuestNatives.perfFrames(frameTimes) }.getOrDefault(0)
        // An engine that swaps around the container is only seen from Java.
        if (count < 2 || System.nanoTime() - frameTimes[count - 1] > STALE_NS) {
            count = GuestPresent.frameTimes(frameTimes)
        }
        intervalCount = 0
        if (count < 2) {
            liveFps = null
            avgFps = null
            lowFps = null
            frameMs = null
            return
        }
        val newest = frameTimes[count - 1]
        val now = System.nanoTime()
        if (newest <= 0L || now - newest > STALE_NS) {
            liveFps = null
            avgFps = null
            lowFps = null
            frameMs = null
            return
        }
        var first = count - 1
        while (first > 0 && newest - frameTimes[first - 1] <= WINDOW_NS) {
            first--
        }
        var index = if (first > 0) first else 1
        var total = 0f
        while (index < count) {
            val delta = frameTimes[index] - frameTimes[index - 1]
            index++
            if (delta <= 0L || delta >= 1_000_000_000L) continue
            val ms = delta / 1_000_000f
            intervals[intervalCount] = ms
            intervalEnds[intervalCount] = frameTimes[index - 1]
            intervalCount++
            total += ms
        }
        if (intervalCount == 0) {
            liveFps = null
            avgFps = null
            lowFps = null
            frameMs = null
            return
        }
        val avgMs = total / intervalCount
        avgFps = 1000f / avgMs
        frameMs = intervals[intervalCount - 1]

        val liveStart = newest - 1_000_000_000L
        var liveCount = 0
        var liveTotal = 0f
        for (i in 0 until intervalCount) {
            if (intervalEnds[i] >= liveStart) {
                liveTotal += intervals[i]
                liveCount++
            }
        }
        liveFps = if (liveCount > 0) 1000f / (liveTotal / liveCount) else 1000f / frameMs!!

        System.arraycopy(intervals, 0, sortScratch, 0, intervalCount)
        Arrays.sort(sortScratch, 0, intervalCount)
        val worstCount = max(1, (intervalCount + 99) / 100)
        var worstTotal = 0f
        for (i in intervalCount - worstCount until intervalCount) {
            worstTotal += sortScratch[i]
        }
        lowFps = 1000f / (worstTotal / worstCount)
    }

    private fun sampleMemory() {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        if (info.totalMem <= 0L) return
        val used = info.totalMem - info.availMem
        memoryPercent = (used * 100 / info.totalMem).toInt()
        memoryNumber = "${formatBytes(used)} / ${formatBytes(info.totalMem)}"
    }

    private fun formatBytes(bytes: Long): String {
        val gib = 1024.0 * 1024.0 * 1024.0
        return if (bytes >= gib.toLong()) {
            String.format(Locale.US, "%.1f GB", bytes / gib)
        } else {
            String.format(Locale.US, "%d MB", bytes / (1024L * 1024L))
        }
    }

    private fun sampleBattery() {
        val intent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (intent == null) return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) {
            (level * 100f / scale).roundToInt().coerceIn(0, 100)
        } else {
            null
        }
        val tempTenths = if (intent.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) {
            intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        } else {
            0
        }
        val temp = if (tempTenths != 0 && tempTenths in -200..1000) tempTenths / 10f else null
        batteryDegrees = temp
        batteryPercent = percent
        val charge = appContext.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0
        batteryCharge = if (charge > 0) "${charge / 1000} ${word(R.string.panel_mah)}" else null
    }

    private fun sampleDisplay() {
        // The guest's own render buffer is the truth when the frame can answer:
        // the panel's pixels say nothing about what the engine actually shades.
        val rendered = renderSize?.invoke()
        if (rendered != null && rendered.size >= 2 && rendered[0] > 0 && rendered[1] > 0) {
            val hz = targetFps().roundToInt().coerceAtLeast(1)
            displayText = "${rendered[0]}x${rendered[1]} ${hz} ${word(R.string.panel_hz)}"
            return
        }
        val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val mode = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.mode
        val width: Int
        val height: Int
        val hz: Int
        if (mode != null) {
            width = mode.physicalWidth
            height = mode.physicalHeight
            hz = mode.refreshRate.roundToInt()
        } else {
            val metrics = resources.displayMetrics
            width = metrics.widthPixels
            height = metrics.heightPixels
            hz = targetFps().roundToInt()
        }
        displayText = if (width > 0 && height > 0) {
            "${width}x$height ${hz.coerceAtLeast(1)} ${word(R.string.panel_hz)}"
        } else {
            "—"
        }
    }

    private fun targetFps(): Float = targetRate.coerceIn(1f, 240f)

    private fun word(id: Int): String = context.getString(id)

    /** Percent, the figure behind it, or both, as chosen. */
    private fun pick(percent: String?, number: String?): String {
        val chosen = when (format) {
            0 -> listOfNotNull(percent ?: number)
            1 -> listOfNotNull(number ?: percent)
            else -> listOfNotNull(percent, number)
        }
        return if (chosen.isEmpty()) "—" else chosen.joinToString(" · ")
    }

    private fun clock(mhz: Long?): String? = mhz?.let {
        if (it >= 1000) {
            String.format(Locale.US, "%.2f %s", it / 1000f, word(R.string.panel_ghz))
        } else {
            "$it ${word(R.string.panel_mhz)}"
        }
    }

    private class Line(val label: String, val value: String, val heat: String?, val color: Int)

    private fun heat(label: String, value: String, degrees: Float?, warm: Float, hot: Float): Line {
        if (!showTemperature || degrees == null) return Line(label, value, null, 0)
        val color = when {
            degrees < warm -> COLOR_GREEN
            degrees < hot -> COLOR_ORANGE
            else -> COLOR_RED
        }
        return Line(label, value, "${degrees.roundToInt()}°C", color)
    }

    private fun fpsColor(fps: Float): Int {
        if (!fpsColors) return COLOR_TEXT
        val target = targetFps()
        return when {
            fps >= target * 0.9f -> COLOR_GREEN
            fps >= target * 0.6f -> COLOR_ORANGE
            else -> COLOR_RED
        }
    }

    private fun frameColor(ms: Float): Int {
        if (!fpsColors) return accent
        val targetMs = 1000f / targetFps()
        return when {
            ms <= targetMs / 0.9f -> COLOR_GREEN
            ms <= targetMs / 0.6f -> COLOR_ORANGE
            else -> COLOR_RED
        }
    }

    /**
     * A panel-sized view, not a full-screen one.
     *
     * The panel is shown in a window of its own (see GuestFrame.showOverlayWindow),
     * and a full-screen window sits over the system keyboard: Android 15 blocks
     * every touch on a not-touchable window above the IME, so the keypad's keys
     * do not even light up. Sized to the panel, the window never reaches the
     * keyboard.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val padding = dp(5f)
        val bigHeight = bigPaint.fontMetrics.bottom - bigPaint.fontMetrics.top
        val headerHeight = if (showFps) max(bigHeight, rightLineHeight * 2f) else 0f
        val graphHeight = GRAPH_HEIGHT_DP * density
        var rows = 0
        if (showAverage && !showFps) rows++
        if (showCpu) rows++
        if (showRam) rows++
        if (hasGpu) rows++
        if (showBattery) rows++
        if (showDisplay) rows++
        var height = dp(6f) + padding
        if (showDevice) height += rowHeight * 2f
        height += headerHeight + dp(1.5f) + dp(3f)
        if (showFrameTime) height += rowHeight + dp(1f)
        height += graphHeight + dp(3f) + rows * rowHeight + padding + dp(6f)
        val width = max(dp(232f), dp(40f))
        setMeasuredDimension(width.toInt(), height.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        if (viewWidth <= 0f || viewHeight <= 0f) return

        val rows = ArrayList<Line>(6)
        if (showAverage && !showFps) {
            val average = avgFps?.let { String.format(Locale.US, "%.1f", it) } ?: "—"
            rows.add(Line(word(R.string.panel_average), average, null, 0))
        }
        if (showCpu) {
            val value = pick(cpuText.takeIf { it != "—" }, clock(sensors.cpuMhz))
            rows.add(heat(word(R.string.panel_cpu), value, sensors.cpuDegrees, 65f, 80f))
        }
        if (showRam) rows.add(Line(word(R.string.panel_ram), pick(memoryPercent?.let { "$it%" }, memoryNumber), null, 0))
        if (hasGpu) {
            val value = pick(gpuBusy?.let { "$it%" }, clock(gpuMhz))
            rows.add(heat(word(R.string.panel_gpu), value, sensors.gpuDegrees, 65f, 80f))
        }
        if (showBattery) {
            val value = pick(batteryPercent?.let { "$it%" }, batteryCharge)
            rows.add(heat(word(R.string.panel_battery), value, batteryDegrees, 40f, 45f))
        }
        if (showDisplay) rows.add(Line(word(R.string.panel_display), displayText, null, 0))
        if (!showDevice && !showFps && !showFrameTime && rows.isEmpty()) return

        val target = targetFps()
        val targetMs = 1000f / target
        val padding = dp(5f)
        val gap = dp(6f)
        var labelWidth = 0f
        if (showFrameTime) labelWidth = labelPaint.measureText(word(R.string.panel_frame))
        for (row in rows) labelWidth = max(labelWidth, labelPaint.measureText(row.label))
        var wanted = dp(182f)
        for (row in rows) {
            val length = valuePaint.measureText(row.value) +
                (row.heat?.let { gap + valuePaint.measureText(it) } ?: 0f)
            wanted = max(wanted, padding * 2f + labelWidth + dp(4f) + length)
        }
        val panelWidth = min(viewWidth, wanted)
        val position = PerfOverlay.position(context)
        val left = position.getFloat("x", dp(6f)).coerceIn(0f, max(0f, viewWidth - panelWidth))
        val top = position.getFloat("y", dp(6f)).coerceIn(0f, max(0f, viewHeight - dp(40f)))
        if (panelWidth <= 0f) return
        val innerLeft = left + padding
        val innerRight = left + panelWidth - padding
        val innerWidth = innerRight - innerLeft
        if (innerWidth <= 0f) return

        val bigHeight = bigPaint.fontMetrics.bottom - bigPaint.fontMetrics.top
        val headerHeight = if (showFps) max(bigHeight, rightLineHeight * 2f) else 0f
        val accentHeight = dp(1.5f)
        val deviceTop = top + padding
        val headerTop = deviceTop + if (showDevice) rowHeight * 2f else 0f
        val accentTop = headerTop + headerHeight
        val bodyTop = accentTop + accentHeight + dp(3f)
        val graphHeight = GRAPH_HEIGHT_DP * density
        val graphTop = if (showFrameTime) bodyTop + rowHeight + dp(1f) else bodyTop
        val graphBottom = graphTop + graphHeight
        val rowsTop = if (showFrameTime) graphBottom + dp(3f) else bodyTop
        val bottom = rowsTop + rows.size * rowHeight + padding
        if (backgroundAlpha > 0) {
            backgroundPaint.color = backgroundAlpha shl 24
            val corner = if (rounded) dp(12f) else 0f
            canvas.drawRoundRect(left, top, left + panelWidth, bottom, corner, corner, backgroundPaint)
        }
        panel.set(left, top, left + panelWidth, bottom)
        if (draggable) post { placeGrip() }
        // Everything above the background fades together.
        canvas.saveLayerAlpha(left, top, left + panelWidth, bottom + padding, textAlpha)
        if (showDevice) {
            val baseline = deviceTop - valuePaint.fontMetrics.top
            canvas.drawText(Build.MODEL, innerLeft, baseline, valuePaint)
            canvas.drawText(processor(), innerLeft, baseline + rowHeight, labelPaint)
        }
        canvas.drawRect(left, accentTop, left + panelWidth, accentTop + accentHeight, accentPaint)

        if (showFps) {
            val bigBaseline = headerTop - bigPaint.fontMetrics.top
            val live = liveFps
            val fpsText = live?.let { String.format(Locale.US, "%.0f", it) } ?: "—"
            bigPaint.color = live?.let { fpsColor(it) } ?: COLOR_DIM
            canvas.drawText(fpsText, innerLeft, bigBaseline, bigPaint)
            val unitX = innerLeft + bigPaint.measureText(fpsText) + dp(4f)
            canvas.drawText("FPS", unitX, bigBaseline, unitPaint)

            val rightPaint = Paint(valuePaint)
            var rightBaseline = headerTop - valuePaint.fontMetrics.top
            val avg = avgFps
            if (showAverage) {
                drawPair(
                    canvas, innerRight, rightBaseline, word(R.string.panel_average),
                    avg?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                    if (avg != null) rightPaint else dimValuePaint,
                )
                rightBaseline += rightLineHeight
            }
            val low = lowFps
            drawPair(
                canvas, innerRight, rightBaseline, word(R.string.panel_low),
                low?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                if (low != null) rightPaint else dimValuePaint,
            )
        }

        val valueX = innerLeft + labelWidth + dp(4f)

        if (showFrameTime) {
            val bodyBaseline = bodyTop - valuePaint.fontMetrics.top
            canvas.drawText(word(R.string.panel_frame), innerLeft, bodyBaseline, labelPaint)
            val currentMs = frameMs
            if (currentMs != null) {
                statusPaint.color = frameColor(currentMs)
                canvas.drawText(
                    String.format(Locale.US, "%.1f ", currentMs) + word(R.string.panel_ms),
                    valueX, bodyBaseline, statusPaint,
                )
            } else {
                canvas.drawText("—", valueX, bodyBaseline, dimValuePaint)
            }
            drawPair(
                canvas, innerRight, bodyBaseline, word(R.string.panel_target),
                target.roundToInt().toString(), valuePaint,
            )

            canvas.drawRect(innerLeft, graphTop, innerRight, graphBottom, graphPaint)
            var maxMs = 0f
            for (i in 0 until intervalCount) maxMs = max(maxMs, intervals[i])
            val scaleMs = max(20f, max(maxMs * 1.05f, targetMs * 2f)).coerceAtMost(100f)
            val graphWidth = innerRight - innerLeft
            if (intervalCount > 0) {
                val step = dp(2f)
                val barCount = (graphWidth / step).toInt().coerceAtLeast(1)
                val barWidth = max(1f, step - dp(0.75f))
                val shown = min(barCount, intervalCount)
                val offset = barCount - shown
                val start = intervalCount - shown
                for (i in 0 until shown) {
                    val ms = intervals[start + i]
                    val heightFraction = (ms / scaleMs).coerceIn(0f, 1f)
                    val barHeight = max(1f, heightFraction * (graphHeight - 1f))
                    val x = innerLeft + (offset + i) * step
                    barPaint.color = frameColor(ms)
                    canvas.drawRect(x, graphBottom - barHeight, x + barWidth, graphBottom, barPaint)
                }
            }
            val targetY = graphBottom - (targetMs / scaleMs).coerceIn(0f, 1f) * (graphHeight - 1f)
            canvas.drawLine(innerLeft, targetY, innerRight, targetY, graphLinePaint)
            canvas.drawRect(innerLeft, graphTop, innerRight, graphBottom, graphBorderPaint)
        }

        var rowTop = rowsTop
        val metricsTop = valuePaint.fontMetrics.top
        for (row in rows) {
            val baseline = rowTop - metricsTop
            canvas.drawText(row.label, innerLeft, baseline, labelPaint)
            val length = valuePaint.measureText(row.value) +
                (row.heat?.let { gap + valuePaint.measureText(it) } ?: 0f)
            val start = if (valuesRight) innerRight - length else valueX
            canvas.drawText(row.value, start, baseline, if (row.value == "—") dimValuePaint else valuePaint)
            if (row.heat != null) {
                statusPaint.color = row.color
                canvas.drawText(row.heat, start + valuePaint.measureText(row.value) + gap, baseline, statusPaint)
            }
            rowTop += rowHeight
        }
        canvas.restore()
    }

    /** A window the size of the panel that takes the drag; the panel's own takes none. */
    private fun placeGrip() {
        if (!active || !attached || visibility != VISIBLE) return
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val token = applicationWindowToken ?: return
        val x = panel.left.toInt()
        val y = panel.top.toInt()
        val w = panel.width().toInt()
        val h = panel.height().toInt()
        grip?.let {
            val params = it.layoutParams as WindowManager.LayoutParams
            if (params.x != x || params.y != y || params.width != w || params.height != h) {
                params.x = x
                params.y = y
                params.width = w
                params.height = h
                runCatching { manager.updateViewLayout(it, params) }
            }
            return
        }
        val params = WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        params.token = token
        params.gravity = Gravity.TOP or Gravity.START
        params.x = x
        params.y = y
        if (Build.VERSION.SDK_INT >= 30) {
            params.fitInsetsTypes = 0
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        val view = View(context)
        var startX = 0f
        var startY = 0f
        var downX = 0f
        var downY = 0f
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = panel.left
                    startY = panel.top
                    downX = event.rawX
                    downY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    PerfOverlay.position(context).edit()
                        .putFloat("x", startX + event.rawX - downX)
                        .putFloat("y", startY + event.rawY - downY)
                        .apply()
                    invalidate()
                }
            }
            true
        }
        runCatching { manager.addView(view, params) }.onSuccess { grip = view }
    }

    private fun removeGrip() {
        val view = grip ?: return
        grip = null
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        runCatching { manager?.removeViewImmediate(view) }
    }

    private fun processor(): String {
        if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL != Build.UNKNOWN) {
            val maker = Build.SOC_MANUFACTURER.takeIf { it != Build.UNKNOWN }.orEmpty()
            return "$maker ${Build.SOC_MODEL}".trim()
        }
        return Build.HARDWARE
    }

    private fun drawPair(
        canvas: Canvas,
        right: Float,
        baseline: Float,
        label: String,
        value: String,
        valuePaint: Paint,
    ) {
        val valueWidth = valuePaint.measureText(value)
        val valueX = right - valueWidth
        canvas.drawText(value, valueX, baseline, valuePaint)
        val labelRight = valueX - dp(4f)
        canvas.drawText(label, labelRight - labelPaint.measureText(label), baseline, labelPaint)
    }

    private fun dp(value: Float): Float = value * density

    private class CpuSampler {
        private var prevProcessMs = -1L
        private var prevBusy = -1L
        private var prevTotal = -1L
        private var prevNanos = 0L
        private var hasSystem = false

        fun sample(): String? {
            val processMs = runCatching { Process.getElapsedCpuTime() }.getOrNull() ?: return null
            val system = readSystemJiffies()
            val now = System.nanoTime()
            if (prevProcessMs < 0L || now <= prevNanos) {
                prevProcessMs = processMs
                prevNanos = now
                if (system != null) {
                    prevBusy = system.first
                    prevTotal = system.second
                    hasSystem = true
                }
                return null
            }
            val elapsedMs = (now - prevNanos) / 1_000_000.0
            if (elapsedMs <= 0.0) return null
            val deltaProcess = (processMs - prevProcessMs).coerceAtLeast(0L)
            val processPercent = deltaProcess / elapsedMs * 100.0
            var systemPercent: Double? = null
            if (system != null) {
                if (hasSystem && prevBusy >= 0L && prevTotal >= 0L) {
                    val deltaTotal = system.second - prevTotal
                    val deltaBusy = system.first - prevBusy
                    if (deltaTotal > 0L && deltaBusy >= 0L) {
                        systemPercent = (deltaBusy.toDouble() / deltaTotal.toDouble() * 100.0)
                            .coerceIn(0.0, 100.0)
                    }
                }
                prevBusy = system.first
                prevTotal = system.second
                hasSystem = true
            }
            prevProcessMs = processMs
            prevNanos = now
            return if (systemPercent != null) {
                String.format(Locale.US, "%.0f%% / %.0f%% sys", processPercent, systemPercent)
            } else {
                String.format(Locale.US, "%.0f%%", processPercent)
            }
        }

        private fun readSystemJiffies(): Pair<Long, Long>? = runCatching {
            val reader = File("/proc/stat").bufferedReader()
            val line = reader.use { it.readLine() } ?: return null
            val tokens = line.trim().split(Regex("\\s+"))
            if (tokens.size < 9 || tokens[0] != "cpu") return null
            var total = 0L
            for (i in 1..8) total += tokens[i].toLongOrNull() ?: 0L
            val idle = (tokens[4].toLongOrNull() ?: 0L) + (tokens[5].toLongOrNull() ?: 0L)
            Pair((total - idle).coerceAtLeast(0L), total.coerceAtLeast(0L))
        }.getOrNull()
    }

    /**
     * The processor's clock and the temperatures, read on a thread of their own.
     * Where the system hides them from apps, root reads them if that was allowed.
     */
    private class Sensors(private val root: Boolean, private val pause: Long) {
        @Volatile var cpuMhz: Long? = null
        @Volatile var cpuDegrees: Float? = null
        @Volatile var gpuDegrees: Float? = null

        @Volatile private var worker: Thread? = null

        fun start() {
            if (worker != null) return
            val next = Thread({ run() }, "perf-sensors")
            next.isDaemon = true
            worker = next
            next.start()
        }

        fun stop() {
            worker?.interrupt()
            worker = null
        }

        private fun run() {
            val self = Thread.currentThread()
            var shell: java.lang.Process? = null
            try {
                var cpu = directZones("cpu")
                var gpu = directZones("gpu")
                var output: java.io.BufferedReader? = null
                var input: java.io.OutputStream? = null
                fun ask(command: String): List<String> {
                    val to = input ?: return emptyList()
                    val from = output ?: return emptyList()
                    to.write("$command; echo __END__\n".toByteArray())
                    to.flush()
                    val lines = ArrayList<String>()
                    while (true) {
                        val line = from.readLine() ?: return emptyList()
                        if (line.endsWith("__END__")) return lines
                        lines.add(line.trim())
                    }
                }
                var rootCpu = emptyList<String>()
                var rootGpu = emptyList<String>()
                if (root && (cpu.isEmpty() || gpu.isEmpty())) {
                    val started = ProcessBuilder("su").redirectErrorStream(true).start()
                    shell = started
                    input = started.outputStream
                    output = started.inputStream.bufferedReader()
                    val zones = ask(
                        "for z in /sys/class/thermal/thermal_zone*; do " +
                            "echo \"\$(cat \$z/type) \$z/temp\"; done 2>/dev/null",
                    ).map { it.split(' ') }.filter { it.size == 2 }
                    rootCpu = zones.filter { it[0].contains("cpu", true) }.map { it[1] }
                    rootGpu = zones.filter { it[0].contains("gpu", true) }.map { it[1] }
                }
                val clocks = (0 until 16).map { File("/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq") }
                while (worker === self) {
                    cpuMhz = clocks.mapNotNull { read(it) }.maxOrNull()?.let { it / 1000 }
                    cpuDegrees = if (cpu.isNotEmpty()) {
                        hottest(cpu.mapNotNull { read(it)?.toFloat() })
                    } else if (rootCpu.isNotEmpty()) {
                        hottest(ask("cat ${rootCpu.joinToString(" ")} 2>/dev/null").mapNotNull { it.toFloatOrNull() })
                    } else {
                        null
                    }
                    gpuDegrees = if (gpu.isNotEmpty()) {
                        hottest(gpu.mapNotNull { read(it)?.toFloat() })
                    } else if (rootGpu.isNotEmpty()) {
                        hottest(ask("cat ${rootGpu.joinToString(" ")} 2>/dev/null").mapNotNull { it.toFloatOrNull() })
                    } else {
                        null
                    }
                    Thread.sleep(max(pause, 500L))
                }
            } catch (_: InterruptedException) {
                // The panel was hidden.
            } catch (_: Exception) {
                // No root, or a sensor that went away: the rows do without.
            } finally {
                runCatching { shell?.destroy() }
            }
        }

        private fun directZones(name: String): List<File> = runCatching {
            File("/sys/class/thermal").listFiles().orEmpty()
                .filter { it.name.startsWith("thermal_zone") }
                .filter { zone -> runCatching { File(zone, "type").readText() }.getOrDefault("").contains(name, true) }
                .map { File(it, "temp") }
                .filter { read(it) != null }
        }.getOrDefault(emptyList())

        private fun read(file: File): Long? =
            runCatching { file.readText().trim().toLong() }.getOrNull()

        // Most drivers count thousandths of a degree.
        private fun hottest(values: List<Float>): Float? = values
            .map { if (it > 1000f) it / 1000f else it }
            .filter { it > 0f && it < 150f }
            .maxOrNull()
    }

    private class GpuReader {
        private val busyPaths = listOf(
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/kgsl/kgsl-3d0/gpu_utilization",
        )
        private val freqPaths = listOf(
            "/sys/class/kgsl/kgsl-3d0/gpuclk",
            "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
            "/sys/kernel/gpu/gpu_freq",
        )
        private var busyPath: String? = null
        private var freqPath: String? = null

        val available: Boolean
            get() = busyPath != null || freqPath != null

        init {
            for (path in busyPaths) {
                if (readNumber(path) != null) {
                    busyPath = path
                    break
                }
            }
            for (path in freqPaths) {
                if (readNumber(path) != null) {
                    freqPath = path
                    break
                }
            }
            if (freqPath == null) {
                val dir = File("/sys/class/devfreq")
                val entries = runCatching { dir.listFiles() }.getOrNull()
                if (entries != null) {
                    for (entry in entries) {
                        val name = entry.name.lowercase(Locale.US)
                        if (!name.contains("gpu") && !name.contains("kgsl") &&
                            !name.contains("g3d") && !name.contains("mali")
                        ) {
                            continue
                        }
                        val candidate = File(entry, "cur_freq").absolutePath
                        if (readNumber(candidate) != null) {
                            freqPath = candidate
                            break
                        }
                    }
                }
            }
        }

        fun read(): Pair<Long?, Long?>? {
            val busy = busyPath?.let { readNumber(it) }?.coerceIn(0L, 100L)
            val rawFreq = freqPath?.let { readNumber(it) }
            val freqMhz = rawFreq?.let {
                when {
                    it >= 10_000_000L -> it / 1_000_000L
                    it >= 10_000L -> it / 1_000L
                    else -> it
                }
            }
            if (busy == null && freqMhz == null) return null
            return busy to freqMhz
        }

        private fun readNumber(path: String): Long? = runCatching {
            val text = File(path).readText()
            Regex("-?\\d+").find(text)?.value?.toLongOrNull()
        }.getOrNull()
    }

    private companion object {
        const val INTERVAL_MS = 200L
        const val GRAPH_HEIGHT_DP = 22f
        const val STALE_NS = 1_200_000_000L
        const val WINDOW_NS = 3_000_000_000L

        val COLOR_TEXT = 0xFFFFFFFF.toInt()
        val COLOR_DIM = 0xFFAAAAAA.toInt()
        val COLOR_LABEL = 0xFFAAAAAA.toInt()
        val COLOR_GREEN = 0xFF99CC00.toInt()
        val COLOR_ORANGE = 0xFFFFBB33.toInt()
        val COLOR_RED = 0xFFFF4444.toInt()
        val COLOR_ACCENT = 0xFF33B5E5.toInt()
        val COLOR_SHADOW = 0xE0000000.toInt()
        val COLOR_GRAPH_BG = 0x1A000000.toInt()
        val COLOR_GRAPH_BORDER = 0x40333333.toInt()
        val COLOR_GRAPH_LINE = 0xCC33B5E5.toInt()
    }
}
