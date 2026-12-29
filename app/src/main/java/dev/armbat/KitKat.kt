package dev.armbat

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Roboto as Android 4.4 shipped it. The platform's current Roboto has
 * different weights and metrics, so the 4.4 faces are bundled instead of
 * relying on the system family.
 */
internal val KitKatFont = FontFamily(
    Font(R.font.roboto_regular, FontWeight.Normal),
    Font(R.font.roboto_bold, FontWeight.Bold),
    Font(R.font.roboto_light, FontWeight.Light),
    Font(R.font.roboto_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.roboto_bolditalic, FontWeight.Bold, FontStyle.Italic),
)

/** AOSP's serif face, used for the search wordmark. */
internal val KitKatSerif = FontFamily(Font(R.font.droidserif_regular, FontWeight.Normal))

internal val KitKatCondensed = FontFamily(
    Font(R.font.robotocondensed_regular, FontWeight.Normal),
    Font(R.font.robotocondensed_bold, FontWeight.Bold),
    Font(R.font.robotocondensed_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.robotocondensed_bolditalic, FontWeight.Bold, FontStyle.Italic),
)

/** Resolves a nine-patch resource into a mutable drawable for [ninePatchBackground]. */
@Composable
internal fun rememberNinePatch(@DrawableRes id: Int): Drawable {
    val context = LocalContext.current
    return remember(context, id) {
        val drawable = context.getDrawable(id) ?: error("missing drawable $id")
        drawable.mutate()
    }
}

/**
 * Draws the drawable as a nine-patch stretched to the composable. Compose's
 * painterResource rasterises .9.png as a plain bitmap, which distorts the
 * corners; going through the platform NinePatchDrawable keeps them intact.
 */
internal fun Modifier.ninePatchBackground(drawable: Drawable): Modifier = drawBehind {
    drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
    drawable.draw(drawContext.canvas.nativeCanvas)
}

/** A clickable with the stock Holo dark pressed selector behind the content. */
@Composable
internal fun Modifier.kitKatClickable(
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val pressedBackground = rememberNinePatch(R.drawable.list_selector_pressed_holo_dark)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val base = if (enabled && pressed) ninePatchBackground(pressedBackground) else this
    return base.clickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        onClick = withTouchSound(onClick),
    )
}

internal fun withTouchSound(onClick: () -> Unit): () -> Unit = {
    TouchSound.play()
    onClick()
}

/** Stock Holo dark horizontal progress bar (track + blue primary fill). */
@Composable
internal fun KitKatProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val track = rememberNinePatch(R.drawable.progress_bg_holo_dark)
    val fill = rememberNinePatch(R.drawable.progress_primary_holo_dark)
    Box(modifier.height(8.dp)) {
        Box(Modifier.fillMaxSize().ninePatchBackground(track))
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .ninePatchBackground(fill),
        )
    }
}

/**
 * Android's nine-patch drawable carries the content padding declared by its
 * bottom/right marker lines. A View applies it automatically; drawing the
 * drawable manually does not, so children would sit over the shadow margins
 * and their touch highlights would spill outside the visible panel.
 */
@Composable
internal fun rememberNinePatchPadding(@DrawableRes id: Int): PaddingValues {
    val context = LocalContext.current
    val density = LocalDensity.current
    return remember(context, id, density) {
        val drawable = context.getDrawable(id)?.mutate() ?: error("missing drawable $id")
        val rect = Rect()
        if (drawable.getPadding(rect)) {
            with(density) {
                PaddingValues(
                    start = rect.left.toDp(),
                    top = rect.top.toDp(),
                    end = rect.right.toDp(),
                    bottom = rect.bottom.toDp(),
                )
            }
        } else {
            PaddingValues(0.dp)
        }
    }
}

/** The Holo dark alert panel, corners and drop shadow included. */
@Composable
internal fun Modifier.kitKatDialog(): Modifier {
    val background = rememberNinePatch(R.drawable.dialog_full_holo_dark)
    return ninePatchBackground(background).padding(rememberNinePatchPadding(R.drawable.dialog_full_holo_dark))
}

/** The Holo dark popup menu panel. */
@Composable
internal fun Modifier.kitKatPopup(): Modifier {
    val background = rememberNinePatch(R.drawable.menu_popup_panel_holo_dark)
    return ninePatchBackground(background).padding(rememberNinePatchPadding(R.drawable.menu_popup_panel_holo_dark))
}

/** Holo dark EditText background with its built-in content inset. */
@Composable
internal fun Modifier.kitKatTextArea(): Modifier {
    val background = rememberNinePatch(R.drawable.textfield_default_holo_dark)
    return ninePatchBackground(background).padding(rememberNinePatchPadding(R.drawable.textfield_default_holo_dark))
}

/** The solid dark action bar with its blue accent rule. */
@Composable
internal fun Modifier.kitKatActionBar(): Modifier {
    val background = rememberNinePatch(R.drawable.ab_solid_dark_holo)
    return ninePatchBackground(background)
}

