package dev.xacnio.radiocove.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.Toasts
import dev.xacnio.radiocove.core.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.radiocove_mobile.DatabaseItem
import uniffi.radiocove_mobile.DatabaseQuery
import uniffi.radiocove_mobile.PlaybackStatus
import uniffi.radiocove_mobile.AddListener
import uniffi.radiocove_mobile.Station

private const val PAGE = 100u

private enum class Pick { Country, State, Language, Tag }

/** The radio-browser.info search: filters, paging, select, preview, add. */
@Composable
fun DatabaseDialog() {
    Overlay(Ui.database, { close() }) {
        if (Ui.database) DatabaseCard()
    }
}

private fun close() {
    Radio.stopPreview()
    Ui.database = false
}

@Composable
private fun DatabaseCard() {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("") }
    var state by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("") }
    var onlyVerified by remember { mutableStateOf(false) }
    var hideBroken by remember { mutableStateOf(true) }
    var results by remember { mutableStateOf<List<Station>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    val selected = remember { mutableStateMapOf<String, Station>() }
    var picking by remember { mutableStateOf<Pick?>(null) }
    var adding by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val added = remember { mutableStateListOf<String>() }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var loadAllJob by remember { mutableStateOf<Job?>(null) }
    var fetched by remember { mutableStateOf(0) }
    val listState = rememberLazyListState()

    fun query(offset: UInt) = DatabaseQuery(name.trim(), country, state, language, tag, offset, PAGE, hideBroken, onlyVerified)

    fun search() {
        searchJob?.cancel()
        loadAllJob?.cancel()
        loadAllJob = null
        loadingMore = false
        searching = true
        val q = query(0u)
        searchJob = scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.databaseSearch(q) } }
            searching = false
            result.onSuccess {
                results = it.distinctBy { s -> s.id }; fetched = it.size; more = it.size.toUInt() >= PAGE
                listState.scrollToItem(0)
            }.onFailure { Toasts.error(t("apiSearch.searchError", "Search error: "), it.message.orEmpty()) }
        }
    }

    /** Fetches the next page; the offset counts what the API returned, duplicates included. */
    suspend fun fetchPage(): Boolean {
        val current = results ?: return false
        val q = query(maxOf(fetched, current.size).toUInt())
        val result = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.databaseSearch(q) } }
        if (results !== current) return false // a new search replaced the list meanwhile
        return result.fold({ page ->
            fetched = maxOf(fetched, current.size) + page.size
            results = (current + page).distinctBy { it.id }
            more = page.size.toUInt() >= PAGE
            more
        }, {
            more = false
            false
        })
    }

    fun loadMore() {
        if (loadingMore || !more || loadAllJob != null) return
        loadingMore = true
        scope.launch {
            fetchPage()
            loadingMore = false
        }
    }

    /** Desktop's "LOAD ALL": keeps fetching pages until the API runs out. */
    fun loadAll() {
        if (loadAllJob != null || !more) return
        loadAllJob = scope.launch {
            loadingMore = true
            try {
                while (fetchPage()) Unit
            } finally {
                loadingMore = false
                loadAllJob = null
            }
        }
    }

    val nearEnd by remember { derivedStateOf {
        val info = listState.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
        info.totalItemsCount > 0 && last >= info.totalItemsCount - 8
    } }
    LaunchedEffect(nearEnd, loadingMore, more) { if (nearEnd && !loadingMore && more) loadMore() }
    // Filters search right away, like the desktop's dropdowns.
    LaunchedEffect(country, state, language, tag, onlyVerified, hideBroken) {
        if (results != null || country.isNotEmpty() || language.isNotEmpty() || tag.isNotEmpty()) search()
    }

    ModalCard(t("apiSearch.title", "Search from Radio Database"), Modifier.fillMaxHeight(), maxWidth = 760.dp, onClose = { close() }) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Field(name, t("apiSearch.searchPlaceholder", "Type radio name..."), onDone = { search() }) { name = it }
                    }
                    Spacer(Modifier.width(8.dp))
                    ActionPill(
                        if (searching) t("apiSearch.searching", "Searching...") else t("apiSearch.searchButton", "Search"),
                        p.accent, icon = R.drawable.ic_search, solid = true, enabled = !searching,
                    ) { search() }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { PickChip(t("apiSearch.country", "Country"), country) { picking = Pick.Country } }
                    if (country.isNotEmpty()) item { PickChip(t("apiSearch.state", "State"), state) { picking = Pick.State } }
                    item { PickChip(t("apiSearch.language", "Language"), language) { picking = Pick.Language } }
                    item { PickChip(t("apiSearch.tag", "Tag"), tag) { picking = Pick.Tag } }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.tap { onlyVerified = !onlyVerified }, verticalAlignment = Alignment.CenterVertically) {
                        CheckBox(onlyVerified) { onlyVerified = it }
                        Spacer(Modifier.width(6.dp))
                        Txt(t("apiSearch.onlyVerified", "Only Verified"), size = 12.sp)
                    }
                    Spacer(Modifier.width(16.dp))
                    Row(Modifier.tap { hideBroken = !hideBroken }, verticalAlignment = Alignment.CenterVertically) {
                        CheckBox(hideBroken) { hideBroken = it }
                        Spacer(Modifier.width(6.dp))
                        Txt(t("apiSearch.hideBroken", "Hide Broken"), size = 12.sp)
                    }
                }
            }
            Divider()
            val list = results
            if (!list.isNullOrEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val all = list.all { it.id in selected }
                    Row(
                        Modifier.weight(1f).tap {
                            if (all) list.forEach { selected.remove(it.id) } else list.forEach { selected[it.id] = it }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CheckBox(all) { on ->
                            if (on) list.forEach { selected[it.id] = it } else list.forEach { selected.remove(it.id) }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Txt(t("apiSearch.selectAll", "Select All"), size = 12.sp, weight = FontWeight.SemiBold)
                            Txt(
                                t("apiSearch.totalFound", "Total {{count}} radios found.", "count" to (if (more) "${list.size}+" else list.size)),
                                size = 10.sp, color = p.subtle,
                            )
                        }
                    }
                    if (more || loadAllJob != null) {
                        if (loadAllJob != null) {
                            Spinner(14.dp)
                            Spacer(Modifier.width(8.dp))
                            ActionPill(t("apiSearch.stop", "Stop"), p.muted) { loadAllJob?.cancel() }
                        } else {
                            ActionPill(t("apiSearch.loadAll", "LOAD ALL"), p.accent, icon = R.drawable.ic_download) { loadAll() }
                        }
                    }
                }
                Divider(alpha = 0.6f)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    list == null && !searching -> Centered(t("apiSearch.startSearching", "Start by searching."))
                    list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(24.dp) }
                    list.isEmpty() -> Centered(t("stationList.notFound", "No radios found"))
                    else -> Box(Modifier.fillMaxSize()) {
                    LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 4.dp)) {
                        items(list, key = { it.id }) { station ->
                            ResultRow(station, station.id in selected) { on ->
                                if (on) selected[station.id] = station else selected.remove(station.id)
                            }
                        }
                        if (more || loadingMore) item {
                            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Spinner(16.dp)
                                Spacer(Modifier.width(8.dp))
                                Txt(t("apiSearch.loadingMore", "Loading more stations..."), size = 12.sp, color = p.muted)
                            }
                        }
                    }
                    Scrollbar(listState, Modifier.align(Alignment.TopEnd), PaddingValues(vertical = 4.dp))
                    }
                }
                if (searching && list != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = p.accent, trackColor = p.active)
                }
            }
            Divider()
            // Footer: selection count and add.
            val progress = adding
            Column(Modifier.background(p.surface).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { if (progress.second > 0) progress.first.toFloat() / progress.second else 0f },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape), color = p.accent, trackColor = p.active,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(t("apiSearch.selected", "{{count}} Selected", "count" to selected.size), Modifier.weight(1f), size = 12.sp, weight = FontWeight.SemiBold, color = if (selected.isEmpty()) p.subtle else p.accent)
                    if (progress != null) {
                        ActionPill(t("apiSearch.cancel", "Cancel"), p.muted) { uniffi.radiocove_mobile.cancelAddDatabaseStations() }
                        Spacer(Modifier.width(8.dp))
                        ActionPill(t("apiSearch.adding", "Adding ({{done}}/{{total}})", "done" to progress.first, "total" to progress.second), p.accent, solid = true, enabled = false) {}
                    } else {
                        ActionPill(t("apiSearch.addToLibrary", "Add to Library"), p.accent, icon = R.drawable.ic_plus, solid = true, enabled = selected.isNotEmpty()) {
                            val picked = selected.values.toList()
                            adding = 0 to picked.size
                            added.clear()
                            var lastName = 0L
                            val listener = object : AddListener {
                                override fun onAdded(done: UInt, total: UInt, name: String) {
                                    scope.launch {
                                        if (adding == null) return@launch
                                        adding = done.toInt() to total.toInt()
                                        // Logos finish in bursts; show a name at most every 140 ms so each is readable.
                                        val now = System.currentTimeMillis()
                                        if (name.isNotBlank() && (now - lastName >= 140 || done == total)) {
                                            lastName = now
                                            added.add(0, name)
                                            if (added.size > 6) added.removeAt(added.lastIndex)
                                        }
                                    }
                                }
                            }
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.addDatabaseStations(picked, listener) } }
                                adding = null
                                result.onSuccess { count ->
                                    Radio.reloadLibrary()
                                    selected.clear()
                                    if (count > 0u) {
                                        Toasts.success(t("app.success", "Success"), t("apiSearch.addedSuccess", "{{count}} radios successfully added to your library.", "count" to count))
                                        close()
                                    }
                                }.onFailure { Toasts.error(t("apiSearch.addedFail", "Radios could not be added."), it.message.orEmpty()) }
                            }
                        }
                    }
                }
            }
        }
    }

    val busy = adding
    Overlay(busy != null, {}, scrim = 0.6f) {
        if (busy != null) AddingCard(busy.first, busy.second, added) { uniffi.radiocove_mobile.cancelAddDatabaseStations() }
    }

    val pick = picking
    Overlay(pick != null, { picking = null }, scrim = 0.4f) {
        if (pick != null) {
            ItemPicker(
                title = when (pick) {
                    Pick.Country -> t("apiSearch.country", "Country")
                    Pick.State -> t("apiSearch.state", "State")
                    Pick.Language -> t("apiSearch.language", "Language")
                    Pick.Tag -> t("apiSearch.tag", "Tag")
                },
                current = when (pick) { Pick.Country -> country; Pick.State -> state; Pick.Language -> language; Pick.Tag -> tag },
                load = {
                    when (pick) {
                        Pick.Country -> uniffi.radiocove_mobile.databaseCountries()
                        Pick.State -> uniffi.radiocove_mobile.databaseStates(country)
                        Pick.Language -> uniffi.radiocove_mobile.databaseLanguages()
                        Pick.Tag -> uniffi.radiocove_mobile.databaseTags()
                    }
                },
                onClose = { picking = null },
            ) { value ->
                picking = null
                when (pick) {
                    Pick.Country -> { if (country != value) state = ""; country = value }
                    Pick.State -> state = value
                    Pick.Language -> language = value
                    Pick.Tag -> tag = value
                }
            }
        }
    }
}

