package dev.armbat

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val COLUMNS = 4
private const val ROWS = 4
private const val ITEMS_PER_PAGE = COLUMNS * ROWS

/**
 * One cell of the home grid: an application, or a folder drawn over the apps it
 * holds. The grid is a flat list of these, so folders and apps page together.
 */
private sealed interface HomeEntry {
    data class App(val app: ApkInfo) : HomeEntry
    data class Folder(val folder: LauncherFolder) : HomeEntry
}

/**
 * The wallpaper of the reference launcher, rebuilt as gradients: a near-black
 * base with a cold glow along the top, teal in the lower left corner and a warm
 * red in the lower right. Drawing it keeps it sharp at any density and needs no
 * bitmap.
 */
@Composable
fun LauncherWallpaper(modifier: Modifier = Modifier) {
    val theme = LocalArmbatTheme.current
    val choice = LocalWallpaperChoice.current
    val context = LocalContext.current
    WallpaperArtwork(resolvedWallpaper(theme, choice, context).visual, modifier)
}

/** The grey search field of the era; it filters the library as it is typed. */
@Composable
fun SearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val frame = rememberNinePatch(R.drawable.search_frame)
    Box(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .ninePatchBackground(frame)
            .padding(start = 10.dp, end = 10.dp),
    ) {
        Row(
            Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_home_search_normal_holo),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        "Armbat",
                        color = HoloText.copy(alpha = 0.95f),
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Normal,
                        fontFamily = KitKatFont,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = HoloText,
                        fontSize = 16.sp,
                        fontFamily = KitKatFont,
                    ),
                    cursorBrush = SolidColor(HoloText),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            if (query.isNotEmpty()) {
                Text(
                    "×",
                    color = HoloText,
                    fontSize = 20.sp,
                    modifier = Modifier
                        .kitKatClickable { onQueryChange("") }
                        .padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
internal fun AppIcon(app: ApkInfo, modifier: Modifier = Modifier) {
    AppIcon(app.iconPath, app.label, modifier)
}

/**
 * The same icon for a caller that only knows where the bitmap is, such as the
 * activity that runs an archive in a process of its own: it never reads the
 * library, so it has no [ApkInfo] to hand over.
 */
@Composable
internal fun AppIcon(iconPath: String?, label: String, modifier: Modifier = Modifier) {
    val icon = rememberApkIcon(iconPath)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                label.take(1).uppercase(Locale.getDefault()),
                color = HoloText,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Decoded launcher icons, kept across recompositions and screens so a tile that
 * leaves and re-enters the viewport does not decode the same PNG again. The key
 * is the cached PNG's path, which already carries the package and the version,
 * so [clear] is what the icon-cache reset uses to drop stale files and their
 * in-memory copies together.
 */
internal object ApkIconCache {
    private val lru = LruCache<String, ImageBitmap>(64)

    fun get(path: String): ImageBitmap? = lru.get(path)

    fun put(path: String, bitmap: ImageBitmap) {
        lru.put(path, bitmap)
    }

    fun clear() {
        lru.evictAll()
    }
}

@Composable
fun rememberApkIcon(app: ApkInfo): ImageBitmap? = rememberApkIcon(app.iconPath)

/**
 * The bitmap of a cached icon, decoded off the main thread once and then held
 * in [ApkIconCache]. A path that was already decoded returns its bitmap
 * synchronously, so scrolling back over a seen tile never flashes the letter
 * fallback of a still-loading icon.
 */
@Composable
fun rememberApkIcon(iconPath: String?): ImageBitmap? {
    if (iconPath == null) {
        return null
    }
    val remembered = remember(iconPath) { ApkIconCache.get(iconPath) }
    if (remembered != null) {
        return remembered
    }
    val bitmap by produceState<ImageBitmap?>(null, iconPath) {
        val decoded = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(iconPath) }.getOrNull()?.asImageBitmap()
        }
        if (decoded != null) {
            ApkIconCache.put(iconPath, decoded)
        }
        value = decoded
    }
    return bitmap
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherTile(
    app: ApkInfo,
    loading: Boolean,
    onLaunch: () -> Unit,
    onMenu: (Rect) -> Unit,
) {
    // The menu opens next to the icon that was held, so the tile reports where
    // it is in the window instead of the menu guessing from the grid.
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .combinedClickable(
                onClick = withTouchSound(onLaunch),
                onLongClick = { onMenu(bounds) },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppIcon(
            app,
            Modifier
                .size(48.dp)
                .alpha(if (loading) 0.35f else 1f),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            app.label,
            color = HoloText,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 2f), 3f),
            ),
        )
    }
}

/** One row of the long-press menu. */
private class MenuEntry(val label: String, val onClick: () -> Unit)

/**
 * The menu a held icon opens, in the shape the platform of the era had: a small
 * dark panel with the application's name on top and one row per action.
 *
 * It is a popup of its own rather than a state of the grid, so the page keeps
 * its scroll position underneath and a tap anywhere else closes the menu the
 * way a context menu does.
 */
@Composable
fun AppContextMenu(
    app: ApkInfo,
    anchor: Rect,
    onAddToFolder: () -> Unit,
    onNewFolder: () -> Unit,
    onInfo: () -> Unit,
    onSettings: () -> Unit,
    onShortcut: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    // Set only for a tile inside an open folder: the tile then offers the whole
    // menu of a home tile plus the one action only a folder can do, taking the
    // app out of it. A home tile leaves this null and shows no such row.
    onRemoveFromFolder: (() -> Unit)? = null,
) {
    val entries = buildList {
        add(MenuEntry(stringResource(R.string.menu_add_to_folder), onAddToFolder))
        add(MenuEntry(stringResource(R.string.menu_new_folder), onNewFolder))
        add(MenuEntry(stringResource(R.string.menu_delete), onDelete))
        add(MenuEntry(stringResource(R.string.menu_info), onInfo))
        add(MenuEntry(stringResource(R.string.settings), onSettings))
        add(MenuEntry(stringResource(R.string.menu_shortcut), onShortcut))
        if (onRemoveFromFolder != null) {
            add(MenuEntry(stringResource(R.string.folder_remove), onRemoveFromFolder))
        }
    }
    Popup(
        popupPositionProvider = ContextMenuPosition(anchor),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .width(232.dp)
                .kitKatPopup()
                .padding(vertical = 6.dp),
        ) {
            Text(
                app.label,
                color = HoloDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(
                    start = 14.dp,
                    end = 14.dp,
                    top = 6.dp,
                    bottom = 6.dp,
                ),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .ninePatchBackground(rememberNinePatch(R.drawable.list_divider_holo_dark)),
            )
            for (entry in entries) {
                Text(
                    entry.label,
                    color = HoloText,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .kitKatClickable {
                            onDismiss()
                            entry.onClick()
                        }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                )
            }
        }
    }
}

/**
 * Puts the panel under the icon that was held, left edges aligned, and flips it
 * above a tile of the last row instead of letting it hang off the screen.
 */
private class ContextMenuPosition(private val anchor: Rect) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val gap = 6
        val margin = 8
        var y = anchor.bottom.roundToInt() + gap
        if (y + popupContentSize.height > windowSize.height - margin) {
            y = anchor.top.roundToInt() - popupContentSize.height - gap
        }
        val x = anchor.left.roundToInt().coerceIn(
            margin,
            (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin),
        )
        y = y.coerceIn(
            margin,
            (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin),
        )
        return IntOffset(x, y)
    }
}

/** A folder silhouette, in the flat single-colour shape the era drew icons in. */
@Composable
internal fun FolderIcon(modifier: Modifier = Modifier) {
    val color = HoloText
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.08f, h * 0.30f)
            lineTo(w * 0.40f, h * 0.30f)
            lineTo(w * 0.48f, h * 0.19f)
            lineTo(w * 0.92f, h * 0.19f)
            lineTo(w * 0.92f, h * 0.82f)
            lineTo(w * 0.08f, h * 0.82f)
            close()
        }
        drawPath(path, color)
    }
}

/** The mini preview of a folder's contents: up to four icons over a rounded plate. */
@Composable
private fun FolderPreview(apps: List<ApkInfo>, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, HoloText.copy(alpha = 0.35f), shape)
            .padding(3.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            for (row in 0 until 2) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    for (column in 0 until 2) {
                        Box(
                            Modifier.weight(1f).fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            apps.getOrNull(row * 2 + column)?.let { app ->
                                AppIcon(app, Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A folder drawn as a home tile: the preview of its contents and the name
 * underneath, the same shape [LauncherTile] uses for an application.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(
    folder: LauncherFolder,
    preview: List<ApkInfo>,
    onOpen: () -> Unit,
    onMenu: (Rect) -> Unit,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .combinedClickable(
                onClick = withTouchSound(onOpen),
                onLongClick = { onMenu(bounds) },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        FolderPreview(preview, Modifier.size(48.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            folder.name,
            color = HoloText,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 2f), 3f),
            ),
        )
    }
}

/**
 * The menu a held folder tile opens: its name on top, then the two things a
 * folder has of its own rather than an app.
 */
@Composable
fun FolderContextMenu(
    folder: LauncherFolder,
    anchor: Rect,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val entries = listOf(
        MenuEntry(stringResource(R.string.folder_rename), onRename),
        MenuEntry(stringResource(R.string.folder_delete), onDelete),
    )
    Popup(
        popupPositionProvider = ContextMenuPosition(anchor),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .width(232.dp)
                .kitKatPopup()
                .padding(vertical = 6.dp),
        ) {
            Text(
                folder.name,
                color = HoloDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(
                    start = 14.dp,
                    end = 14.dp,
                    top = 6.dp,
                    bottom = 6.dp,
                ),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .ninePatchBackground(rememberNinePatch(R.drawable.list_divider_holo_dark)),
            )
            for (entry in entries) {
                Text(
                    entry.label,
                    color = HoloText,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .kitKatClickable {
                            onDismiss()
                            entry.onClick()
                        }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                )
            }
        }
    }
}

/** One icon inside an open folder: a tap launches it, a hold offers to pull it out. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderEntryTile(
    app: ApkInfo,
    onLaunch: () -> Unit,
    onMenu: (Rect) -> Unit,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Column(
        Modifier
            .fillMaxWidth()
            .height(88.dp)
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .combinedClickable(
                onClick = withTouchSound(onLaunch),
                onLongClick = { onMenu(bounds) },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppIcon(app, Modifier.size(40.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            app.label,
            color = HoloText,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * An open folder: the Holo panel of the era, its name as the title, the apps it
 * holds in a grid, and the three things a folder can do with itself. A tap on
 * an app runs it; a hold on one opens the same menu a home tile does -- the
 * archive's settings, info, folder moves and shortcuts -- plus "Remove from
 * folder", the one action that only makes sense for an app already in one.
 */
@Composable
fun FolderDialog(
    folder: LauncherFolder,
    apps: List<ApkInfo>,
    onLaunch: (ApkInfo) -> Unit,
    onRemove: (ApkInfo) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onInfo: (ApkInfo) -> Unit,
    onSettings: (ApkInfo) -> Unit,
    onAddToFolder: (ApkInfo) -> Unit,
    onCreateFolder: (ApkInfo) -> Unit,
    onShortcut: (ApkInfo) -> Unit,
    onDeleteApp: (ApkInfo) -> Unit,
) {
    var menuApp by remember { mutableStateOf<ApkInfo?>(null) }
    var menuAnchor by remember { mutableStateOf(Rect.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .kitKatClickable(onClick = onRename)
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 10.dp),
            ) {
                Text(
                    folder.name,
                    color = HoloBlue,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    pluralStringResource(
                        R.plurals.folder_app_count,
                        apps.size,
                        apps.size,
                    ),
                    color = HoloDim,
                    fontSize = 13.sp,
                )
            }
            HoloDivider()
            if (apps.isEmpty()) {
                Text(
                    stringResource(R.string.folder_empty),
                    color = HoloDim,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                )
            } else {
                // A plain three-column grid in a scroll column rather than a
                // lazy one: the panel keeps a bounded height on a short window
                // (a phone in landscape) and the footer stays reachable, while
                // the two dividers and the count stay pinned.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    for (rowApps in apps.chunked(3)) {
                        Row(Modifier.fillMaxWidth()) {
                            for (app in rowApps) {
                                Box(Modifier.weight(1f)) {
                                    FolderEntryTile(
                                        app = app,
                                        onLaunch = { onLaunch(app) },
                                        onMenu = { anchor ->
                                            menuAnchor = anchor
                                            menuApp = app
                                        },
                                    )
                                }
                            }
                            // Keep the cells square on a short last row.
                            repeat(3 - rowApps.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DialogAction(
                    text = stringResource(R.string.folder_rename),
                    onClick = onRename,
                )
                Spacer(Modifier.width(8.dp))
                DialogAction(
                    text = stringResource(R.string.folder_delete),
                    onClick = onDelete,
                )
                Spacer(Modifier.width(8.dp))
                DialogAction(
                    text = stringResource(R.string.folder_close),
                    onClick = onDismiss,
                )
            }
        }

        // The menu a held entry opens, drawn over the panel that owns it and
        // carrying the same actions as a home tile, plus the folder removal.
        menuApp?.let { app ->
            AppContextMenu(
                app = app,
                anchor = menuAnchor,
                onAddToFolder = {
                    menuApp = null
                    onAddToFolder(app)
                },
                onNewFolder = {
                    menuApp = null
                    onCreateFolder(app)
                },
                onInfo = {
                    menuApp = null
                    onInfo(app)
                },
                onSettings = {
                    menuApp = null
                    onSettings(app)
                },
                onShortcut = {
                    menuApp = null
                    onShortcut(app)
                },
                onDelete = {
                    menuApp = null
                    onDeleteApp(app)
                },
                onRemoveFromFolder = {
                    menuApp = null
                    onRemove(app)
                },
                onDismiss = { menuApp = null },
            )
        }
    }
}

/**
 * A single-line text field in a Holo panel, for a folder's name. The confirm
 * action is off while the field is blank, so a folder always has a name.
 */
@Composable
internal fun TextInputDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                title,
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .kitKatTextArea(),
            ) {
                if (text.isEmpty()) {
                    Text(
                        stringResource(R.string.folder_name_hint),
                        color = HoloDim,
                        fontSize = 16.sp,
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = HoloText,
                        fontSize = 16.sp,
                        fontFamily = KitKatFont,
                    ),
                    cursorBrush = SolidColor(HoloBlue),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                )
                Spacer(Modifier.width(8.dp))
                DialogAction(
                    text = confirmLabel,
                    enabled = text.isNotBlank(),
                    onClick = { onConfirm(text.trim()) },
                )
            }
        }
    }
}

