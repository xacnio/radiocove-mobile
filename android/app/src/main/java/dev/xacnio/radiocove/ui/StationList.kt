package dev.xacnio.radiocove.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.Toasts
import dev.xacnio.radiocove.core.View
import dev.xacnio.radiocove.core.t
import uniffi.radiocove_mobile.GroupKind
import uniffi.radiocove_mobile.Station
import kotlin.math.roundToInt

@Composable
fun StationListScreen(onMenu: (() -> Unit)?) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.primary)) {
        ListHeader(onMenu)
        val list = Radio.visible
        when {
            Radio.libraryError != null -> Empty(Radio.libraryError!!)
            Radio.library.isEmpty() && Radio.view == View.Library && Radio.filter == null && Radio.search.isEmpty() -> FirstRun()
            list.isEmpty() -> Empty(
                if (Radio.view == View.Favorites && Radio.search.isEmpty()) t("stationList.noFavorites", "You haven't added any favorite radios yet")
                else t("stationList.notFound", "No radios found"),
            )
            Radio.settings.stationGrid -> StationGrid(list)
            else -> StationRows(list)
        }
    }
}

@Composable
private fun ListHeader(onMenu: (() -> Unit)?) {
    val p = LocalPalette.current
    val filter = Radio.filter
    val favorites = Radio.view == View.Favorites
    val title = filter?.title ?: if (favorites) t("sidebar.favorites", "Favorites") else t("sidebar.allRadios", "All Radios")
    Column(
        Modifier
            .fillMaxWidth()
            .background(androidx.compose.ui.graphics.lerp(p.primary, p.secondary, 0.5f))
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val back = filter != null || favorites
            if (back || onMenu != null) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape).tap {
                        if (back) Radio.select(View.Library) else onMenu?.invoke()
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Ico(if (back) R.drawable.ic_arrow_left else R.drawable.ic_list, 18.dp, p.muted)
                }
                Spacer(Modifier.width(6.dp))
            }
            Ico(if (favorites) R.drawable.ic_heart else R.drawable.ic_radio, 18.dp, p.accent)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Txt(title, size = 18.sp, weight = FontWeight.Bold)
                Txt(
                    "${Radio.visible.size} ${t("common.stations", "radios")}",
                    Modifier.padding(start = 2.dp), size = 10.sp, color = p.subtle,
                )
            }
            if (Ui.reordering) {
                ActionPill(t("mobile.done", "Done"), p.accent, icon = R.drawable.ic_check) { Ui.reordering = false }
            } else {
                if (onMenu != null) {
                    // Phone: the label crowds the title, so keep just the plus.
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(p.accent.copy(alpha = 0.12f))
                            .tap { Ui.addChoice = true },
                        contentAlignment = Alignment.Center,
                    ) { Ico(R.drawable.ic_plus, 16.dp, p.accent) }
                } else {
                    ActionPill(t("stationList.addRadio", "Add Radio"), p.accent, icon = R.drawable.ic_plus) { Ui.addChoice = true }
                }
                Spacer(Modifier.width(4.dp))
                ViewOptions()
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(
                Radio.search, t("stationList.searchPlaceholder", "Search radio..."), Modifier.weight(1f),
            ) { Radio.setSearchText(it) }
            SortBox()
        }
    }
    Divider()
}

@Composable
fun SearchField(value: String, placeholder: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier.height(38.dp).clip(RoundedCornerShape(8.dp)).background(p.surface).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(R.drawable.ic_search, 14.dp, p.subtle)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Txt(placeholder, size = 13.sp, color = p.subtle)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontFamily = Manrope, fontSize = 13.sp, color = p.text),
                cursorBrush = SolidColor(p.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Box(Modifier.size(24.dp).tap { onChange("") }, contentAlignment = Alignment.Center) {
                Ico(R.drawable.ic_x, 14.dp, p.subtle)
            }
        }
    }
}

