package com.sinjunyoung.omega.ui.esde

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.ClockSpec
import com.sinjunyoung.omega.esde.ComponentScope
import com.sinjunyoung.omega.esde.DateText
import com.sinjunyoung.omega.esde.HAlign
import com.sinjunyoung.omega.esde.HelpPrompt
import com.sinjunyoung.omega.esde.HelpSpec
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.OverlayBackground
import com.sinjunyoung.omega.esde.StatusSpec
import com.sinjunyoung.omega.esde.VAlign
import com.sinjunyoung.omega.esde.Vec2
import com.sinjunyoung.omega.esde.ViewOverlays
import com.sinjunyoung.omega.esde.applyLetterCase
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import kotlinx.coroutines.delay
import java.io.File
import java.util.Calendar

/** A help entry and what tapping it does (the same as pressing its button); null for the d-pad entries. */
class HelpAction(val prompt: HelpPrompt, val action: (() -> Unit)?)

/**
 * Where the help entries were last drawn, for touch: a tap on one does what its button does. The views ask [tap] first in
 * their own tap handling, so the overlay takes no touches itself.
 */
class OverlayHits {
    private class Hit(val inverse: Affine, val left: Float, val right: Float, val height: Float, val action: () -> Unit)

    @Volatile
    private var hits: List<Hit> = emptyList()

    internal fun set(list: List<Pair<Affine, HelpEntryBox>>) {
        hits = list.mapNotNull { (transform, box) ->
            val action = box.action ?: return@mapNotNull null
            val inverse = transform.invert() ?: return@mapNotNull null
            Hit(inverse, box.left, box.right, box.height, action)
        }
    }

    fun tap(offset: Offset): Boolean {
        for (hit in hits) {
            val x = hit.inverse.mapX(offset.x, offset.y)
            val y = hit.inverse.mapY(offset.x, offset.y)
            if (x >= hit.left && x <= hit.right && y >= 0f && y <= hit.height) {
                hit.action()
                return true
            }
        }
        return false
    }
}

internal class HelpEntryBox(val left: Float, val right: Float, val height: Float, val action: (() -> Unit)?)

private class HelpItem(val icon: ImageBitmap?, val iconSize: Vec2, val iconX: Float, val label: TextBox, val labelX: Float)

/** One helpsystem element laid out as HelpComponent::updateGrid does. */
private class HelpLayout(
    val spec: HelpSpec,
    val transform: Affine,
    val size: Vec2,
    val items: List<HelpItem>,
    val boxes: List<HelpEntryBox>,
)

private class StatusLayout(val spec: StatusSpec, val transform: Affine, val size: Vec2, val icons: List<Pair<ImageBitmap, Pair<Float, Vec2>>>, val text: Pair<TextBox, Float>?)

/** What SystemStatus reads on Android: Bluetooth on, Wi-Fi or cellular in use, and the battery. */
data class DeviceStatus(val bluetooth: Boolean, val wifi: Boolean, val cellular: Boolean, val battery: Int?, val charging: Boolean)

private fun readStatus(context: Context): DeviceStatus {
    val bluetooth = runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true }.getOrDefault(false)
    val capabilities = runCatching {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
    }.getOrNull()
    val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val present = battery?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false) == true
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    return DeviceStatus(
        bluetooth = bluetooth,
        wifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
        cellular = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
        battery = if (present && level >= 0 && scale > 0) level * 100 / scale else null,
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING,
    )
}

/**
 * The helpsystem, clock and systemstatus elements of the shown view, drawn above everything and never moved by
 * transitions, as Window renders them. Clocks show only when the clock is turned on (ES-DE's DisplayClock, off by
 * default); help entries only when help prompts are on.
 */