@Composable
fun HomeScreen(
    apps: List<ApkInfo>,
    folders: List<LauncherFolder>,
    folderApps: (LauncherFolder) -> List<ApkInfo>,
    loading: Boolean,
    filtering: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    running: String?,
    busy: Boolean,
    message: String,
    onLaunch: (ApkInfo) -> Unit,
    onMenu: (ApkInfo, Rect) -> Unit,
    onFolderOpen: (LauncherFolder) -> Unit,
    onFolderMenu: (LauncherFolder, Rect) -> Unit,
    onCreateFolder: () -> Unit,
    onAddApk: () -> Unit,
    onAddData: () -> Unit,
    onSettings: () -> Unit,
    onApps: () -> Unit,
    onRefresh: () -> Unit,
) {
    val searchFocus = remember { FocusRequester() }
    // Same idea as Launcher3's dynamic grid: larger screens get more cells
    // instead of four rows stretched across the whole workspace. The cell count
    // only depends on the window, so it is recomputed when that changes rather
    // than on every recomposition of the grid.
    val configuration = LocalConfiguration.current
    val columns = remember(configuration) {
        maxOf(COLUMNS, (configuration.screenWidthDp / 86f).roundToInt())
    }
    val contentHeightDp = remember(configuration) {
        maxOf(320, configuration.screenHeightDp - 226)
    }
    val rows = remember(contentHeightDp) {
        maxOf(ROWS, (contentHeightDp / 100f).roundToInt())
    }
    val cellHeight = remember(contentHeightDp, rows) { (contentHeightDp / rows).dp }
    // A search shows apps only; the home grid draws every folder first, then the
    // apps that no folder holds. The grid is one flat list, so the two kinds of
    // cell share the same paging.
    val entries = remember(apps, folders, filtering) {
        if (filtering) {
            apps.map { HomeEntry.App(it) }
        } else {
            folders.map { HomeEntry.Folder(it) } + apps.map { HomeEntry.App(it) }
        }
    }
    val pages = remember(entries, columns, rows) { entries.chunked(columns * rows) }
    val pagerState = androidx.compose.foundation.pager.rememberPagerState { pages.size }

    Box(Modifier.fillMaxSize()) {
        LauncherWallpaper(Modifier.matchParentSize())

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 14.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground_ny),
                    contentDescription = null,
                    modifier = Modifier.size(60.dp),
                )
                Spacer(Modifier.width(2.dp))
                SearchBar(
                    query = query,
                    onQueryChange = onQueryChange,
                    focusRequester = searchFocus,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier
                        .size(40.dp)
                        .kitKatClickable(onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_menu_refresh),
                        contentDescription = stringResource(R.string.apps_refresh_icons),
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier
                        .size(40.dp)
                        .kitKatClickable(onClick = onCreateFolder),
                    contentAlignment = Alignment.Center,
                ) {
                    FolderIcon(Modifier.size(26.dp))
                }
            }

            if (message.isNotEmpty()) {
                Text(
                    message,
                    color = HoloRust,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }

            Box(Modifier.weight(1f)) {
                when {
                    loading -> Unit

                    // Only truly empty when neither an app nor a folder is on
                    // screen: a home that holds nothing but folders still has a
                    // grid to draw.
                    apps.isEmpty() && folders.isEmpty() -> BoxWithConstraints(Modifier.fillMaxSize()) {
                        // A short window (a phone in landscape) still has to fit
                        // the two lines under the art, so the art takes a share
                        // of the height rather than a fixed size.
                        val artHeight = minOf(280.dp, maxHeight * 0.55f)
                        Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Image(
                                painter = painterResource(R.drawable.mascot),
                                contentDescription = null,
                                modifier = Modifier.height(artHeight),
                                contentScale = ContentScale.Fit,
                            )
                            Spacer(Modifier.height(18.dp))
                            Text(
                                stringResource(R.string.empty_title),
                                color = HoloText,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(
                                    shadow = Shadow(Color.Black, Offset(0f, 2f), 4f),
                                ),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.empty_hint),
                                color = HoloDim,
                                fontSize = 13.sp,
                            )
                        }
                    }

                    filtering -> LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) {
                        items(apps, key = { it.path }) { app ->
                            Box(Modifier.height(cellHeight)) {
                                LauncherTile(
                                    app = app,
                                    loading = running == app.path,
                                    onLaunch = { onLaunch(app) },
                                    onMenu = { anchor -> onMenu(app, anchor) },
                                )
                            }
                        }
                    }

                    else -> HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                    ) { index ->
                        Column(Modifier.fillMaxSize()) {
                            for (row in 0 until rows) {
                                Row(Modifier.weight(1f).fillMaxWidth()) {
                                    for (column in 0 until columns) {
                                        val entry = pages[index].getOrNull(row * columns + column)
                                        Box(Modifier.weight(1f).fillMaxHeight()) {
                                            when (entry) {
                                                is HomeEntry.App -> LauncherTile(
                                                    app = entry.app,
                                                    loading = running == entry.app.path,
                                                    onLaunch = { onLaunch(entry.app) },
                                                    onMenu = { anchor -> onMenu(entry.app, anchor) },
                                                )

                                                is HomeEntry.Folder -> FolderTile(
                                                    folder = entry.folder,
                                                    preview = folderApps(entry.folder),
                                                    onOpen = { onFolderOpen(entry.folder) },
                                                    onMenu = { anchor -> onFolderMenu(entry.folder, anchor) },
                                                )

                                                null -> Unit
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!filtering) {
                PageDots(pagerState.currentPage, pages.size)
            }

            Dock(
                busy = busy,
                onSearch = { searchFocus.requestFocus() },
                onAddApk = onAddApk,
                onAddData = onAddData,
                onSettings = onSettings,
                onApps = onApps,
            )
        }
    }
}

@Composable
private fun PageDots(current: Int, count: Int) {
    Row(
        Modifier.fillMaxWidth().height(18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            Image(
                painter = painterResource(
                    if (index == current) R.drawable.ic_pageindicator_current
                    else R.drawable.ic_pageindicator_default,
                ),
                contentDescription = null,
                modifier = if (index == current) {
                    Modifier.size(width = 15.dp, height = 15.dp)
                } else {
                    Modifier.padding(horizontal = 1.dp).size(width = 9.dp, height = 9.dp)
                },
            )
        }
    }
}

@Composable
private fun Dock(
    busy: Boolean,
    onSearch: () -> Unit,
    onAddApk: () -> Unit,
    onAddData: () -> Unit,
    onSettings: () -> Unit,
    onApps: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DockSlot(Modifier.weight(1f), onClick = onSearch) { SearchIcon(it) }
        DockSlot(Modifier.weight(1f), onClick = onAddApk) { AddApkIcon(it.alpha(if (busy) 0.5f else 1f)) }
        DockSlot(Modifier.weight(1f), onClick = onAddData) { DataIcon(it.alpha(if (busy) 0.5f else 1f)) }
        DockSlot(Modifier.weight(1f), onClick = onSettings) { SettingsIcon(it) }
        DockSlot(Modifier.weight(1f), onClick = onApps) { AppsIcon(it) }
    }
}

@Composable
private fun DockSlot(
    modifier: Modifier,
    onClick: () -> Unit,
    icon: @Composable (Modifier) -> Unit,
) {
    Box(modifier.height(72.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(50.dp)
                .kitKatClickable(onClick = onClick),
        ) {
            icon(Modifier.fillMaxSize())
        }
    }
}

/** The three soft keys of the reference: back, home, recents. */
@Composable
fun NavBar(
    accent: Color,
    background: Color,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onRecents: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(background)
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavSlot(Modifier.weight(1f), accent, onBack) {
            Image(
                painterResource(R.drawable.ic_sysbar_back),
                contentDescription = null,
                colorFilter = ColorFilter.tint(accent),
                modifier = Modifier.height(48.dp),
            )
        }
        NavSlot(Modifier.weight(1f), accent, onHome) {
            Image(
                painterResource(R.drawable.ic_sysbar_home),
                contentDescription = null,
                colorFilter = ColorFilter.tint(accent),
                modifier = Modifier.height(48.dp),
            )
        }
        NavSlot(Modifier.weight(1f), accent, onRecents) {
            Image(
                painterResource(R.drawable.ic_sysbar_recent),
                contentDescription = null,
                colorFilter = ColorFilter.tint(accent),
                modifier = Modifier.height(48.dp),
            )
        }
    }
}

@Composable
private fun NavSlot(
    modifier: Modifier,
    accent: Color,
    onClick: () -> Unit,
    glyph: @Composable () -> Unit,
) {
    // The stock selector is a fixed Holo blue nine-patch; the customized
    // highlight follows the chosen accent instead.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val base = if (pressed) modifier.background(accent.copy(alpha = 0.35f)) else modifier
    Box(
        base
            .fillMaxHeight()
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = withTouchSound(onClick),
            ),
        contentAlignment = Alignment.Center,
    ) {
        glyph()
    }
}

@Composable
internal fun HoloDivider() {
    val line = rememberNinePatch(R.drawable.list_divider_holo_dark)
    Box(Modifier.fillMaxWidth().height(1.dp).ninePatchBackground(line))
}

@Composable
internal fun HoloHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).kitKatActionBar(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(48.dp)
                        .kitKatClickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painterResource(R.drawable.ic_ab_back_holo_dark_am),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Text(
                title,
                color = HoloText,
                fontSize = 18.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (onBack == null) 16.dp else 4.dp, end = 16.dp),
            )
            actions()
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(HoloBlue))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = HoloBlue,
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, color = HoloDim, fontSize = 13.sp, modifier = Modifier.width(96.dp))
        Text(value, color = HoloText, fontSize = 14.sp)
    }
}

/** The archive's GL API for the info line (`GuestImage.detect`). */
@Composable
private fun glApiLabel(detection: GuestImage.Detection): String {
    val label = stringResource(
        when (detection.api) {
            GuestImage.Api.UNKNOWN -> R.string.gl_api_unknown
            GuestImage.Api.ES1 -> R.string.gl_api_es1
            GuestImage.Api.ES2 -> R.string.gl_api_es2
            GuestImage.Api.ES3 -> R.string.gl_api_es3
            GuestImage.Api.MIXED -> R.string.gl_api_mixed
        },
    )
    // The archive says what it was built for; only a run says what it does.
    return if (detection.fromArchive) stringResource(R.string.gl_api_archive, label) else label
}

@Composable
private fun HoloButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val background = rememberNinePatch(
        when {
            !enabled -> R.drawable.btn_default_disabled_holo_dark
            pressed -> R.drawable.btn_default_pressed_holo_dark
            else -> R.drawable.btn_default_normal_holo_dark
        },
    )
    Box(
        modifier
            .height(48.dp)
            .ninePatchBackground(background)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                onClick = withTouchSound(onClick),
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label.uppercase(Locale.getDefault()),
            color = if (enabled) HoloText else HoloDim,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** A Holo dark dialog button: uppercase blue label with a pressed selector. */
@Composable
private fun DialogAction(
    text: String,
    color: Color = HoloBlue,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .kitKatClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text.uppercase(Locale.getDefault()),
            color = if (enabled) color else HoloDim,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
        )
    }
}