@Composable
private fun SortBox() {
    val p = LocalPalette.current
    val settings = Radio.settings
    var open by remember { mutableStateOf(false) }
    val manual = settings.sortBy == "manual"
    val label = when (settings.sortBy) {
        "name" -> t("common.name", "Name")
        "country" -> t("common.country", "Country")
        else -> t("common.manual", "Manual")
    }
    Row(
        Modifier.height(38.dp).clip(RoundedCornerShape(8.dp)).background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(8.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Row(
                Modifier.fillMaxHeight().tap { open = true }.padding(start = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(label, size = 11.sp, weight = FontWeight.SemiBold, color = p.muted)
                Spacer(Modifier.width(4.dp))
                Ico(R.drawable.ic_chevron_down, 12.dp, p.muted)
            }
            Menu(open, { open = false }) {
                for ((key, text) in listOf("manual" to t("common.manual", "Manual"), "name" to t("common.name", "Name"), "country" to t("common.country", "Country"))) {
                    MenuItem(text, checked = settings.sortBy == key) {
                        open = false
                        Radio.updateSettings { it.copy(sortBy = key) }
                    }
                }
            }
        }
        Box(
            Modifier.size(34.dp).tap(!manual) {
                Radio.updateSettings { it.copy(sortOrder = if (it.sortOrder == "desc") "asc" else "desc") }
            },
            contentAlignment = Alignment.Center,
        ) {
            Ico(
                if (settings.sortOrder == "desc") R.drawable.ic_arrow_down_narrow_wide else R.drawable.ic_arrow_up_narrow_wide,
                15.dp, if (manual) p.subtle.copy(alpha = 0.45f) else p.accent,
            )
        }
    }
}

@Composable
private fun ViewOptions() {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    val s = Radio.settings
    Box {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).tap { open = true }, contentAlignment = Alignment.Center) {
            Ico(R.drawable.ic_sliders_horizontal, 16.dp, p.muted)
        }
        Menu(open, { open = false }) {
            MenuLabel(t("stationList.visibility", "Visibility"))
            MenuItem(t("stationList.hideLocation", "Hide Location"), checked = s.hideLocation) { Radio.updateSettings { it.copy(hideLocation = !it.hideLocation) } }
            MenuItem(t("stationList.hideLanguage", "Hide Language"), checked = s.hideLanguage) { Radio.updateSettings { it.copy(hideLanguage = !it.hideLanguage) } }
            MenuItem(t("stationList.hideTags", "Hide Tags"), checked = s.hideTags) { Radio.updateSettings { it.copy(hideTags = !it.hideTags) } }
            HorizontalDivider(color = p.border)
            MenuLabel(t("stationList.layout", "Layout"))
            MenuItem(t("stationList.listMode", "List View"), icon = R.drawable.ic_list, checked = !s.stationGrid) {
                open = false; Radio.updateSettings { it.copy(stationGrid = false) }
            }
            MenuItem(t("stationList.gridMode", "Grid View"), icon = R.drawable.ic_layout_grid, checked = s.stationGrid) {
                open = false; Radio.updateSettings { it.copy(stationGrid = true) }
            }
            if (Radio.canReorder() && !s.stationGrid) {
                HorizontalDivider(color = p.border)
                MenuItem(t("mobile.reorder", "Reorder"), icon = R.drawable.ic_grip_vertical) {
                    open = false; Ui.reordering = true
                }
            }
        }
    }
}

@Composable
fun Menu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.border(1.dp, p.border, RoundedCornerShape(12.dp)),
    ) { content() }
}

@Composable
fun MenuItem(text: String, icon: Int? = null, checked: Boolean? = null, color: Color? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    DropdownMenuItem(
        text = { Txt(text, size = 13.sp, weight = if (checked == true) FontWeight.Bold else FontWeight.Medium, color = color ?: if (checked == true) p.accent else p.text) },
        leadingIcon = icon?.let { { Ico(it, 15.dp, color ?: p.muted) } },
        trailingIcon = if (checked == true) ({ Ico(R.drawable.ic_check, 14.dp, p.accent) }) else null,
        onClick = onClick,
        modifier = Modifier.height(40.dp),
    )
}