@Composable
fun EsdeOverlayLayer(
    overlays: ViewOverlays?,
    prompts: List<HelpAction>,
    screen: EsdeScreen,
    assets: EsdeAssets,
    builtins: File?,
    hits: OverlayHits,
) {
    overlays ?: return
    val context = LocalContext.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 32)

    // SystemStatus polls every 2.5 s on Android.
    var status by remember { mutableStateOf(readStatus(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2500)
            status = readStatus(context)
        }
    }
    // The clock text is checked every 500 ms.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val showClock = ThemeSettings.esdeClock
    if (showClock) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(500)
                now = System.currentTimeMillis()
            }
        }
    }

    val arranged = remember(prompts) {
        val byButton = prompts.associateBy { it.prompt.button }
        HelpSpec.arrange(prompts.map { it.prompt }).map { prompt ->
            // A joined up/down/left/right has no single action.
            HelpAction(prompt, byButton[prompt.button]?.action)
        }
    }
    val help = remember(overlays, arranged, builtins, ThemeSettings.esdeHelpPrompts) {
        if (!ThemeSettings.esdeHelpPrompts || builtins == null || arranged.isEmpty()) {
            emptyList()
        } else {
            overlays.help.filter { it.scope == ComponentScope.SHARED || it.scope == ComponentScope.VIEW }
                .map { helpLayout(it, arranged, assets, builtins, measurer, density) }
        }
    }
    SideEffect { hits.set(help.flatMap { layout -> layout.boxes.map { layout.transform to it } }) }

    val statuses = remember(overlays, status, builtins) {
        if (builtins == null) {
            emptyList()
        } else {
            overlays.statuses.filter { it.scope == ComponentScope.SHARED || it.scope == ComponentScope.VIEW }
                .mapNotNull { statusLayout(it, status, assets, builtins, measurer, density) }
        }
    }
    val clockMinute = if (showClock) now / 1000 else 0L
    val clocks = remember(overlays, showClock, clockMinute) {
        if (!showClock) {
            emptyList()
        } else {
            overlays.clocks.filter { it.scope == ComponentScope.SHARED || it.scope == ComponentScope.VIEW }.map { spec ->
                val text = clockText(spec.format, now)
                val box = EsdeTextLayout.measure(measurer, density, text, assets.font(spec.fontPath), spec.fontSize, 1f, spec.horizontalAlignment, spec.size?.takeIf { it.x != 0f || it.y != 0f })
                spec to box
            }
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        for (layout in help) {
            val spec = layout.spec
            background(layout.transform, layout.size, spec.background, spec.entrySpacing, spec.opacity)
            for (item in layout.items) {
                item.icon?.let { icon ->
                    val y = (layout.size.y - item.iconSize.y) / 2f
                    esdeImage(
                        layout.transform.translate(item.iconX, y), icon, ImageFrame(item.iconSize),
                        ImagePaint(color = spec.iconColor, colorEnd = spec.iconColor, opacity = spec.opacity),
                    )
                }
                val labelY = (layout.size.y - item.label.size.y) / 2f
                esdeText(layout.transform.translate(item.labelX, labelY), item.label.layout, item.label.size, VAlign.CENTER, spec.textColor, null, Vec2.Zero, 0f, spec.opacity)
            }
        }
        for ((spec, box) in clocks) {
            val transform = EsdeTransforms.component(Affine.Identity, spec.pos, box.size, spec.origin, 1f, spec.rotation, spec.rotationOrigin)
            background(transform, box.size, spec.background, 0f, spec.opacity)
            esdeText(transform, box.layout, box.size, spec.verticalAlignment, spec.color, null, Vec2.Zero, 0f, spec.opacity)
        }
        for (layout in statuses) {
            val spec = layout.spec
            background(layout.transform, layout.size, spec.background, 0f, spec.opacity)
            for ((icon, place) in layout.icons) {
                esdeImage(layout.transform.translate(place.first, 0f), icon, ImageFrame(place.second), ImagePaint(color = spec.color, colorEnd = spec.color, opacity = spec.opacity))
            }
            layout.text?.let { (box, x) ->
                esdeText(layout.transform.translate(x, (layout.size.y - box.size.y) / 2f), box.layout, box.size, VAlign.CENTER, spec.color, null, Vec2.Zero, 0f, spec.opacity)
            }
        }
    }
}

/** The background rectangle: from minus the left and top padding, grown by all four (less [trailing], help's last spacing). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.background(transform: Affine, size: Vec2, background: OverlayBackground, trailing: Float, opacity: Float) {
    if (!background.visible) {
        return
    }
    esdeRect(
        transform.translate(-background.paddingX.x, -background.paddingY.x),
        Vec2(size.x + background.paddingX.x + background.paddingX.y - trailing, size.y + background.paddingY.x + background.paddingY.y),
        background.color, background.colorEnd, background.horizontal, background.cornerRadius, opacity,
    )
}

/** Font::getLetterHeight: the height of 'S' at [size] px in the font at [path]. */
private fun letterHeight(path: String?, size: Float): Float {
    val typeface = path?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() } ?: Typeface.DEFAULT
    val paint = Paint().apply {
        this.typeface = typeface
        textSize = size
    }
    val bounds = Rect()
    paint.getTextBounds("S", 0, 1, bounds)
    return bounds.height().toFloat().takeIf { it > 0f } ?: (size * 0.7f)
}