/** The header both per-application screens share: the icon, the label, the id. */
@Composable
private fun PackageHeader(app: ApkInfo) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app, Modifier.size(56.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                app.label,
                color = HoloText,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "${app.packageName} · ${app.version}",
                color = HoloDim,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun DetailsScreen(
    app: ApkInfo,
    launching: Boolean,
    launchError: String,
    onBack: () -> Unit,
    onLaunch: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(HoloBlack)) {
            HoloHeader(app.label, onBack)
            PackageHeader(app)

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                InfoLine(stringResource(R.string.size), sizeLabel(app.sizeBytes))
                InfoLine(stringResource(R.string.version), app.version.ifBlank { "" })
                InfoLine(stringResource(R.string.file), File(app.path).name)
                InfoLine(stringResource(R.string.added), addedLabel(app.modifiedMs))
                InfoLine("SDK", "${app.minSdk} / ${app.targetSdk}")
                // What this archive draws with. A run's own record wins; without
                // one the archive is read instead, so the answer is there before
                // the first launch. Reading a library takes a moment, hence the
                // off-thread answer and the placeholder.
                val glApi by produceState<GuestImage.Detection?>(null, app.path, launching) {
                    value = withContext(Dispatchers.IO) { GuestImage.detect(context, app) }
                }
                InfoLine("OpenGL ES", glApi?.let { glApiLabel(it) } ?: "…")
                InfoLine("ARMv7", app.armV7.size.toString())
                InfoLine("ARMv6", app.armV6.size.toString())
                InfoLine("ARM64", app.arm64.size.toString())
                SectionLabel(stringResource(R.string.libraries))
                // The ABI is printed per library because an archive can carry
                // both 32-bit directories; the platform runs only one of them.
                val libraries = buildList {
                    app.armV7.forEach { add(it to "v7a") }
                    app.armV6.forEach { add(it to "v6") }
                    app.arm64.forEach { add(it to "arm64") }
                }
                if (libraries.isEmpty()) {
                    Text(stringResource(R.string.none), color = HoloDim, fontSize = 13.sp)
                } else {
                    for ((name, abi) in libraries) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(
                                name,
                                color = HoloText,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(abi, color = HoloDim, fontSize = 11.sp)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(HoloRule))
            if (launching || launchError.isNotEmpty()) {
                Text(
                    if (launchError.isNotEmpty()) launchError else stringResource(R.string.launching),
                    color = if (launchError.isNotEmpty()) HoloRust else HoloDim,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HoloButton(
                    label = stringResource(R.string.launch),
                    enabled = !launching,
                    modifier = Modifier.weight(1f),
                    onClick = onLaunch,
                )
                HoloButton(
                    label = stringResource(R.string.delete),
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    onClick = onDelete,
                )
            }
        }
    }
}

/**
 * The choices that belong to one archive rather than to the whole container:
 * the canvas and window it was made for, the finished picture, and the entries
 * of its own protection SDK that are kept out of the way.
 *
 * Display and window choices form one system: a value is either set for this
 * archive or left on the global one, and the inherited value keeps following
 * Settings as it changes. The reset row clears every such override at once.
 */
@Composable
fun PackageSettingsScreen(app: ApkInfo, onBack: () -> Unit, onSilence: () -> Unit) {
    val context = LocalContext.current
    // The package's own screen and window choices, read once per archive and
    // kept here so the summary follows a pick without a trip through the shell.
    // Null means "follow the global setting", and the row then names that
    // setting.
    var widescreen by remember(app.packageName) {
        mutableStateOf(GuestScreen.widescreenOverride(context, app.packageName))
    }
    var resolution by remember(app.packageName) {
        mutableStateOf(GuestScreen.resolutionOverride(context, app.packageName))
    }
    var refreshRate by remember(app.packageName) {
        mutableStateOf(GuestScreen.refreshOverride(context, app.packageName))
    }
    // The render scale and the vsync policy belong to the same system: each
    // archive may pin its own, or follow the global one it was launched under.
    var renderScale by remember(app.packageName) {
        mutableStateOf(GuestGraphics.resolutionScaleOverride(context, app.packageName))
    }
    var swapInterval by remember(app.packageName) {
        mutableStateOf(GuestGraphics.swapIntervalOverride(context, app.packageName))
    }
    var imageMode by remember(app.packageName) {
        mutableStateOf(GuestImage.modeOverride(context, app.packageName))
    }
    var standalone by remember(app.packageName) {
        mutableStateOf(LaunchMode.standaloneOverride(context, app.packageName))
    }
    var widescreenOpen by remember(app.packageName) { mutableStateOf(false) }
    var resolutionOpen by remember(app.packageName) { mutableStateOf(false) }
    var refreshRateOpen by remember(app.packageName) { mutableStateOf(false) }
    var renderScaleOpen by remember(app.packageName) { mutableStateOf(false) }
    var swapIntervalOpen by remember(app.packageName) { mutableStateOf(false) }
    var imageModeOpen by remember(app.packageName) { mutableStateOf(false) }
    var standaloneOpen by remember(app.packageName) { mutableStateOf(false) }
    // The package's own network switch, read the same way.
    var networkEnabled by remember(app.packageName) {
        mutableStateOf(GuestNetwork.enabled(context, app.packageName))
    }
    var networkOpen by remember(app.packageName) { mutableStateOf(false) }

    val globalWidescreen = GuestScreen.widescreen(context, null)
    val globalResolution = GuestScreen.resolution(context, null)
    val globalRefreshRate = GuestScreen.refreshRate(context, null)
    val globalRenderScale = GuestGraphics.resolutionScale(context, null)
    val globalSwapInterval = GuestGraphics.swapInterval(context, null)
    val globalImageMode = GuestImage.mode(context, null)
    val globalStandalone = LaunchMode.standalone(context, null)
    val overrideCount = listOf(widescreen, resolution, refreshRate, renderScale, swapInterval, imageMode, standalone)
        .count { it != null }

    val counterAppContext = LocalContext.current
    var appCounterOpen by remember(app.packageName) { mutableStateOf(false) }
    var counterChoice by remember(app.packageName) {
        mutableStateOf(AppCounter.choice(counterAppContext, app.packageName))
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(HoloBlack)) {
            HoloHeader(app.label, onBack)
            PackageHeader(app)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                SectionLabel(stringResource(R.string.section_display))
                // An engine that renders into its window draws what the window
                // is worth, so the size belongs next to the archive that uses
                // it. A package without a choice follows Settings.
                SettingsRow(
                    title = stringResource(R.string.screen_size),
                    summary = if (resolution == null) {
                        stringResource(R.string.display_inherit, resolutionLabel(globalResolution))
                    } else {
                        resolutionLabel(resolution ?: globalResolution)
                    },
                    onClick = { resolutionOpen = true },
                )
                HoloDivider()
                SettingsRow(
                    title = stringResource(R.string.refresh_rate),
                    summary = if (refreshRate == null) {
                        stringResource(R.string.display_inherit, refreshLabel(globalRefreshRate))
                    } else {
                        refreshLabel(refreshRate ?: globalRefreshRate)
                    },
                    onClick = { refreshRateOpen = true },
                )
                HoloDivider()
                // The render scale trades shaded pixels for heat without
                // touching the layout, so it belongs with the canvas choices and
                // can be pinned per archive.
                SettingsRow(
                    title = stringResource(R.string.resolution_scale),
                    summary = if (renderScale == null) {
                        stringResource(
                            R.string.display_inherit,
                            renderScaleLabel(globalRenderScale),
                        )
                    } else {
                        renderScaleLabel(renderScale ?: globalRenderScale)
                    },
                    onClick = { renderScaleOpen = true },
                )
                HoloDivider()
                SettingsRow(
                    title = stringResource(R.string.swap_interval),
                    summary = if (swapInterval == null) {
                        stringResource(
                            R.string.display_inherit,
                            swapIntervalLabel(globalSwapInterval),
                        )
                    } else {
                        swapIntervalLabel(swapInterval ?: globalSwapInterval)
                    },
                    onClick = { swapIntervalOpen = true },
                )
                HoloDivider()
                SettingsRow(
                    title = stringResource(R.string.image_effect),
                    summary = if (imageMode == null) {
                        stringResource(R.string.display_inherit, imageModeLabel(globalImageMode))
                    } else {
                        imageModeLabel(imageMode ?: globalImageMode)
                    },
                    onClick = { imageModeOpen = true },
                )
                SectionLabel(stringResource(R.string.section_experimental))
                SettingsRow(
                    title = stringResource(R.string.widescreen),
                    summary = if (widescreen == null) {
                        stringResource(
                            R.string.display_inherit,
                            stringResource(
                                if (globalWidescreen) R.string.widescreen_on else R.string.widescreen_off,
                            ),
                        )
                    } else {
                        stringResource(
                            if (widescreen == true) R.string.widescreen_on else R.string.widescreen_off,
                        )
                    },
                    onClick = { widescreenOpen = true },
                )
                SectionLabel(stringResource(R.string.section_launch))
                // The window arrangement is chosen before the guest starts, so
                // an override is read by the launcher at launch time.
                SettingsRow(
                    title = stringResource(R.string.own_window),
                    summary = if (standalone == null) {
                        stringResource(
                            R.string.display_inherit,
                            stringResource(
                                if (globalStandalone) R.string.own_window_on else R.string.own_window_off,
                            ),
                        )
                    } else {
                        stringResource(
                            if (standalone == true) R.string.own_window_on else R.string.own_window_off,
                        )
                    },
                    onClick = { standaloneOpen = true },
                )
                SectionLabel(stringResource(R.string.section_app))
                // The entries that keep this archive's own protection SDK out
                // of the way are its data, so they are edited here and not for
                // every app at once.
                SettingsRow(
                    title = stringResource(R.string.silence),
                    summary = stringResource(
                        when (Silence.state(app.packageName)) {
                            Silence.State.DEFAULT -> R.string.silence_state_default
                            Silence.State.EDITED -> R.string.silence_state_edited
                            Silence.State.OFF -> R.string.silence_state_off
                        },
                    ),
                    onClick = onSilence,
                )
                HoloDivider()
                val pauseContext = LocalContext.current
                var focusPause by remember(app.packageName) {
                    mutableStateOf(FocusPause.isEnabled(pauseContext, app.packageName))
                }
                SettingsRow(
                    title = stringResource(R.string.fps_counter),
                    summary = stringResource(appCounterLabel(counterChoice)),
                    onClick = { appCounterOpen = true },
                )
                HoloDivider()
                ToggleRow(
                    title = stringResource(R.string.focus_pause),
                    summary = stringResource(R.string.focus_pause_hint),
                    checked = focusPause,
                    onToggle = {
                        focusPause = !focusPause
                        FocusPause.setEnabled(pauseContext, app.packageName, focusPause)
                    },
                )
                HoloDivider()
                // The container answers the guest's own sockets, so one archive
                // can be held offline while the device stays connected. A first
                // run that needs its own downloader is the case this exists for.
                SettingsRow(
                    title = stringResource(R.string.network),
                    summary = stringResource(
                        if (networkEnabled) R.string.network_on else R.string.network_off,
                    ),
                    onClick = { networkOpen = true },
                )
                if (overrideCount > 0) {
                    HoloDivider()
                    SettingsRow(
                        title = stringResource(R.string.reset_overrides),
                        summary = stringResource(R.string.reset_overrides_summary),
                        onClick = {
                            AppSettings.resetOverrides(context, app.packageName)
                            widescreen = null
                            resolution = null
                            refreshRate = null
                            renderScale = null
                            swapInterval = null
                            imageMode = null
                            standalone = null
                        },
                    )
                }
            }
        }

        if (appCounterOpen) {
            ChoiceDialog(
                title = stringResource(R.string.fps_counter),
                options = AppCounter.CHOICES.map { it to stringResource(appCounterLabel(it)) },
                selected = counterChoice,
                onPick = {
                    appCounterOpen = false
                    counterChoice = it
                    AppCounter.set(counterAppContext, app.packageName, it)
                },
                onDismiss = { appCounterOpen = false },
            )
        }

        if (widescreenOpen) {
            PackageWidescreenDialog(
                selected = widescreen,
                onPick = {
                    widescreenOpen = false
                    widescreen = it
                    GuestScreen.setWidescreenOverride(context, app.packageName, it)
                },
                onDismiss = { widescreenOpen = false },
            )
        }

        if (resolutionOpen) {
            PackageResolutionDialog(
                selected = resolution,
                onPick = {
                    resolutionOpen = false
                    resolution = it
                    GuestScreen.setResolution(context, app.packageName, it)
                },
                onDismiss = { resolutionOpen = false },
            )
        }

        if (refreshRateOpen) {
            PackageRefreshRateDialog(
                selected = refreshRate,
                onPick = {
                    refreshRateOpen = false
                    refreshRate = it
                    GuestScreen.setRefreshRate(context, app.packageName, it)
                },
                onDismiss = { refreshRateOpen = false },
            )
        }

        if (renderScaleOpen) {
            PackageRenderScaleDialog(
                selected = renderScale,
                onPick = {
                    renderScaleOpen = false
                    renderScale = it
                    GuestGraphics.setResolutionScale(context, app.packageName, it)
                },
                onDismiss = { renderScaleOpen = false },
            )
        }

        if (swapIntervalOpen) {
            PackageSwapIntervalDialog(
                selected = swapInterval,
                onPick = {
                    swapIntervalOpen = false
                    swapInterval = it
                    GuestGraphics.setSwapInterval(context, app.packageName, it)
                },
                onDismiss = { swapIntervalOpen = false },
            )
        }

        if (imageModeOpen) {
            PackageImageModeDialog(
                selected = imageMode,
                onPick = {
                    imageModeOpen = false
                    imageMode = it
                    GuestImage.setModeOverride(context, app.packageName, it)
                },
                onDismiss = { imageModeOpen = false },
            )
        }

        if (standaloneOpen) {
            PackageStandaloneDialog(
                selected = standalone,
                onPick = {
                    standaloneOpen = false
                    standalone = it
                    LaunchMode.setStandaloneOverride(context, app.packageName, it)
                },
                onDismiss = { standaloneOpen = false },
            )
        }

        if (networkOpen) {
            ChoiceDialog(
                title = stringResource(R.string.network),
                options = listOf(
                    true to stringResource(R.string.network_on),
                    false to stringResource(R.string.network_off),
                ),
                selected = networkEnabled,
                onPick = {
                    networkOpen = false
                    networkEnabled = it
                    GuestNetwork.setEnabled(context, app.packageName, it)
                },
                onDismiss = { networkOpen = false },
            )
        }
    }
}