@Composable
fun MenuLabel(text: String) {
    Txt(text, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), size = 10.sp, weight = FontWeight.Bold, color = LocalPalette.current.subtle, uppercase = true)
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Txt(text, size = 14.sp, color = LocalPalette.current.muted, align = TextAlign.Center, maxLines = 4)
    }
}

@Composable
private fun FirstRun() {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.app_logo), null, Modifier.size(56.dp))
        Spacer(Modifier.height(14.dp))
        Txt(t("setup.languageWelcomeTitle", "Welcome to Radiocove"), size = 18.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Txt(
            t("setup.emptyLibraryHint", "Add a radio or restore a backup to start listening."),
            size = 13.sp, color = p.muted, align = TextAlign.Center, maxLines = 3,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionPill(t("stationList.addRadio", "Add Radio"), p.accent, icon = R.drawable.ic_plus) { Ui.addChoice = true }
            ActionPill(t("settings.importBackup", "Import (Restore)"), p.muted, icon = R.drawable.ic_upload) {
                Ui.settingsTab = 2
                Ui.pickBackupOnOpen = true
                Radio.select(View.Settings)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// List mode

private val RowHeight = 68.dp

@Composable
private fun StationRows(list: List<Station>) {
    val state = rememberLazyListState()
    val density = LocalDensity.current
    var order by remember(list) { mutableStateOf(list) }
    val latestList by androidx.compose.runtime.rememberUpdatedState(list)
    val drag = remember { RowDrag() }
    val currentIndex = order.indexOfFirst { it.id == Radio.current?.id }
    val offscreen by remember(currentIndex) {
        androidx.compose.runtime.derivedStateOf {
            val info = state.layoutInfo
            currentIndex >= 0 && info.visibleItemsInfo.none {
                it.index == currentIndex && it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset
            }
        }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val edge = with(density) { 72.dp.toPx() }

    fun shift() {
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == drag.key } ?: return
        if (item.index != order.indexOfFirst { it.id == drag.key }) return
        val center = drag.start + drag.delta + item.size / 2f
        val target = info.visibleItemsInfo.firstOrNull {
            it.key != drag.key && center > it.offset && center < it.offset + it.size &&
                (if (it.index > item.index) center > it.offset + it.size / 2f else center < it.offset + it.size / 2f)
        } ?: return
        val first = state.firstVisibleItemIndex
        val firstOffset = state.firstVisibleItemScrollOffset
        order = order.toMutableList().apply { add(target.index, removeAt(item.index)) }
        if (item.index == first || target.index == first) state.requestScrollToItem(first, firstOffset)
    }

    LaunchedEffect(drag.key) {
        if (drag.key == null) return@LaunchedEffect
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            val info = state.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.key == drag.key } ?: continue
            val top = drag.start + drag.delta
            val bottom = top + item.size
            val speed = when {
                top < info.viewportStartOffset + edge -> -((info.viewportStartOffset + edge - top) / edge).coerceIn(0f, 1f) * 28f
                bottom > info.viewportEndOffset - edge -> ((bottom - info.viewportEndOffset + edge) / edge).coerceIn(0f, 1f) * 28f
                else -> 0f
            }
            if (speed != 0f) state.scrollBy(speed)
            shift()
        }
    }
    ScrollToCurrentOnLaunch(order.isNotEmpty(), currentIndex) { state.scrollToItem((it - 2).coerceAtLeast(0)) }
    ScrollTopOnPlaceChange(list) { state.scrollToItem(0) }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(state = state, contentPadding = PaddingValues(top = 8.dp, bottom = 72.dp), modifier = Modifier.fillMaxSize()) {
        itemsIndexed(order, key = { _, s -> s.id }) { index, station ->
            val dragging = drag.key == station.id
            Box(
                Modifier
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        if (dragging) {
                            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == station.id }
                            translationY = if (item != null) drag.start + drag.delta - item.offset else 0f
                            shadowElevation = 12f
                        }
                    }
                    .then(if (Ui.reordering && !dragging) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier),
            ) {
                StationRow(
                    station,
                    reorderHandle = if (Ui.reordering) Modifier.pointerInput(station.id) {
                        fun finish() {
                            val key = drag.key ?: return
                            drag.key = null
                            val from = latestList.indexOfFirst { it.id == key }
                            val to = order.indexOfFirst { it.id == key }
                            if (from >= 0 && to >= 0 && from != to) Radio.move(from, to)
                        }
                        detectVerticalDragGestures(
                            onDragStart = {
                                val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == station.id }
                                drag.start = item?.offset?.toFloat() ?: 0f
                                drag.delta = 0f
                                drag.key = station.id
                            },
                            onDragEnd = { finish() },
                            onDragCancel = { finish() },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                drag.delta += amount
                                shift()
                            },
                        )
                    } else null,
                )
            }
        }
    }
    if (!Ui.reordering) Scrollbar(state, Modifier.align(Alignment.TopEnd), PaddingValues(top = 8.dp, bottom = 76.dp))
    androidx.compose.animation.AnimatedVisibility(
        offscreen && !Ui.reordering,
        Modifier.align(Alignment.BottomEnd).padding(16.dp),
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.8f),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = 0.8f),
    ) {
        val p = LocalPalette.current
        Box(
            Modifier.size(44.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(p.accent)
                .semantics { contentDescription = t("mobile.scrollToCurrent", "Go to playing radio") }
                .tap { scope.launch { state.animateScrollToItem((currentIndex - 2).coerceAtLeast(0)) } },
            contentAlignment = Alignment.Center,
        ) {
            Ico(R.drawable.ic_audio_lines, 20.dp, p.primary)
        }
    }
    }
}