private fun iconFor(assets: EsdeAssets, path: String, height: Float): Pair<ImageBitmap, Vec2>? {
    val source = assets.sourceSize(path) ?: return null
    val size = Vec2(height * source.x / source.y, height)
    return assets.bitmap(path, size.x, size.y)?.let { it to size }
}

private fun helpLayout(spec: HelpSpec, prompts: List<HelpAction>, assets: EsdeAssets, builtins: File, measurer: TextMeasurer, density: Density): HelpLayout {
    val rowHeight = letterHeight(spec.fontPath, spec.fontSize) * 1.25f
    val iconHeight = rowHeight * spec.iconScale
    val font = assets.font(spec.fontPath)
    val items = ArrayList<HelpItem>()
    val boxes = ArrayList<HelpEntryBox>()
    var x = 0f
    for (entry in prompts) {
        if (!spec.shows(entry.prompt.button)) {
            continue
        }
        val icon = spec.iconPath(entry.prompt.button, builtins)?.let { iconFor(assets, it, iconHeight) }
        val iconSize = icon?.second ?: Vec2(0f, iconHeight)
        val label = EsdeTextLayout.measure(measurer, density, applyLetterCase(entry.prompt.label, spec.letterCase), font, spec.textFontSize, 1f, HAlign.LEFT, null)
        val start = x
        if (spec.iconFirst) {
            items += HelpItem(icon?.first, iconSize, x, label, x + iconSize.x + spec.iconTextSpacing)
        } else {
            items += HelpItem(icon?.first, iconSize, x + label.size.x + spec.iconTextSpacing, label, x)
        }
        x += iconSize.x + spec.iconTextSpacing + label.size.x
        boxes += HelpEntryBox(start, x, rowHeight, entry.action)
        x += spec.entrySpacing
    }
    val size = Vec2(x, rowHeight)
    // The grid is placed at pos, moved right by the entry spacing times origin.x (the spacing after the last entry).
    val position = Vec2(spec.pos.x + spec.entrySpacing * spec.origin.x, spec.pos.y)
    val transform = EsdeTransforms.component(Affine.Identity, position, size, spec.origin, 1f, spec.rotation, spec.rotationOrigin)
    return HelpLayout(spec, transform, size, items, boxes)
}

private fun statusLayout(spec: StatusSpec, status: DeviceStatus, assets: EsdeAssets, builtins: File, measurer: TextMeasurer, density: Density): StatusLayout? {
    val shown = spec.entries.filter { entry ->
        when (entry) {
            "bluetooth" -> status.bluetooth
            "wifi" -> status.wifi
            "cellular" -> status.cellular
            "battery" -> status.battery != null
            else -> false
        }
    }
    if (shown.isEmpty()) {
        return null
    }
    val icons = ArrayList<Pair<ImageBitmap, Pair<Float, Vec2>>>()
    var x = 0f
    for ((index, entry) in shown.withIndex()) {
        val name = if (entry == "battery") StatusSpec.batteryIcon(status.battery ?: 100, status.charging) else entry
        iconFor(assets, spec.iconPath(name, builtins), spec.height)?.let { (bitmap, size) ->
            icons += bitmap to (x to size)
            x += Math.round(size.x).toFloat()
        }
        if (index != shown.lastIndex) {
            x += spec.entrySpacing
        }
    }
    var text: Pair<TextBox, Float>? = null
    if ("battery" in shown) {
        val box = EsdeTextLayout.measure(measurer, density, "${status.battery}%", assets.font(spec.fontPath), spec.textSize, 1f, HAlign.LEFT, null)
        text = box to x
        x += box.size.x
    }
    val size = Vec2(x, spec.height)
    val transform = EsdeTransforms.component(Affine.Identity, spec.pos, size, spec.origin, 1f, spec.rotation, spec.rotationOrigin)
    return StatusLayout(spec, transform, size, icons, text)
}

private fun clockText(format: String, now: Long): String {
    val calendar = Calendar.getInstance().apply { timeInMillis = now }
    return DateText.format(
        format, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH),
        calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), calendar.get(Calendar.SECOND),
    )
}