@Composable
private fun Centered(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Txt(text, size = 13.sp, color = LocalPalette.current.muted, align = TextAlign.Center, maxLines = 3)
    }
}

@Composable
private fun PickChip(label: String, value: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val active = value.isNotEmpty()
    Row(
        Modifier.height(30.dp).clip(RoundedCornerShape(8.dp))
            .background(if (active) p.accent.copy(alpha = 0.12f) else p.surface)
            .border(1.dp, if (active) p.accent.copy(alpha = 0.4f) else p.border, RoundedCornerShape(8.dp))
            .tap(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(if (active) value else label, Modifier.widthIn(max = 150.dp), size = 11.sp, weight = FontWeight.SemiBold, color = if (active) p.accent else p.muted)
        Spacer(Modifier.width(4.dp))
        Ico(R.drawable.ic_chevron_down, 12.dp, if (active) p.accent else p.muted)
    }
}

/** A searchable list of countries / states / languages / tags with station counts. */
@Composable
private fun ItemPicker(
    title: String,
    current: String,
    load: () -> List<DatabaseItem>,
    onClose: () -> Unit,
    onPick: (String) -> Unit,
) {
    val p = LocalPalette.current
    var items by remember { mutableStateOf<List<DatabaseItem>?>(null) }
    var filter by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        items = withContext(Dispatchers.IO) { runCatching(load).getOrElse {
            withContext(Dispatchers.Main) { Toasts.error(t("app.error", "Error"), it.message.orEmpty()) }
            emptyList()
        } }
    }
    ModalCard(title, Modifier.heightIn(max = 560.dp), maxWidth = 400.dp, onClose = onClose) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchField(filter, t("common.search", "Search...")) { filter = it }
            val list = items
            if (list == null) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { Spinner(22.dp) }
            } else {
                val shown = list.filter { filter.isBlank() || it.name.contains(filter.trim(), ignoreCase = true) }
                LazyColumn {
                    item {
                        PickerRow("—", null, current.isEmpty()) { onPick("") }
                    }
                    items(shown, key = { it.name }) { item ->
                        PickerRow(item.name, item.count, item.name == current) { onPick(item.name) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(name: String, count: UInt?, active: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
            .background(if (active) p.accent.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
            .tap(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(name.ifBlank { "?" }, Modifier.weight(1f), size = 13.sp, weight = if (active) FontWeight.Bold else FontWeight.Medium, color = if (active) p.accent else p.text)
        if (count != null) Txt(count.toString(), size = 11.sp, color = p.subtle)
    }
}

@Composable
private fun ResultRow(station: Station, checked: Boolean, onCheck: (Boolean) -> Unit) {
    val p = LocalPalette.current
    val previewing = Radio.previewUrl == station.url
    Row(
        Modifier.fillMaxWidth().background(if (checked) p.accent.copy(alpha = 0.06f) else androidx.compose.ui.graphics.Color.Transparent)
            .tap { onCheck(!checked) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CheckBox(checked, onChange = onCheck)
        Spacer(Modifier.width(10.dp))
        Artwork(station.favicon.ifBlank { null }, 40.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(station.name.trim(), Modifier.weight(1f, fill = false), size = 13.sp, weight = FontWeight.SemiBold)
                if (station.verified) {
                    Spacer(Modifier.width(6.dp))
                    Ico(R.drawable.ic_circle_check, 12.dp, p.accent)
                }
            }
            val details = listOfNotNull(
                station.country.ifBlank { null },
                station.language.split(',').firstOrNull()?.trim()?.ifBlank { null },
                station.codec.ifBlank { null }?.let { if (station.bitrate > 0u) "$it ${station.bitrate}k" else it },
            ).joinToString(" · ")
            if (details.isNotEmpty()) Txt(details, size = 10.sp, color = p.subtle)
            val tags = station.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(4).joinToString(", ")
            if (tags.isNotEmpty()) Txt(tags, size = 10.sp, color = p.accent.copy(alpha = 0.8f))
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(if (previewing) p.accent else p.hover)
                .tap { if (previewing) Radio.stopPreview() else Radio.preview(station.url) },
            contentAlignment = Alignment.Center,
        ) {
            if (previewing && (Radio.previewStatus == PlaybackStatus.CONNECTING || Radio.previewStatus == PlaybackStatus.RECONNECTING)) {
                Spinner(14.dp, p.primary)
            } else {
                Ico(if (previewing) R.drawable.ic_square else R.drawable.ic_play, 13.dp, if (previewing) p.primary else p.text)
            }
        }
    }
}

/** Shown while picked radios are added: a ring with the count and the names flowing in. */
@Composable
private fun AddingCard(done: Int, total: Int, names: List<String>, onCancel: () -> Unit) {
    val p = LocalPalette.current
    val target = if (total > 0) done.toFloat() / total else 0f
    val ring by animateFloatAsState(target, tween(350), label = "adding")
    Column(
        Modifier.widthIn(max = 320.dp).fillMaxWidth(0.82f).clip(RoundedCornerShape(16.dp)).background(p.secondary)
            .border(1.dp, p.border, RoundedCornerShape(16.dp)).tap {}.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { 1f }, Modifier.fillMaxSize(), color = p.active, strokeWidth = 8.dp,
            )
            CircularProgressIndicator(
                progress = { ring }, Modifier.fillMaxSize(), color = p.accent, strokeWidth = 8.dp,
                trackColor = Color.Transparent, strokeCap = StrokeCap.Round,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Txt("${(ring * 100).toInt()}%", size = 24.sp, weight = FontWeight.ExtraBold)
                Txt("$done / $total", size = 11.sp, color = p.subtle)
            }
        }
        Spacer(Modifier.height(18.dp))
        Txt(t("apiSearch.adding", "Adding ({{done}}/{{total}})", "done" to done, "total" to total), size = 14.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        // Newest on top; older names drift down and fade out.
        Column(Modifier.fillMaxWidth().height(118.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            names.take(5).forEachIndexed { i, name ->
                key(name, i == 0) {
                    val enter = remember { Animatable(if (i == 0) 0.35f else 1f) }
                    LaunchedEffect(Unit) { enter.animateTo(1f, tween(160)) }
                    Txt(
                        name,
                        Modifier.padding(vertical = 2.dp).graphicsLayer {
                            alpha = enter.value * (1f - i * 0.2f)
                            translationY = (1f - enter.value) * -14.dp.toPx()
                        },
                        size = if (i == 0) 14.sp else 12.sp,
                        weight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (i == 0) p.accent else p.muted,
                        align = TextAlign.Center,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        ActionPill(t("apiSearch.cancel", "Cancel"), p.muted, onClick = onCancel)
    }
}