/** Languages offered by Settings, in the order the selector shows them. */
private val LANGUAGE_TAGS = listOf("", "en", "ru", "es", "zh", "hi", "id", "ar", "pt-BR")

@Composable
private fun languageName(tag: String): String = when (tag) {
    "" -> stringResource(R.string.language_system)
    "en" -> "English"
    "ru" -> "Русский"
    "es" -> "Español"
    "zh" -> "中文"
    "hi" -> "हिन्दी"
    "id" -> "Bahasa Indonesia"
    "ar" -> "العربية"
    "pt-BR" -> "Português (Brasil)"
    else -> tag
}

/** The status bar / nav bar choice screen (see UiCustomization). */
@Composable
fun InterfaceScreen(
    statusBarMode: UiCustomization.StatusBarMode,
    navBarMode: UiCustomization.NavBarMode,
    statusBar: StatusBarCustomization,
    navBar: NavBarCustomization,
    onStatusBarMode: (UiCustomization.StatusBarMode) -> Unit,
    onNavBarMode: (UiCustomization.NavBarMode) -> Unit,
    onStatusBar: (StatusBarCustomization) -> Unit,
    onNavBar: (NavBarCustomization) -> Unit,
    onBack: () -> Unit,
) {
    var statusForegroundOpen by remember { mutableStateOf(false) }
    var statusBackgroundOpen by remember { mutableStateOf(false) }
    var navAccentOpen by remember { mutableStateOf(false) }
    var navBackgroundOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(HoloBlack)) {
            HoloHeader(stringResource(R.string.interface_title), onBack)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                SectionLabel(stringResource(R.string.section_status_bar))
                SettingsRow(
                    title = stringResource(R.string.status_bar_mode),
                    summary = stringResource(statusBarModeLabel(statusBarMode)),
                    onClick = {
                        val values = UiCustomization.StatusBarMode.values()
                        onStatusBarMode(values[(statusBarMode.ordinal + 1) % values.size])
                    },
                )
                // The look of the classic bar is only meaningful while it is the
                // one on screen, so its rows follow the mode.
                if (statusBarMode == UiCustomization.StatusBarMode.CLASSIC) {
                    SectionLabel(stringResource(R.string.section_status_bar_elements))
                    StatusBarFlag(
                        title = R.string.status_bar_battery_percent,
                        summary = R.string.status_bar_battery_percent_summary,
                        checked = statusBar.batteryPercent,
                    ) { onStatusBar(statusBar.copy(batteryPercent = it)) }
                    HoloDivider()
                    StatusBarFlag(
                        title = R.string.status_bar_seconds,
                        summary = R.string.status_bar_seconds_summary,
                        checked = statusBar.seconds,
                    ) { onStatusBar(statusBar.copy(seconds = it)) }
                    HoloDivider()
                    StatusBarFlag(
                        title = R.string.status_bar_wifi,
                        summary = R.string.status_bar_wifi_summary,
                        checked = statusBar.wifi,
                    ) { onStatusBar(statusBar.copy(wifi = it)) }
                    HoloDivider()
                    StatusBarFlag(
                        title = R.string.status_bar_network,
                        summary = R.string.status_bar_network_summary,
                        checked = statusBar.network,
                    ) { onStatusBar(statusBar.copy(network = it)) }
                    HoloDivider()
                    StatusBarFlag(
                        title = R.string.status_bar_sound,
                        summary = R.string.status_bar_sound_summary,
                        checked = statusBar.sound,
                    ) { onStatusBar(statusBar.copy(sound = it)) }
                    SectionLabel(stringResource(R.string.section_status_bar_look))
                    SettingsRow(
                        title = stringResource(R.string.status_bar_foreground),
                        summary = stringResource(barColorLabel(statusBar.foregroundColor)),
                        onClick = { statusForegroundOpen = true },
                    )
                    HoloDivider()
                    SettingsRow(
                        title = stringResource(R.string.status_bar_background),
                        summary = stringResource(barColorLabel(statusBar.backgroundColor)),
                        onClick = { statusBackgroundOpen = true },
                    )
                    HoloDivider()
                    PercentRow(
                        stringResource(R.string.bar_background_opacity),
                        alphaToPercent(statusBar.backgroundAlpha),
                        0,
                        100,
                    ) {
                        onStatusBar(statusBar.copy(backgroundAlpha = percentToAlpha(it)))
                    }
                }
                HoloDivider()
                SectionLabel(stringResource(R.string.section_nav_bar))
                SettingsRow(
                    title = stringResource(R.string.nav_bar_mode),
                    summary = stringResource(navBarModeLabel(navBarMode)),
                    onClick = {
                        val values = UiCustomization.NavBarMode.values()
                        onNavBarMode(values[(navBarMode.ordinal + 1) % values.size])
                    },
                )
                if (navBarMode == UiCustomization.NavBarMode.CLASSIC) {
                    SettingsRow(
                        title = stringResource(R.string.nav_bar_accent),
                        summary = stringResource(barColorLabel(navBar.accentColor)),
                        onClick = { navAccentOpen = true },
                    )
                    HoloDivider()
                    SettingsRow(
                        title = stringResource(R.string.nav_bar_background),
                        summary = stringResource(barColorLabel(navBar.backgroundColor)),
                        onClick = { navBackgroundOpen = true },
                    )
                    HoloDivider()
                    PercentRow(
                        stringResource(R.string.bar_background_opacity),
                        alphaToPercent(navBar.backgroundAlpha),
                        0,
                        100,
                    ) {
                        onNavBar(navBar.copy(backgroundAlpha = percentToAlpha(it)))
                    }
                }
            }
        }

        if (statusForegroundOpen) {
            BarColorDialog(
                title = stringResource(R.string.status_bar_foreground),
                selected = statusBar.foregroundColor,
                custom = statusBar.foregroundCustom,
                includeBlack = false,
                onPick = { color, argb ->
                    onStatusBar(statusBar.copy(foregroundColor = color, foregroundCustom = argb))
                },
                onDismiss = { statusForegroundOpen = false },
            )
        }
        if (statusBackgroundOpen) {
            BarColorDialog(
                title = stringResource(R.string.status_bar_background),
                selected = statusBar.backgroundColor,
                custom = statusBar.backgroundCustom,
                includeBlack = true,
                onPick = { color, argb ->
                    onStatusBar(statusBar.copy(backgroundColor = color, backgroundCustom = argb))
                },
                onDismiss = { statusBackgroundOpen = false },
            )
        }
        if (navAccentOpen) {
            BarColorDialog(
                title = stringResource(R.string.nav_bar_accent),
                selected = navBar.accentColor,
                custom = navBar.accentCustom,
                includeBlack = false,
                onPick = { color, argb ->
                    onNavBar(navBar.copy(accentColor = color, accentCustom = argb))
                },
                onDismiss = { navAccentOpen = false },
            )
        }
        if (navBackgroundOpen) {
            BarColorDialog(
                title = stringResource(R.string.nav_bar_background),
                selected = navBar.backgroundColor,
                custom = navBar.backgroundCustom,
                includeBlack = true,
                onPick = { color, argb ->
                    onNavBar(navBar.copy(backgroundColor = color, backgroundCustom = argb))
                },
                onDismiss = { navBackgroundOpen = false },
            )
        }
    }
}

/** A toggle row of the classic status bar elements, handed the new value. */
@Composable
private fun StatusBarFlag(
    @StringRes title: Int,
    @StringRes summary: Int,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    ToggleRow(
        title = stringResource(title),
        summary = stringResource(summary),
        checked = checked,
        onToggle = { onToggle(!checked) },
    )
}

private fun barColorLabel(color: BarColor): Int = when (color) {
    BarColor.WHITE -> R.string.bar_color_white
    BarColor.BLACK -> R.string.bar_color_black
    BarColor.HOLO_BLUE -> R.string.bar_color_holo_blue
    BarColor.GINGERBREAD_GREEN -> R.string.bar_color_gingerbread_green
    BarColor.CUSTOM -> R.string.bar_color_custom
}

/** Opacity is stored as a 0..255 alpha but shown as the familiar 0..100. */
private fun alphaToPercent(alpha: Int): Int = (alpha.coerceIn(0, 255) * 100 + 127) / 255

private fun percentToAlpha(percent: Int): Int = (percent.coerceIn(0, 100) * 255 + 50) / 100

/**
 * The preset colours plus a free [BarColor.CUSTOM] with RGB sliders, the way an
 * era colour picker worked. A preset applies on tap; Custom reveals the sliders
 * and an OK.
 */
@Composable
private fun BarColorDialog(
    title: String,
    selected: BarColor,
    custom: Int,
    includeBlack: Boolean,
    onPick: (BarColor, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf(selected == BarColor.CUSTOM) }
    var red by remember { mutableStateOf(((custom shr 16) and 0xFF).toFloat()) }
    var green by remember { mutableStateOf(((custom shr 8) and 0xFF).toFloat()) }
    var blue by remember { mutableStateOf((custom and 0xFF).toFloat()) }
    val presets = buildList {
        add(BarColor.WHITE to R.string.bar_color_white)
        if (includeBlack) add(BarColor.BLACK to R.string.bar_color_black)
        add(BarColor.HOLO_BLUE to R.string.bar_color_holo_blue)
        add(BarColor.GINGERBREAD_GREEN to R.string.bar_color_gingerbread_green)
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                title,
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
            )
            if (editing) {
                ColorSlider("R", red) { red = it }
                ColorSlider("G", green) { green = it }
                ColorSlider("B", blue) { blue = it }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .background(Color(0xFF000000.toInt() or (red.toInt() shl 16) or (green.toInt() shl 8) or blue.toInt()))
                            .border(1.dp, HoloDim),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(R.string.bar_color_custom_title),
                        color = HoloDim,
                        fontSize = 13.sp,
                    )
                }
            } else {
                for ((choice, label) in presets) {
                    BarColorOptionRow(label, choice.resolve(custom)) {
                        onPick(choice, custom)
                        onDismiss()
                    }
                }
                BarColorOptionRow(R.string.bar_color_custom, Color(custom)) {
                    editing = true
                }
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                DialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { if (editing) editing = false else onDismiss() },
                )
                if (editing) {
                    Spacer(Modifier.width(8.dp))
                    DialogAction(
                        text = stringResource(R.string.ok),
                        onClick = {
                            val argb = 0xFF000000.toInt() or
                                (red.toInt() shl 16) or (green.toInt() shl 8) or blue.toInt()
                            onPick(BarColor.CUSTOM, argb)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BarColorOptionRow(
    @StringRes label: Int,
    swatch: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .kitKatClickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp).background(swatch).border(1.dp, HoloDim))
        Spacer(Modifier.width(14.dp))
        Text(
            stringResource(label),
            color = HoloText,
            fontSize = 15.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ColorSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text("$label  ${value.toInt()}", color = HoloDim, fontSize = 13.sp)
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..255f,
        )
    }
}

private fun statusBarModeLabel(mode: UiCustomization.StatusBarMode): Int = when (mode) {
    UiCustomization.StatusBarMode.CLASSIC -> R.string.status_bar_classic
    UiCustomization.StatusBarMode.SYSTEM -> R.string.status_bar_system
    UiCustomization.StatusBarMode.HIDDEN -> R.string.status_bar_hidden
}

private fun navBarModeLabel(mode: UiCustomization.NavBarMode): Int = when (mode) {
    UiCustomization.NavBarMode.CLASSIC -> R.string.nav_bar_classic
    UiCustomization.NavBarMode.SYSTEM -> R.string.nav_bar_system
}