/**
 * The KitKat status bar, drawn by the app because the real platform bar is
 * hidden. It mirrors the reference: signal triangles, battery and the clock
 * grouped at the right over a 24 dp strip. Which of those appear, their colour
 * and the strip's colour and opacity all come from [customization].
 */
@Composable
fun KitKatStatusBar(
    customization: StatusBarCustomization,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var time by remember { mutableStateOf(formatStatusTime(context, customization.seconds)) }
    var battery by remember { mutableStateOf(readBattery(context)) }
    var link by remember { mutableStateOf(readLink(context)) }
    LaunchedEffect(context, customization.seconds) {
        while (true) {
            time = formatStatusTime(context, customization.seconds)
            battery = readBattery(context)
            link = readLink(context)
            // A ticking clock needs a faster refresh than a static one.
            delay(if (customization.seconds) 1_000L else 15_000L)
        }
    }
    val foreground = customization.foregroundColor.resolve(customization.foregroundCustom)
    val background = customization.backgroundColor
        .resolve(customization.backgroundCustom)
        .copy(alpha = customization.backgroundAlpha.coerceIn(0, 255) / 255f)
    Row(
        modifier
            .fillMaxWidth()
            .height(24.dp)
            .background(background)
            .padding(end = 6.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (customization.sound) {
            Image(
                painter = painterResource(R.drawable.ic_settings_sound),
                contentDescription = null,
                colorFilter = ColorFilter.tint(foreground),
                modifier = Modifier.size(width = 16.dp, height = 16.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        val showWifi = customization.wifi && link == StatusLink.WIFI
        val showCell = customization.network && link == StatusLink.CELLULAR
        val showNoSim = (customization.wifi || customization.network) && link == StatusLink.NONE
        if (showWifi || showCell || showNoSim) {
            Image(
                painter = painterResource(
                    when {
                        showWifi -> R.drawable.stat_sys_wifi_signal_4_fully
                        showCell -> R.drawable.stat_sys_signal_4_fully
                        else -> R.drawable.stat_sys_no_sim
                    },
                ),
                contentDescription = null,
                colorFilter = ColorFilter.tint(foreground),
                modifier = Modifier.size(width = 19.dp, height = 18.dp),
            )
            Spacer(Modifier.width(1.dp))
        }
        if (customization.batteryPercent && battery.percent >= 0) {
            Text(
                "${battery.percent}%",
                color = foreground,
                fontSize = 13.sp,
                lineHeight = 14.sp,
                fontFamily = KitKatCondensed,
                maxLines = 1,
            )
            Spacer(Modifier.width(3.dp))
        }
        Image(
            painter = painterResource(batteryDrawable(battery)),
            contentDescription = null,
            colorFilter = ColorFilter.tint(foreground),
            modifier = Modifier.size(width = 10.dp, height = 21.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            time,
            color = foreground,
            fontSize = 15.sp,
            lineHeight = 16.sp,
            fontFamily = KitKatCondensed,
            maxLines = 1,
        )
    }
}

/** The clock as the era shows it: 24 hour where the device does, seconds on request. */
private fun formatStatusTime(context: Context, seconds: Boolean): String {
    val pattern = when {
        seconds && DateFormat.is24HourFormat(context) -> "H:mm:ss"
        seconds -> "h:mm:ss"
        DateFormat.is24HourFormat(context) -> "H:mm"
        else -> "h:mm"
    }
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
}

private data class StatusBattery(val percent: Int, val charging: Boolean)

private fun readBattery(context: Context): StatusBattery {
    val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val percent = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    val charging = runCatching { manager?.isCharging == true }.getOrDefault(false)
    return StatusBattery(percent, charging)
}

private enum class StatusLink { NONE, WIFI, CELLULAR }

private fun readLink(context: Context): StatusLink {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return StatusLink.NONE
    val network = manager.activeNetwork ?: return StatusLink.NONE
    val caps = manager.getNetworkCapabilities(network) ?: return StatusLink.NONE
    return when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> StatusLink.WIFI
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> StatusLink.CELLULAR
        else -> StatusLink.NONE
    }
}

private val BATTERY_LEVELS = intArrayOf(0, 15, 28, 43, 57, 71, 85, 100)
private val BATTERY_DRAWABLES = intArrayOf(
    R.drawable.stat_sys_battery_0,
    R.drawable.stat_sys_battery_15,
    R.drawable.stat_sys_battery_28,
    R.drawable.stat_sys_battery_43,
    R.drawable.stat_sys_battery_57,
    R.drawable.stat_sys_battery_71,
    R.drawable.stat_sys_battery_85,
    R.drawable.stat_sys_battery_100,
)

private fun batteryDrawable(state: StatusBattery): Int {
    if (state.charging) return R.drawable.stat_sys_battery_charge_anim0
    if (state.percent < 0) return R.drawable.stat_sys_battery_71
    var index = 0
    for (i in BATTERY_LEVELS.indices) {
        if (state.percent >= BATTERY_LEVELS[i]) index = i
    }
    return BATTERY_DRAWABLES[index]
}