private class RowDrag {
    var key by mutableStateOf<Any?>(null)
    var start by mutableFloatStateOf(0f)
    var delta by mutableFloatStateOf(0f)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StationRow(station: Station, reorderHandle: Modifier?) {
    val p = LocalPalette.current
    val active = Radio.current?.id == station.id
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.fillMaxWidth().height(RowHeight)
        .padding(start = 8.dp, end = 10.dp, top = 2.dp, bottom = 2.dp)) {
        Row(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(if (active) p.accent.copy(alpha = 0.10f) else Color.Transparent)
                .border(1.dp, if (active) p.accent.copy(alpha = 0.28f) else Color.Transparent, shape)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(color = p.text),
                    onClick = { if (!Ui.reordering) Radio.play(station) },
                    onLongClick = { if (!Ui.reordering) menu = true },
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(station.favicon, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Txt(station.name, size = 14.sp, weight = FontWeight.SemiBold, lineHeight = 18.sp)
                Spacer(Modifier.height(5.dp))
                Badges(station)
            }
            if (reorderHandle != null) {
                Box(Modifier.size(40.dp).then(reorderHandle), contentAlignment = Alignment.Center) {
                    Ico(R.drawable.ic_grip_vertical, 18.dp, p.muted)
                }
            } else {
                Box(Modifier.size(40.dp).clip(CircleShape).tap { Radio.toggleFavorite(station) }, contentAlignment = Alignment.Center) {
                    Ico(if (station.favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart, 18.dp, if (station.favorite) p.accent else p.subtle)
                }
            }
        }
        if (active) {
            Box(
                Modifier.padding(start = 3.dp, top = 14.dp, bottom = 14.dp).width(3.dp).fillMaxHeight()
                    .clip(CircleShape).background(p.accent),
            )
        }
        StationMenu(station, menu) { menu = false }
    }
}

@Composable
fun StationMenu(station: Station, open: Boolean, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    Menu(open, onDismiss) {
        MenuItem(t("ctx.play", "Play"), R.drawable.ic_play) { onDismiss(); Radio.play(station) }
        MenuItem(
            if (station.favorite) t("ctx.removeFromFav", "Remove from Favorites") else t("ctx.addToFav", "Add to Favorites"),
            if (station.favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart,
        ) { onDismiss(); Radio.toggleFavorite(station) }
        MenuItem(t("ctx.edit", "Edit Custom Radio"), R.drawable.ic_pencil) { onDismiss(); Ui.editor = EditorRequest(station) }
        MenuItem(t("ctx.quickImage", "Quick Image"), R.drawable.ic_image) { onDismiss(); Ui.quickImage = station }
        if (!dev.xacnio.radiocove.BuildConfig.PLAY) {
            MenuItem(t("ctx.quickImageFirst", "Quick Image (Auto)"), R.drawable.ic_sparkles) { onDismiss(); QuickImageAuto.run(station) }
        }
        MenuItem(t("mobile.copyUrl", "Copy stream URL"), R.drawable.ic_copy) {
            onDismiss()
            val clipboard = Radio.context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("url", station.url))
            Toasts.success(t("mobile.copied", "Copied"), station.url)
        }
        HorizontalDivider(color = p.border)
        MenuItem(t("ctx.delete", "Delete Custom Radio"), R.drawable.ic_trash_2, color = p.danger) {
            onDismiss(); Ui.editor = EditorRequest(station, deleting = true)
        }
    }
}

/** Location, first language, tags; what doesn't fit goes into "+N". */
@Composable
fun Badges(station: Station) {
    val p = LocalPalette.current
    val s = Radio.settings
    data class B(val text: String, val kind: GroupKind, val value: String, val max: Dp)
    val badges = buildList {
        if (!s.hideLocation && station.country.isNotBlank()) {
            val place = listOf(station.country, station.state).filter { it.isNotBlank() }.joinToString(", ")
            add(B(place, GroupKind.LOCATION, station.country.trim(), 200.dp))
        }
        if (!s.hideLanguage) station.language.split(',').map { it.trim() }.firstOrNull { it.isNotEmpty() }?.let {
            add(B(it, GroupKind.LANGUAGE, it, 150.dp))
        }
        if (!s.hideTags) station.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            add(B(it, GroupKind.CATEGORY, it, 160.dp))
        }
    }
    if (badges.isEmpty()) return
    // Show as many whole badges as fit and fold the rest into "+N".
    // No 48 dp minimum touch target: it would spill over the row and take its taps.
    val base = androidx.compose.ui.platform.LocalViewConfiguration.current
    val exact = remember(base) {
        object : androidx.compose.ui.platform.ViewConfiguration by base {
            override val minimumTouchTargetSize = androidx.compose.ui.unit.DpSize.Zero
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides exact) {
        BadgeRow(badges.map { BadgeSpec(it.text, it.kind, it.value, it.max) })
    }
}

private data class BadgeSpec(val text: String, val kind: GroupKind, val value: String, val max: Dp)

@Composable
private fun BadgeRow(badges: List<BadgeSpec>) {
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val room = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = badges.mapIndexed { i, b ->
            subcompose("b$i") {
                Badge(b.text, maxWidth = b.max) { Radio.applyFilter(b.kind, b.value.lowercase(), b.value) }
            }.first().measure(loose)
        }
        val reserve = subcompose("probe") { Badge("+${badges.size}", faded = true) }.first().measure(loose).width + gap
        var used = 0
        var shown = 0
        for ((i, pl) in placeables.withIndex()) {
            val last = i == placeables.lastIndex
            val need = pl.width + (if (shown > 0) gap else 0)
            if (used + need + (if (last) 0 else reserve) <= room || (last && used + need <= room)) {
                used += need
                shown++
            } else {
                break
            }
        }
        // Not even one badge fits next to the "+N": let the first one shrink into the space.
        val first = if (shown == 0 && placeables.isNotEmpty()) {
            subcompose("shrunk") {
                val b = badges[0]
                Badge(b.text, maxWidth = b.max) { Radio.applyFilter(b.kind, b.value.lowercase(), b.value) }
            }.first().measure(loose.copy(maxWidth = (room - reserve).coerceAtLeast(0)))
        } else null
        val count = if (first != null) 1 else shown
        val hidden = badges.size - count
        val more = if (hidden > 0) {
            subcompose("more") { MoreBadges(hidden, badges.drop(count).map { Triple(it.text, it.kind, it.value) }) }
                .first().measure(loose)
        } else null
        val visible = if (first != null) listOf(first) else placeables.take(shown)
        val height = (visible + listOfNotNull(more)).maxOfOrNull { it.height } ?: 0
        layout(room, height) {
            var x = 0
            for (pl in visible) {
                pl.placeRelative(x, 0)
                x += pl.width + gap
            }
            more?.placeRelative(x, 0)
        }
    }
}