@Composable
fun SettingsScreen(
    localeTag: String,
    logLevel: Int,
    glFrame: Boolean,
    widescreen: Boolean,
    standalone: Boolean,
    resolution: GuestScreen.Resolution,
    refreshRate: Int,
    renderScale: Int,
    swapInterval: GuestGraphics.SwapInterval,
    performanceHints: Boolean,
    imageMode: Int,
    channel: String,
    version: String,
    updateStatus: Updates.Status,
    themeName: String,
    wallpaperName: String,
    onLocale: (String) -> Unit,
    onLogLevel: (Int) -> Unit,
    onGlFrame: (Boolean) -> Unit,
    onWidescreen: (Boolean) -> Unit,
    onStandalone: (Boolean) -> Unit,
    onResolution: (GuestScreen.Resolution) -> Unit,
    onRefreshRate: (Int) -> Unit,
    onRenderScale: (Int) -> Unit,
    onSwapInterval: (GuestGraphics.SwapInterval) -> Unit,
    onPerformanceHints: (Boolean) -> Unit,
    onImageMode: (Int) -> Unit,
    onOverlaySettings: () -> Unit,
    onMicroG: () -> Unit,
    onChannel: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onAbout: () -> Unit,
    onTheme: () -> Unit,
    onWallpaper: () -> Unit,
    onInterface: () -> Unit,
    touchSound: TouchSound.Mode,
    onTouchSound: (TouchSound.Mode) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val microG = remember { MicroGComponents.installed(context) }
    var microGEnabled by remember { mutableStateOf(MicroGComponents.isEnabled(context)) }
    var touchSoundOpen by remember { mutableStateOf(false) }
    var languageOpen by remember { mutableStateOf(false) }
    var logLevelOpen by remember { mutableStateOf(false) }
    var logContentOpen by remember { mutableStateOf(false) }
    val logContext = LocalContext.current
    var muted by remember { mutableStateOf(LogFilter.muted(logContext)) }
    var resolutionOpen by remember { mutableStateOf(false) }
    var refreshRateOpen by remember { mutableStateOf(false) }
    var renderScaleOpen by remember { mutableStateOf(false) }
    var swapIntervalOpen by remember { mutableStateOf(false) }
    var imageModeOpen by remember { mutableStateOf(false) }
    var channelOpen by remember { mutableStateOf(false) }
    var counterOpen by remember { mutableStateOf(false) }
    val counterContext = LocalContext.current
    var counter by remember {
        mutableStateOf(
            FpsOverlay.isEnabled(counterContext) to PerfOverlay.shown(counterContext).isNotEmpty(),
        )
    }
    val overlayShownCount = PerfOverlay.shown(LocalContext.current).size

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(HoloBlack)) {
            HoloHeader(stringResource(R.string.settings), onBack)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                SectionLabel(stringResource(R.string.section_general))
                AospSettingsRow(
                    icon = R.drawable.ic_settings_language,
                    title = stringResource(R.string.language),
                    summary = languageName(localeTag),
                    onClick = { languageOpen = true },
                )
                HoloDivider()
                // The container decides where the archive's window lives
                // before the guest world exists, so this belongs with the other
                // container-wide choices and not with an entry.
                AospSettingsRow(
                    icon = R.drawable.ic_settings_dock,
                    title = stringResource(R.string.own_window),
                    summary = stringResource(
                        if (standalone) R.string.own_window_on else R.string.own_window_off,
                    ),
                    onClick = { onStandalone(!standalone) },
                    trailing = { SettingsCheckMark(standalone) },
                )
                HoloDivider()
                SettingsRow(
                    title = stringResource(R.string.fps_counter),
                    summary = stringResource(counterLabel(counter)),
                    onClick = { counterOpen = true },
                )
                HoloDivider()
                // The log is the only diagnostic channel there is, so how much
                // of it is kept is a general choice, not behind a developer
                // property that needs adb.
                AospSettingsRow(
                    icon = R.drawable.ic_settings_development,
                    title = stringResource(R.string.log_level),
                    summary = stringResource(logLevelLabel(logLevel)),
                    onClick = { logLevelOpen = true },
                )
                HoloDivider()
                val written = LogFilter.CATEGORIES.filter { it.first !in muted }
                SettingsRow(
                    title = stringResource(R.string.log_content),
                    summary = if (written.isEmpty()) {
                        stringResource(R.string.log_content_none)
                    } else {
                        written.map { stringResource(it.second) }.joinToString(", ")
                    },
                    onClick = { logContentOpen = true },
                )
                SectionLabel(stringResource(R.string.section_personalization))
                AospSettingsRow(
                    icon = R.drawable.ic_settings_home,
                    title = stringResource(R.string.theme),
                    summary = themeName,
                    onClick = onTheme,
                )
                HoloDivider()
                AospSettingsRow(
                    icon = R.drawable.ic_settings_applications,
                    title = stringResource(R.string.wallpaper),
                    summary = wallpaperName,
                    onClick = onWallpaper,
                )
                HoloDivider()
                AospSettingsRow(
                    icon = R.drawable.ic_settings_sound,
                    title = stringResource(R.string.touch_sound),
                    summary = stringResource(touchSoundLabel(touchSound)),
                    onClick = { touchSoundOpen = true },
                )

                SectionLabel(stringResource(R.string.section_display))
                // The two rows below describe the canvas and the pacing of every
                // guest that has no entry of its own; an archive can override
                // both in its details screen.
                AospSettingsRow(
                    icon = R.drawable.ic_settings_display,
                    title = stringResource(R.string.screen_size),
                    summary = resolutionLabel(resolution),
                    onClick = { resolutionOpen = true },
                )
                HoloDivider()
                AospSettingsRow(
                    icon = R.drawable.ic_settings_date_time,
                    title = stringResource(R.string.refresh_rate),
                    summary = refreshLabel(refreshRate),
                    onClick = { refreshRateOpen = true },
                )
                HoloDivider()
                // The render scale trades shaded pixels for heat without
                // touching the layout, so it sits with the canvas choices.
                AospSettingsRow(
                    icon = R.drawable.ic_settings_display,
                    title = stringResource(R.string.resolution_scale),
                    summary = renderScaleLabel(renderScale),
                    onClick = { renderScaleOpen = true },
                )
                HoloDivider()
                AospSettingsRow(
                    icon = R.drawable.ic_settings_sync,
                    title = stringResource(R.string.swap_interval),
                    summary = swapIntervalLabel(swapInterval),
                    onClick = { swapIntervalOpen = true },
                )
                HoloDivider()
                AospSettingsRow(
                    icon = R.drawable.ic_settings_development,
                    title = stringResource(R.string.performance_hints),
                    summary = stringResource(R.string.performance_hints_summary),
                    onClick = { onPerformanceHints(!performanceHints) },
                    trailing = { SettingsCheckMark(performanceHints) },
                )
                HoloDivider()
                // The guest draws at its own size and the compositor stretches
                // the result to the panel, so this is the last point where the
                // detail that stretch costs can be kept, and the last one where
                // an edge rasterised without multisampling can be smoothed.
                AospSettingsRow(
                    icon = R.drawable.ic_settings_applications,
                    title = stringResource(R.string.image_effect),
                    summary = imageModeLabel(imageMode),
                    onClick = { imageModeOpen = true },
                )
                HoloDivider()
                AospSettingsRow(
                    icon = R.drawable.ic_settings_notifications,
                    title = stringResource(R.string.overlay_sections),
                    summary = stringResource(
                        R.string.overlay_sections_count,
                        overlayShownCount,
                        PerfOverlay.Part.entries.size,
                    ),
                    onClick = onOverlaySettings,
                )
                SectionLabel(stringResource(R.string.section_services))
                AospSettingsRow(
                    icon = R.drawable.ic_settings_wireless,
                    title = stringResource(R.string.microg_row_title),
                    summary = when {
                        microG == null -> stringResource(R.string.microg_row_absent)
                        !microGEnabled -> stringResource(R.string.microg_row_disabled)
                        !microG.recommended -> stringResource(
                            R.string.microg_row_mismatch,
                            microG.version,
                            MicroGComponents.VERSION,
                        )
                        else -> stringResource(R.string.microg_row_installed)
                    },
                    onClick = onMicroG,
                    // The checkbox toggles microG; the rest of the row opens the screen.
                    trailing = if (microG != null) {
                        {
                            SettingsCheckToggle(
                                checked = microGEnabled,
                                label = stringResource(R.string.microg_row_title),
                            ) {
                                val next = !microGEnabled
                                MicroGComponents.setEnabled(context, next)
                                microGEnabled = next
                            }
                        }
                    } else {
                        null
                    },
                )
                SectionLabel(stringResource(R.string.section_experimental))
                AospSettingsRow(
                    icon = R.drawable.ic_settings_display,
                    title = stringResource(R.string.widescreen),
                    summary = stringResource(
                        if (widescreen) R.string.widescreen_on else R.string.widescreen_off,
                    ),
                    onClick = { onWidescreen(!widescreen) },
                    trailing = { SettingsCheckMark(widescreen) },
                )
                SectionLabel(stringResource(R.string.section_debug))
                // Diagnostics stay opt-in and warn about their cost right in the row.
                AospSettingsRow(
                    icon = R.drawable.ic_settings_development,
                    title = stringResource(R.string.gl_frame),
                    summary = stringResource(R.string.gl_frame_summary),
                    onClick = { onGlFrame(!glFrame) },
                    trailing = { SettingsCheckMark(glFrame) },
                )
                // Rows for the updater only exist where it can act: a debug
                // package cannot replace the release one, see Updates.enabled.
                if (Updates.enabled) {
                    SectionLabel(stringResource(R.string.section_updates))
                    AospSettingsRow(
                        icon = R.drawable.ic_settings_backup,
                        title = stringResource(R.string.update_channel),
                        summary = channelName(channel),
                        onClick = { channelOpen = true },
                    )
                    HoloDivider()
                    // The row is also the answer: its summary is the state of
                    // the last check, so a tap that finds nothing new still
                    // says so.
                    AospSettingsRow(
                        icon = R.drawable.ic_settings_sync,
                        title = stringResource(R.string.update_check_now),
                        summary = updateSummary(channel, updateStatus),
                        onClick = onCheckUpdates,
                    )
                }
                SectionLabel(stringResource(R.string.section_about))
                AospSettingsRow(
                    icon = R.drawable.ic_settings_about,
                    title = stringResource(R.string.app_name),
                    summary = "${stringResource(R.string.version_label)} $version",
                    onClick = onAbout,
                )
                HoloDivider()
            }
        }

        if (languageOpen) {
            LanguageDialog(
                localeTag = localeTag,
                onPick = {
                    languageOpen = false
                    onLocale(it)
                },
                onDismiss = { languageOpen = false },
            )
        }

        if (logLevelOpen) {
            LogLevelDialog(
                logLevel = logLevel,
                onPick = {
                    logLevelOpen = false
                    onLogLevel(it)
                },
                onDismiss = { logLevelOpen = false },
            )
        }

        if (logContentOpen) {
            LogContentDialog(
                muted = muted,
                onToggle = {
                    muted = if (it in muted) muted - it else muted + it
                    LogFilter.set(logContext, muted)
                },
                onDismiss = { logContentOpen = false },
            )
        }

        if (resolutionOpen) {
            ResolutionDialog(
                selected = resolution,
                onPick = {
                    resolutionOpen = false
                    onResolution(it)
                },
                onDismiss = { resolutionOpen = false },
            )
        }

        if (refreshRateOpen) {
            RefreshRateDialog(
                selected = refreshRate,
                onPick = {
                    refreshRateOpen = false
                    onRefreshRate(it)
                },
                onDismiss = { refreshRateOpen = false },
            )
        }

        if (renderScaleOpen) {
            RenderScaleDialog(
                selected = renderScale,
                onPick = {
                    renderScaleOpen = false
                    onRenderScale(it)
                },
                onDismiss = { renderScaleOpen = false },
            )
        }

        if (swapIntervalOpen) {
            SwapIntervalDialog(
                selected = swapInterval,
                onPick = {
                    swapIntervalOpen = false
                    onSwapInterval(it)
                },
                onDismiss = { swapIntervalOpen = false },
            )
        }

        if (imageModeOpen) {
            ImageModeDialog(
                selected = imageMode,
                onPick = {
                    imageModeOpen = false
                    onImageMode(it)
                },
                onDismiss = { imageModeOpen = false },
            )
        }

        if (counterOpen) {
            ChoiceDialog(
                title = stringResource(R.string.fps_counter),
                options = listOf(
                    false to false,
                    true to false,
                    false to true,
                    true to true,
                ).map { it to stringResource(counterLabel(it)) },
                selected = counter,
                onPick = {
                    counterOpen = false
                    counter = it
                    FpsOverlay.setEnabled(counterContext, it.first)
                    PerfOverlay.setEnabled(counterContext, it.second)
                    // Every section starts hidden; a panel picked here must not be empty.
                    if (it.second && PerfOverlay.shown(counterContext).isEmpty()) {
                        PerfOverlay.Part.entries.forEach {
                            PerfOverlay.setShow(counterContext, it, true)
                        }
                    }
                },
                onDismiss = { counterOpen = false },
            )
        }

        if (touchSoundOpen) {
            ChoiceDialog(
                title = stringResource(R.string.touch_sound),
                options = TouchSound.Mode.entries.map { it to stringResource(touchSoundLabel(it)) },
                selected = touchSound,
                onPick = {
                    touchSoundOpen = false
                    onTouchSound(it)
                },
                onDismiss = { touchSoundOpen = false },
            )
        }

        if (channelOpen) {
            ChannelDialog(
                channel = channel,
                onPick = {
                    channelOpen = false
                    onChannel(it)
                },
                onDismiss = { channelOpen = false },
            )
        }
    }
}

/** Names a choice of (the draggable counter, the performance panel). */
private fun counterLabel(choice: Pair<Boolean, Boolean>): Int = when {
    choice.first && choice.second -> R.string.counter_both
    choice.first -> R.string.counter_simple
    choice.second -> R.string.counter_panel
    else -> R.string.counter_off
}

/** Chooses which sections the performance overlay draws. */
@Composable
fun OverlaySettingsScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(HoloBlack)) {
        HoloHeader(stringResource(R.string.overlay_sections), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SectionLabel(stringResource(R.string.overlay_section_label))
            OverlayToggle(
                part = PerfOverlay.Part.Device,
                title = stringResource(R.string.overlay_device),
                summary = stringResource(R.string.overlay_device_summary),
            )
            HoloDivider()
            OverlayToggle(
                part = PerfOverlay.Part.Fps,
                title = stringResource(R.string.overlay_fps),
                summary = stringResource(R.string.overlay_fps_summary),
            )
            HoloDivider()
            OverlayToggle(
                part = PerfOverlay.Part.FrameTime,
                title = stringResource(R.string.overlay_frame_time),
                summary = stringResource(R.string.overlay_frame_time_summary),
            )
            HoloDivider()
            OverlayToggle(
                part = PerfOverlay.Part.Cpu,
                title = stringResource(R.string.overlay_cpu),
                summary = stringResource(R.string.overlay_cpu_summary),
            )
            HoloDivider()
            OverlayToggle(
                part = PerfOverlay.Part.Ram,
                title = stringResource(R.string.overlay_ram),
                summary = stringResource(R.string.overlay_ram_summary),
            )
            HoloDivider()
            OverlayToggle(
                part = PerfOverlay.Part.Gpu,
                title = stringResource(R.string.overlay_gpu),
                summary = stringResource(R.string.overlay_gpu_summary),
            )
            HoloDivider()
            OverlayToggle(
                part = PerfOverlay.Part.Battery,
                title = stringResource(R.string.overlay_battery),
                summary = stringResource(R.string.overlay_battery_summary),
            )
            HoloDivider()
            OverlayToggle(
                part = PerfOverlay.Part.Display,
                title = stringResource(R.string.overlay_display),
                summary = stringResource(R.string.overlay_display_summary),
            )
            OverlayLook()
        }
    }
}

/** Size, opacity and the colour of the line under the frame rate. */
@Composable
private fun OverlayLook() {
    val context = LocalContext.current
    var rgb by remember { mutableStateOf(PerfOverlay.rgb(context)) }
    SectionLabel(stringResource(R.string.overlay_look))
    FlagRow("average", true, R.string.overlay_average, R.string.overlay_average_summary)
    FlagRow("temperature", true, R.string.overlay_temperature, R.string.overlay_temperature_summary)
    FlagRow("root", false, R.string.overlay_root, R.string.overlay_root_summary)
    CycleRow(
        "format", 2, stringResource(R.string.overlay_format),
        listOf(
            0 to stringResource(R.string.overlay_format_percent),
            1 to stringResource(R.string.overlay_format_number),
            2 to stringResource(R.string.overlay_format_both),
        ),
    )
    FlagRow("values_right", false, R.string.overlay_right, R.string.overlay_right_summary)
    FlagRow("fps_colors", true, R.string.overlay_fps_colors, R.string.overlay_fps_colors_summary)
    FlagRow("rounded", true, R.string.overlay_rounded, R.string.overlay_rounded_summary)
    CycleRow(
        "accent", 0xFF33B5E5.toInt(), stringResource(R.string.overlay_accent),
        listOf(
            0xFF33B5E5.toInt() to stringResource(R.string.overlay_accent_blue),
            0xFF7CF5C4.toInt() to stringResource(R.string.overlay_accent_mint),
            0xFFC39BFF.toInt() to stringResource(R.string.overlay_accent_violet),
            0xFFFFFFFF.toInt() to stringResource(R.string.overlay_accent_white),
        ),
    )
    CycleRow(
        "interval", 400, stringResource(R.string.overlay_interval),
        listOf(200, 400, 600, 1000, 1500, 2000).map {
            it to "${it / 1000f} ${stringResource(R.string.overlay_seconds)}"
        },
    )
    FlagRow("drag", false, R.string.overlay_drag, R.string.overlay_drag_summary)
    PercentRow(stringResource(R.string.overlay_size), PerfOverlay.size(context), 50, 200) {
        PerfOverlay.setNumber(context, "size", it)
    }
    PercentRow(stringResource(R.string.overlay_background), PerfOverlay.background(context), 0, 100) {
        PerfOverlay.setNumber(context, "background", it)
    }
    PercentRow(stringResource(R.string.overlay_text_opacity), PerfOverlay.textOpacity(context), 10, 100) {
        PerfOverlay.setNumber(context, "text_opacity", it)
    }
    ToggleRow(
        title = stringResource(R.string.overlay_rgb),
        summary = stringResource(R.string.overlay_rgb_summary),
        checked = rgb,
        onToggle = {
            rgb = !rgb
            PerfOverlay.setRgb(context, rgb)
        },
    )
    if (rgb) {
        PercentRow(stringResource(R.string.overlay_rgb_speed), PerfOverlay.rgbSpeed(context), 0, 100) {
            PerfOverlay.setNumber(context, "rgb_speed", it)
        }
    }
}

@Composable
private fun FlagRow(key: String, default: Boolean, @StringRes title: Int, @StringRes summary: Int) {
    val context = LocalContext.current
    var on by remember(key) { mutableStateOf(PerfOverlay.flag(context, key, default)) }
    ToggleRow(
        title = stringResource(title),
        summary = stringResource(summary),
        checked = on,
        onToggle = {
            on = !on
            PerfOverlay.setFlag(context, key, on)
        },
    )
}

/** A row that steps to the next choice on a tap. */
@Composable
private fun CycleRow(key: String, default: Int, title: String, options: List<Pair<Int, String>>) {
    val context = LocalContext.current
    var chosen by remember(key) { mutableStateOf(PerfOverlay.number(context, key, default)) }
    Column(
        Modifier
            .fillMaxWidth()
            .kitKatClickable(onClick = {
                val next = options[(options.indexOfFirst { it.first == chosen } + 1) % options.size]
                chosen = next.first
                PerfOverlay.setNumber(context, key, chosen)
            })
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(title, color = HoloText, fontSize = 16.sp)
        Spacer(Modifier.height(3.dp))
        Text(options.firstOrNull { it.first == chosen }?.second.orEmpty(), color = HoloDim, fontSize = 13.sp)
    }
}

@Composable
private fun PercentRow(title: String, initial: Int, lowest: Int, highest: Int, onPick: (Int) -> Unit) {
    var value by remember { mutableStateOf(initial.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("$title: ${value.toInt()}%", color = HoloText, fontSize = 16.sp)
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { onPick(value.toInt()) },
            valueRange = lowest.toFloat()..highest.toFloat(),
        )
    }
}

@Composable
private fun OverlayToggle(part: PerfOverlay.Part, title: String, summary: String) {
    val context = LocalContext.current
    var shown by remember(part) { mutableStateOf(PerfOverlay.show(context, part)) }
    ToggleRow(
        title = title,
        summary = summary,
        checked = shown,
        onToggle = {
            shown = !shown
            PerfOverlay.setShow(context, part, shown)
        },
    )
}

/**
 * The entries of one package as raw text: the file format is the interface, so
 * what is edited here is exactly what the file holds.
 */
@Composable
fun SilenceEditorScreen(
    packageName: String,
    title: String,
    onDone: () -> Unit,
    onBack: () -> Unit = onDone,
) {
    var text by remember(packageName) { mutableStateOf(Silence.effective(packageName) ?: "") }
    Column(Modifier.fillMaxSize().background(HoloBlack)) {
        HoloHeader(title, onBack)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                packageName,
                color = HoloDim,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.silence_hint), color = HoloDim, fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .kitKatTextArea(),
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxSize(),
                    textStyle = TextStyle(
                        color = HoloText,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 20.sp,
                    ),
                    cursorBrush = SolidColor(HoloBlue),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HoloButton(
                label = stringResource(R.string.silence_save),
                enabled = true,
                modifier = Modifier.weight(1f),
            ) {
                Silence.save(packageName, text)
                onDone()
            }
            HoloButton(
                label = stringResource(R.string.silence_reset),
                enabled = true,
                modifier = Modifier.weight(1f),
            ) {
                // Deleting the file returns the package to its shipped
                // default; the field then shows what will actually run.
                Silence.reset(packageName)
                text = Silence.effective(packageName) ?: ""
            }
        }
    }
}

/** The string a level is shown as; the log itself records the English name. */
@StringRes
private fun logLevelLabel(level: Int): Int = when (level) {
    ArmbatLog.OFF -> R.string.log_level_off
    ArmbatLog.ERROR -> R.string.log_level_error
    ArmbatLog.WARN -> R.string.log_level_warn
    ArmbatLog.DEBUG -> R.string.log_level_debug
    ArmbatLog.TRACE -> R.string.log_level_trace
    else -> R.string.log_level_info
}

/** The name a channel is shown as, in the row and in its picker. */
@Composable
private fun channelName(channel: String): String = stringResource(
    if (channel == Updates.NIGHTLY) {
        R.string.update_channel_nightly
    } else {
        R.string.update_channel_release
    },
)

/** What the update row says under its title: the channel, and the last answer. */
@Composable
private fun updateSummary(channel: String, status: Updates.Status): String {
    val name = channelName(channel)
    return when (status) {
        Updates.Status.Idle -> stringResource(R.string.update_check, name)
        Updates.Status.Checking -> stringResource(R.string.update_checking)
        Updates.Status.UpToDate -> stringResource(R.string.update_up_to_date, name)
        is Updates.Status.Available -> stringResource(
            R.string.update_available,
            status.update.version,
        )
        is Updates.Status.Failed -> stringResource(R.string.update_failed)
    }
}

/** AOSP 4.4 list item: icon, title and summary on one flat vertical row. */
@Composable
private fun AospSettingsRow(
    @DrawableRes icon: Int,
    title: String,
    summary: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .kitKatClickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(28.dp).padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(
                title,
                color = HoloText,
                fontSize = 18.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                summary,
                color = HoloDim,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(6.dp))
            trailing()
        }
    }
}

@Composable
private fun SettingsCheckMark(checked: Boolean) {
    Image(
        painter = painterResource(
            if (checked) R.drawable.btn_check_on_holo_dark
            else R.drawable.btn_check_off_holo_dark,
        ),
        contentDescription = null,
        modifier = Modifier.size(32.dp),
    )
}

@Composable
private fun SettingsCheckToggle(checked: Boolean, label: String, onToggle: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .kitKatClickable(onClick = onToggle)
            .semantics {
                contentDescription = label
                role = Role.Checkbox
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            },
        contentAlignment = Alignment.Center,
    ) {
        SettingsCheckMark(checked)
    }
}

/** A settings entry: title, current value underneath, chevron to say it opens. */
@Composable
private fun SettingsRow(title: String, summary: String, onClick: () -> Unit) {
    // A floor on the height, not a fixed one: a localized title or a longer
    // summary wraps, and a row that cannot grow lets its text run into the next
    // one instead.
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .kitKatClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = HoloText, fontSize = 16.sp, fontWeight = FontWeight.Normal)
            Spacer(Modifier.height(3.dp))
            Text(summary, color = HoloDim, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Chevron()
    }
}

/**
 * A settings entry that is a value of its own rather than a menu: the whole row
 * is the switch, and the square on the right says what the value is.
 */