@Composable
private fun MoreBadges(hidden: Int, rest: List<Triple<String, GroupKind, String>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Badge("+$hidden", faded = true) { open = true }
        Menu(open, { open = false }) {
            MenuLabel("ADDITIONAL TAGS")
            for ((text, kind, value) in rest) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Badge(text, maxWidth = 220.dp) {
                        open = false
                        Radio.applyFilter(kind, value.lowercase(), value)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScrollToCurrentOnLaunch(ready: Boolean, index: Int, scroll: suspend (Int) -> Unit) {
    LaunchedEffect(ready) {
        if (!ready || Ui.launchScrolled) return@LaunchedEffect
        Ui.launchScrolled = true
        if (index >= 0) scroll(index)
    }
}

@Composable
private fun ScrollTopOnPlaceChange(list: List<Station>, scroll: suspend () -> Unit) {
    val place = Radio.view to Radio.filter
    var last by remember { mutableStateOf(place) }
    var pending by remember { mutableStateOf(false) }
    LaunchedEffect(place) {
        if (place != last) {
            last = place
            pending = true
            scroll()
        }
    }
    LaunchedEffect(list) {
        if (pending) {
            pending = false
            scroll()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Grid mode

@Composable
private fun StationGrid(list: List<Station>) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val available = maxOf(maxWidth.value - 32f, 220f)
        val columns = maxOf(((available + 16f) / 182f).toInt(), 2)
        val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        val currentIndex = list.indexOfFirst { it.id == Radio.current?.id }
        ScrollToCurrentOnLaunch(list.isNotEmpty(), currentIndex) { state.scrollToItem(((it / columns) - 1).coerceAtLeast(0) * columns) }
        ScrollTopOnPlaceChange(list) { state.scrollToItem(0) }
        LazyVerticalGrid(
            state = state,
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(list, key = { _, s -> s.id }) { _, station -> GridTile(station) }
        }
        Scrollbar(state, columns, Modifier.align(Alignment.TopEnd), PaddingValues(vertical = 8.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridTile(station: Station) {
    val p = LocalPalette.current
    val active = Radio.current?.id == station.id
    val hasArt = station.favicon.isNotBlank()
    val showLabel = active || !hasArt
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(p.surface)
            .border(if (active) 2.dp else 1.dp, if (active) p.accent else p.border, shape)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = androidx.compose.material3.ripple(color = p.text),
                onClick = { Radio.play(station) },
                onLongClick = { menu = true },
            ),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Artwork(station.favicon, maxWidth, shape = RoundedCornerShape(0.dp), border = false)
        }
        if (showLabel) {
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(0.44f).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(p.primary.copy(alpha = 0f), p.primary.copy(alpha = 0.94f)))),
            )
            Column(
                Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Txt(station.name, size = 15.sp, weight = FontWeight.ExtraBold, align = TextAlign.Center)
                if (!Radio.settings.hideLocation && station.country.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.clip(CircleShape).background(p.text.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Txt(station.country, Modifier.widthIn(max = 120.dp), size = 9.sp, weight = FontWeight.SemiBold, uppercase = true)
                    }
                }
            }
        }
        if (active) {
            Box(Modifier.padding(12.dp).size(10.dp).clip(CircleShape).background(p.accent))
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp).clip(CircleShape)
                .background(p.primary.copy(alpha = 0.55f)).tap { Radio.toggleFavorite(station) },
            contentAlignment = Alignment.Center,
        ) {
            Ico(if (station.favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart, 15.dp, if (station.favorite) p.accent else p.text)
        }
        Box(Modifier.align(Alignment.TopStart).offset(x = 0.dp, y = 30.dp)) {
            StationMenu(station, menu) { menu = false }
        }
    }
}