@Composable
private fun ToggleRow(
    title: String,
    summary: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .kitKatClickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = HoloText, fontSize = 16.sp, fontWeight = FontWeight.Normal)
            Spacer(Modifier.height(3.dp))
            Text(summary, color = HoloDim, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Image(
            painter = painterResource(
                if (checked) R.drawable.btn_check_on_holo_dark
                else R.drawable.btn_check_off_holo_dark,
            ),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun Chevron() {
    val color = HoloDim.copy(alpha = 0.85f)
    Canvas(Modifier.size(9.dp)) {
        val width = size.width
        val height = size.height
        val stroke = width * 0.18f
        drawLine(
            color = color,
            start = Offset(width * 0.15f, height * 0.10f),
            end = Offset(width * 0.80f, height * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(width * 0.80f, height * 0.50f),
            end = Offset(width * 0.15f, height * 0.90f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun LanguageDialog(
    localeTag: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ChoiceDialog(
        title = stringResource(R.string.language),
        options = LANGUAGE_TAGS.map { it to languageName(it) },
        selected = localeTag,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

@Composable
private fun LogLevelDialog(
    logLevel: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    // Loudest first: the top of the list is the quiet setting a user picks when
    // a game is fine and the log is only being kept in case it stops being fine.
    ChoiceDialog(
        title = stringResource(R.string.log_level),
        options = listOf(
            ArmbatLog.OFF to stringResource(R.string.log_level_off),
            ArmbatLog.ERROR to stringResource(R.string.log_level_error),
            ArmbatLog.WARN to stringResource(R.string.log_level_warn),
            ArmbatLog.INFO to stringResource(R.string.log_level_info),
            ArmbatLog.DEBUG to stringResource(R.string.log_level_debug),
            ArmbatLog.TRACE to stringResource(R.string.log_level_trace),
        ),
        selected = logLevel,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

private fun appCounterLabel(choice: String?): Int = when (choice) {
    null -> R.string.counter_global
    "off" -> R.string.counter_off
    "simple" -> R.string.counter_simple
    "panel" -> R.string.counter_panel
    "both" -> R.string.counter_both
    else -> R.string.counter_global
}

/** What goes into the log: any number of categories, ticked in place. */
@Composable
private fun LogContentDialog(
    muted: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                stringResource(R.string.log_content),
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp),
            )
            Text(
                stringResource(R.string.log_category_hint),
                color = HoloDim,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            )
            // Scrolls on its own: in landscape the list is taller than the screen.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                for ((category, label) in LogFilter.CATEGORIES) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .kitKatClickable { onToggle(category) }
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(label),
                            color = HoloText,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f),
                        )
                        SettingsCheckMark(category !in muted)
                    }
                }
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                DialogAction(
                    text = stringResource(R.string.ok),
                    onClick = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun ChannelDialog(
    channel: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ChoiceDialog(
        title = stringResource(R.string.update_channel),
        options = listOf(
            Updates.RELEASE to stringResource(R.string.update_channel_release),
            Updates.NIGHTLY to stringResource(R.string.update_channel_nightly),
        ),
        selected = channel,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/**
 * The canvas a size choice stands for, as the row and the picker show it.
 *
 * The native entry names the panel's own pixels because that is the whole
 * promise of it: the largest mode the display has, not whatever it runs at.
 */
@Composable
private fun resolutionLabel(resolution: GuestScreen.Resolution): String = when (resolution) {
    GuestScreen.Resolution.AUTO -> stringResource(R.string.resolution_auto)
    GuestScreen.Resolution.P720 -> "1280 × 720"
    GuestScreen.Resolution.P1080 -> "1920 × 1080"
    GuestScreen.Resolution.P1440 -> "2560 × 1440"
    GuestScreen.Resolution.P2160 -> "3840 × 2160"
    GuestScreen.Resolution.NATIVE -> {
        val (short, long) = GuestScreen.panelSize(LocalContext.current)
        stringResource(R.string.resolution_native, long, short)
    }
}

/** The rate a choice stands for; the automatic one keeps the era's rate. */
@Composable
private fun refreshLabel(hz: Int): String =
    if (hz == GuestScreen.AUTO_RATE) {
        stringResource(R.string.refresh_auto)
    } else {
        "$hz Hz"
    }

/** The fraction of the window a guest renders into (see GuestGraphics). */
@Composable
private fun renderScaleLabel(percent: Int): String =
    if (percent == GuestGraphics.SCALE_FULL) {
        stringResource(R.string.resolution_scale_full)
    } else {
        stringResource(R.string.resolution_scale_value, percent)
    }

/** How the user's vsync choice reads (see GuestGraphics.SwapInterval). */
@Composable
private fun swapIntervalLabel(interval: GuestGraphics.SwapInterval): String = when (interval) {
    GuestGraphics.SwapInterval.AUTO -> stringResource(R.string.swap_interval_auto)
    GuestGraphics.SwapInterval.OFF -> stringResource(R.string.swap_interval_off)
    GuestGraphics.SwapInterval.ON -> stringResource(R.string.swap_interval_on)
}

/** What the output effect does with the finished frame (see GuestImage). */
@Composable
private fun imageModeLabel(mode: Int): String = when (mode) {
    GuestImage.MODE_SHARPEN -> stringResource(R.string.image_effect_sharpen)
    GuestImage.MODE_SMAA -> stringResource(R.string.image_effect_smaa)
    GuestImage.MODE_XBRZ -> stringResource(R.string.image_effect_xbrz)
    else -> stringResource(R.string.image_effect_off)
}

/** The effect applied to the finished frame by default for every archive. */
@Composable
private fun ImageModeDialog(
    selected: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ChoiceDialog(
        title = stringResource(R.string.image_effect),
        options = listOf(
            GuestImage.MODE_OFF to imageModeLabel(GuestImage.MODE_OFF),
            GuestImage.MODE_SHARPEN to imageModeLabel(GuestImage.MODE_SHARPEN),
            GuestImage.MODE_SMAA to imageModeLabel(GuestImage.MODE_SMAA),
            GuestImage.MODE_XBRZ to imageModeLabel(GuestImage.MODE_XBRZ),
        ),
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

private fun touchSoundLabel(mode: TouchSound.Mode): Int = when (mode) {
    TouchSound.Mode.OFF -> R.string.touch_sound_off
    TouchSound.Mode.KITKAT -> R.string.touch_sound_kitkat
    TouchSound.Mode.BUBBLE -> R.string.touch_sound_bubble
    TouchSound.Mode.CUSTOM -> R.string.touch_sound_custom
}

/** The sizes offered for every archive that has no entry of its own. */
@Composable
private fun ResolutionDialog(
    selected: GuestScreen.Resolution,
    onPick: (GuestScreen.Resolution) -> Unit,
    onDismiss: () -> Unit,
) {
    ChoiceDialog(
        title = stringResource(R.string.screen_size),
        options = GuestScreen.Resolution.entries.map { it to resolutionLabel(it) },
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The render scales offered for every archive (see GuestGraphics.SCALES). */
@Composable
private fun RenderScaleDialog(
    selected: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ChoiceDialog(
        title = stringResource(R.string.resolution_scale),
        options = GuestGraphics.SCALES.map { it to renderScaleLabel(it) },
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The three vsync policies (see GuestGraphics.SwapInterval). */
@Composable
private fun SwapIntervalDialog(
    selected: GuestGraphics.SwapInterval,
    onPick: (GuestGraphics.SwapInterval) -> Unit,
    onDismiss: () -> Unit,
) {
    ChoiceDialog(
        title = stringResource(R.string.swap_interval),
        options = GuestGraphics.SwapInterval.entries.map { it to swapIntervalLabel(it) },
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The rates this display can actually show (see GuestScreen.refreshChoices). */
@Composable
private fun RefreshRateDialog(
    selected: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    ChoiceDialog(
        title = stringResource(R.string.refresh_rate),
        options = GuestScreen.refreshChoices(context, selected)
            .map { it to refreshLabel(it) },
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The same size list with the global setting as the first entry. */
@Composable
private fun PackageResolutionDialog(
    selected: GuestScreen.Resolution?,
    onPick: (GuestScreen.Resolution?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val inherit = stringResource(
        R.string.display_inherit,
        resolutionLabel(GuestScreen.resolution(context, null)),
    )
    val options = listOf<Pair<GuestScreen.Resolution?, String>>(null to inherit) +
        GuestScreen.Resolution.entries.map { it to resolutionLabel(it) }
    ChoiceDialog(
        title = stringResource(R.string.screen_size),
        options = options,
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The same rate list with the global setting as the first entry. */
@Composable
private fun PackageRefreshRateDialog(
    selected: Int?,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val inherit = stringResource(
        R.string.display_inherit,
        refreshLabel(GuestScreen.refreshRate(context, null)),
    )
    val options = listOf<Pair<Int?, String>>(null to inherit) +
        GuestScreen.refreshChoices(context, selected ?: GuestScreen.AUTO_RATE)
            .map { it to refreshLabel(it) }
    ChoiceDialog(
        title = stringResource(R.string.refresh_rate),
        options = options,
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The render scales with the global setting as the first entry. */
@Composable
private fun PackageRenderScaleDialog(
    selected: Int?,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf<Pair<Int?, String>>(
        null to stringResource(R.string.display_default),
    ) + GuestGraphics.SCALES.map { it to renderScaleLabel(it) }
    ChoiceDialog(
        title = stringResource(R.string.resolution_scale),
        options = options,
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The vsync policies with the global setting as the first entry. */
@Composable
private fun PackageSwapIntervalDialog(
    selected: GuestGraphics.SwapInterval?,
    onPick: (GuestGraphics.SwapInterval?) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf<Pair<GuestGraphics.SwapInterval?, String>>(
        null to stringResource(R.string.display_default),
    ) + GuestGraphics.SwapInterval.entries.map { it to swapIntervalLabel(it) }
    ChoiceDialog(
        title = stringResource(R.string.swap_interval),
        options = options,
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The two values of widescreen with the global default as the first entry. */
@Composable
private fun PackageWidescreenDialog(
    selected: Boolean?,
    onPick: (Boolean?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val global = GuestScreen.widescreen(context, null)
    val inherit = stringResource(
        R.string.display_inherit,
        stringResource(if (global) R.string.widescreen_on else R.string.widescreen_off),
    )
    ChoiceDialog(
        title = stringResource(R.string.widescreen),
        options = listOf<Pair<Boolean?, String>>(
            null to inherit,
            true to stringResource(R.string.widescreen_on),
            false to stringResource(R.string.widescreen_off),
        ),
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The post-processing modes with the global default as the first entry. */
@Composable
private fun PackageImageModeDialog(
    selected: Int?,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val inherit = stringResource(
        R.string.display_inherit,
        imageModeLabel(GuestImage.mode(context, null)),
    )
    ChoiceDialog(
        title = stringResource(R.string.image_effect),
        options = listOf<Pair<Int?, String>>(
            null to inherit,
            GuestImage.MODE_OFF to imageModeLabel(GuestImage.MODE_OFF),
            GuestImage.MODE_SHARPEN to imageModeLabel(GuestImage.MODE_SHARPEN),
            GuestImage.MODE_SMAA to imageModeLabel(GuestImage.MODE_SMAA),
            GuestImage.MODE_XBRZ to imageModeLabel(GuestImage.MODE_XBRZ),
        ),
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/** The two window modes with the global default as the first entry. */
@Composable
private fun PackageStandaloneDialog(
    selected: Boolean?,
    onPick: (Boolean?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val global = LaunchMode.standalone(context, null)
    val inherit = stringResource(
        R.string.display_inherit,
        stringResource(if (global) R.string.own_window_on else R.string.own_window_off),
    )
    ChoiceDialog(
        title = stringResource(R.string.own_window),
        options = listOf<Pair<Boolean?, String>>(
            null to inherit,
            true to stringResource(R.string.own_window_on),
            false to stringResource(R.string.own_window_off),
        ),
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/**
 * The dimmed layer a dialog sits on.
 *
 * It takes the touches that land outside the panel: a layer that only paints
 * would let a tap through to the launcher underneath, and a modal alert whose
 * background still starts applications is not modal.
 */
@Composable
internal fun Modifier.scrim(): Modifier {
    val input = remember { MutableInteractionSource() }
    return clickable(interactionSource = input, indication = null, onClick = {})
}

/**
 * Where a picked archive goes.
 *
 * A cache archive keeps the folder layout it was packed from, and the list names
 * the four layouts that actually occur instead of showing a file tree. Three of
 * them are addresses inside a game, so they carry the game as the second half of
 * the address; the fourth sorts the archive by its contents: expansion files go
 * to the obb tree, everything else to game data.
 */
@Composable
fun DataDialog(
    fileName: String,
    apps: List<ApkInfo>,
    app: ApkInfo?,
    target: GuestData.Target,
    onApp: (ApkInfo) -> Unit,
    onTarget: (GuestData.Target) -> Unit,
    onUnpack: () -> Unit,
    onDismiss: () -> Unit,
) {
    var chooseApp by remember { mutableStateOf(false) }
    var chooseTarget by remember { mutableStateOf(false) }
    // A destination inside the game's own folders is only half an address: the
    // other half is which game. The list asks for that half after the user picks
    // such a destination, and never before -- "as packed" needs no game at all,
    // because the archive's own Android/obb and Android/data prefixes already
    // name it.
    var pendingTarget by remember { mutableStateOf(GuestData.Target.ROOT) }
    val needsApp = target != GuestData.Target.ROOT
    val ready = !needsApp || app != null
    val targetOptions = listOf(
        GuestData.Target.ROOT to stringResource(R.string.data_target_root),
        GuestData.Target.INTERNAL to stringResource(R.string.data_target_internal),
        GuestData.Target.EXTERNAL to stringResource(R.string.data_target_external),
        GuestData.Target.DATA to stringResource(R.string.data_target_data),
    )
    val targetLabel = targetOptions.first { it.first == target }.second
    val targetSummary = if (needsApp) {
        "$targetLabel · ${app?.label ?: stringResource(R.string.none)}"
    } else {
        targetLabel
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                stringResource(R.string.data_unpack_title),
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp),
            )
            Text(
                fileName,
                color = HoloDim,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            )
            HoloDivider()
            SettingsRow(
                title = stringResource(R.string.data_unpack_where),
                summary = targetSummary,
                onClick = { chooseTarget = true },
            )
            if (!ready) {
                Text(
                    stringResource(R.string.data_unpack_need_app),
                    color = HoloRust,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                DialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                )
                Spacer(Modifier.width(8.dp))
                DialogAction(
                    text = stringResource(R.string.data_unpack),
                    enabled = ready,
                    onClick = onUnpack,
                )
            }
        }

        if (chooseTarget) {
            ChoiceDialog(
                title = stringResource(R.string.data_unpack_where),
                options = targetOptions,
                selected = target,
                onPick = { picked ->
                    chooseTarget = false
                    when {
                        // The archive's own layout needs no owner.
                        picked == GuestData.Target.ROOT -> onTarget(picked)
                        // A destination inside a game is applied together with
                        // the game, so the archive never lands in the wrong
                        // package's folder.
                        apps.isNotEmpty() -> {
                            pendingTarget = picked
                            chooseApp = true
                        }
                        // An empty library has no game to attach to; the hint
                        // under the row says what is missing.
                        else -> onTarget(picked)
                    }
                },
                onDismiss = { chooseTarget = false },
            )
        }

        if (chooseApp) {
            ChoiceDialog(
                title = stringResource(R.string.data_unpack_app),
                options = apps.map { it.packageName to it.label },
                selected = app?.packageName.orEmpty(),
                onPick = { packageName ->
                    chooseApp = false
                    apps.firstOrNull { it.packageName == packageName }?.let { picked ->
                        onApp(picked)
                        onTarget(pendingTarget)
                    }
                },
                onDismiss = { chooseApp = false },
            )
        }
    }
}

/**
 * A copy in flight.
 *
 * An expansion file is the largest thing this application ever writes -- a
 * gigabyte is normal -- so the shell cannot just freeze until it lands: the
 * panel says how far it got and is the only way to stop it.
 */
@Composable
fun DataProgressDialog(name: String, percent: Int, onCancel: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                stringResource(R.string.data_progress_title),
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp),
            )
            Text(
                name,
                color = HoloDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            KitKatProgressBar(
                progress = percent / 100f,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth(),
            )
            Text(
                stringResource(R.string.data_progress_percent, percent.coerceIn(0, 100)),
                color = HoloText,
                fontSize = 15.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                DialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = onCancel,
                )
            }
        }
    }
}

/** A list of exclusive choices in a panel, the way the platform of the era did it. */
@Composable
internal fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                title,
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
            )
            for ((value, label) in options) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .kitKatClickable { onPick(value) }
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        color = HoloText,
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f),
                    )
                    RadioMark(selected = value == selected)
                }
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                DialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                )
            }
        }
    }
}

/**
 * An alert of the era: a dark panel over a dimmed screen, a blue title, the
 * message, and a single blue answer. The container never uses a floating snack
 * text for something the user has to acknowledge.
 */
@Composable
fun MessageDialog(title: String, text: String?, onDismiss: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                title,
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
            )
            if (!text.isNullOrEmpty()) {
                Text(
                    text,
                    color = HoloDim,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                )
            } else {
                Spacer(Modifier.height(8.dp))
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                DialogAction(
                    text = stringResource(R.string.ok),
                    onClick = onDismiss,
                )
            }
        }
    }
}

/**
 * The same alert with a destructive answer and a way out: the platform never
 * removes an application on the first tap, and neither does the container.
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String?,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                title,
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
            )
            if (!text.isNullOrEmpty()) {
                Text(
                    text,
                    color = HoloDim,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                )
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                )
                Spacer(Modifier.width(8.dp))
                DialogAction(
                    text = confirm,
                    color = HoloBlue,
                    onClick = onConfirm,
                )
            }
        }
    }
}

/**
 * The offer of a newer build: the same dark panel as every other alert, with the
 * version, the state of the download and two answers. The download starts only
 * after the user asks for it, because a nightly is tens of megabytes over a
 * connection the user may be paying for.
 */
@Composable
fun UpdateDialog(
    version: String,
    download: Int,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    // -1 means nothing is being fetched: the panel is a question again.
    val busy = download >= 0
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .scrim(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .kitKatDialog(),
        ) {
            Text(
                stringResource(R.string.update_title),
                color = HoloBlue,
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
            )
            Text(
                if (busy) {
                    stringResource(R.string.update_downloading, download)
                } else {
                    stringResource(R.string.update_detail, version)
                },
                color = HoloDim,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            )
            if (busy) {
                KitKatProgressBar(
                    progress = download / 100f,
                    modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
                )
            }
            HoloDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DialogAction(
                    text = stringResource(R.string.update_later),
                    enabled = !busy,
                    onClick = onDismiss,
                )
                Spacer(Modifier.width(8.dp))
                DialogAction(
                    text = stringResource(R.string.update_now),
                    enabled = !busy,
                    onClick = onInstall,
                )
            }
        }
    }
}

@Composable
fun AboutScreen(appCount: Int, version: String, onBack: () -> Unit = {}) {
    val context = LocalContext.current
    val openLink = { url: String ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
        Unit
    }
    Column(Modifier.fillMaxSize().background(HoloBlack)) {
        HoloHeader(stringResource(R.string.about), onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(30.dp))
                AppMark()
                Spacer(Modifier.height(16.dp))
                Text(
                    "Armbat",
                    color = HoloText,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    "${stringResource(R.string.version_label)} $version",
                    color = HoloDim,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    pluralStringResource(R.plurals.app_count, appCount, appCount),
                    color = HoloDim,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(26.dp))
                Text(
                    stringResource(R.string.about_description),
                    color = HoloDim,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                Image(
                    painter = painterResource(R.drawable.mascot),
                    contentDescription = null,
                    modifier = Modifier.height(240.dp),
                    contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.height(8.dp))
            }

            SectionLabel(stringResource(R.string.section_links))
            AboutLinkRow(stringResource(R.string.link_website), "armbat.dev") {
                openLink("https://armbat.dev")
            }
            HoloDivider()
            AboutLinkRow(stringResource(R.string.link_github), "github.com/dima-xd/armbat") {
                openLink("https://github.com/dima-xd/armbat")
            }
            HoloDivider()
            AboutLinkRow(stringResource(R.string.link_discord), "discord.gg/dSpQ7XamWT") {
                openLink("https://discord.gg/dSpQ7XamWT")
            }

            SectionLabel(stringResource(R.string.section_support))
            AboutLinkRow(
                title = stringResource(R.string.link_monthly),
                value = "boosty.to/dev.armbat",
            ) {
                openLink("https://boosty.to/dev.armbat")
            }
            HoloDivider()
            AboutLinkRow(
                title = stringResource(R.string.link_donation),
                value = "dalink.to/dimaxddd",
            ) {
                openLink("https://dalink.to/dimaxddd")
            }
            HoloDivider()
            AboutLinkRow(
                title = stringResource(R.string.link_crypto),
                value = "abuchi.lol/support",
            ) {
                openLink("https://abuchi.lol/support")
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(24.dp))
                HoloDivider()
                Spacer(Modifier.height(14.dp))
                Text(
                    stringResource(R.string.about_license),
                    color = HoloDim.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    letterSpacing = 0.5.sp,
                )
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

/**
 * The real launcher mark: the vector foreground on its white adaptive-icon
 * background, so the icon in the launcher and the one here are the same art.
 */
@Composable
private fun AppMark() {
    Box(
        Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .border(1.dp, Color(0xFFB9B9C6), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground_ny),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun AboutLinkRow(
    title: String,
    value: String,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .kitKatClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (highlight) HoloBlue else HoloText,
                fontSize = 15.sp,
                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                value,
                color = HoloDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Chevron()
    }
}


@Composable
private fun RadioMark(selected: Boolean) {
    Image(
        painter = painterResource(
            if (selected) R.drawable.btn_radio_on_holo_dark
            else R.drawable.btn_radio_off_holo_dark,
        ),
        contentDescription = null,
        modifier = Modifier.size(32.dp),
    )
}

@Composable
fun AppsScreen(
    apps: List<ApkInfo>,
    running: String?,
    sort: UiCustomization.AppSort,
    onSort: (UiCustomization.AppSort) -> Unit,
    onLaunch: (ApkInfo) -> Unit,
    onMenu: (ApkInfo, Rect) -> Unit,
    onBack: () -> Unit = {},
) {
    val ordered = remember(apps, sort) { sortApps(apps, sort) }
    var sortAnchor by remember { mutableStateOf<Rect?>(null) }
    var sortBounds by remember { mutableStateOf(Rect.Zero) }
    Column(Modifier.fillMaxSize().background(HoloBlack)) {
        HoloHeader(stringResource(R.string.apps), onBack) {
            HeaderIconButton(
                icon = R.drawable.ic_menu_sort_alphabetically,
                description = stringResource(R.string.apps_sort),
                modifier = Modifier.onGloballyPositioned { sortBounds = it.boundsInWindow() },
                onClick = { sortAnchor = sortBounds },
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(COLUMNS),
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
        ) {
            items(ordered, key = { it.path }) { app ->
                Box(Modifier.height(92.dp)) {
                    LauncherTile(
                        app = app,
                        loading = running == app.path,
                        onLaunch = { onLaunch(app) },
                        onMenu = { anchor -> onMenu(app, anchor) },
                    )
                }
            }
        }
    }

    sortAnchor?.let { anchor ->
        AppsSortMenu(
            anchor = anchor,
            current = sort,
            onPick = {
                onSort(it)
                sortAnchor = null
            },
            onDismiss = { sortAnchor = null },
        )
    }
}

/** One 48dp slot in the action bar: an icon that opens something. */
@Composable
private fun HeaderIconButton(
    @DrawableRes icon: Int,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .fillMaxHeight()
            .width(48.dp)
            .kitKatClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = description,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Orders the library the way the Apps screen was asked to show it. */
private fun sortApps(apps: List<ApkInfo>, sort: UiCustomization.AppSort): List<ApkInfo> {
    val collator = Collator.getInstance()
    return when (sort) {
        UiCustomization.AppSort.NAME_ASC ->
            apps.sortedWith { a, b -> collator.compare(a.label, b.label) }
        UiCustomization.AppSort.NAME_DESC ->
            apps.sortedWith { a, b -> collator.compare(b.label, a.label) }
        UiCustomization.AppSort.DATE_NEWEST -> apps.sortedByDescending { it.modifiedMs }
        UiCustomization.AppSort.DATE_OLDEST -> apps.sortedBy { it.modifiedMs }
    }
}

/** The panel the sort action opens, in the shape of the era's context menu. */
@Composable
private fun AppsSortMenu(
    anchor: Rect,
    current: UiCustomization.AppSort,
    onPick: (UiCustomization.AppSort) -> Unit,
    onDismiss: () -> Unit,
) {
    val entries = listOf(
        UiCustomization.AppSort.NAME_ASC to R.string.apps_sort_name_asc,
        UiCustomization.AppSort.NAME_DESC to R.string.apps_sort_name_desc,
        UiCustomization.AppSort.DATE_NEWEST to R.string.apps_sort_date_newest,
        UiCustomization.AppSort.DATE_OLDEST to R.string.apps_sort_date_oldest,
    )
    Popup(
        popupPositionProvider = ContextMenuPosition(anchor),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .width(232.dp)
                .kitKatPopup()
                .padding(vertical = 6.dp),
        ) {
            Text(
                stringResource(R.string.apps_sort),
                color = HoloDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(
                    start = 14.dp,
                    end = 14.dp,
                    top = 6.dp,
                    bottom = 6.dp,
                ),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .ninePatchBackground(rememberNinePatch(R.drawable.list_divider_holo_dark)),
            )
            for ((sort, label) in entries) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .kitKatClickable { onPick(sort) }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(label),
                        color = if (sort == current) HoloBlue else HoloText,
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (sort == current) {
                        Image(
                            painter = painterResource(R.drawable.btn_radio_on_holo_dark),
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun addedLabel(milliseconds: Long): String = remember(milliseconds) {
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(milliseconds))
}

@Composable
private fun sizeLabel(bytes: Long): String {
    val megabytes = bytes / 1048576.0
    return if (megabytes >= 1.0) {
        String.format(Locale.US, "%.1f %s", megabytes, stringResource(R.string.unit_mb))
    } else {
        String.format(Locale.US, "%.0f %s", bytes / 1024.0, stringResource(R.string.unit_kb))
    }
}
