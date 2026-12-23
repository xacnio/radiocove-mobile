package dev.xacnio.radiocove.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.IdentifyCard
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.Toasts
import dev.xacnio.radiocove.core.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.radiocove_mobile.Song
import uniffi.radiocove_mobile.SongQuery
import java.time.Duration
import java.time.OffsetDateTime

/** Bumped whenever the history changes (identify, delete, restore) so the screen reloads. */
object HistoryState {
    var revision by mutableStateOf(0)
    fun changed() { revision++ }
}

@Composable
fun HistoryScreen(onMenu: (() -> Unit)?) {
    val p = LocalPalette.current
    var search by remember { mutableStateOf("") }
    var days by remember { mutableStateOf(0u) }
    var station by remember { mutableStateOf<String?>(null) }
    var source by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf("newest") }
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var total by remember { mutableStateOf(0) }
    var stations by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val revision = HistoryState.revision + (Radio.shazam?.hashCode() ?: 0) + (Radio.itunes?.hashCode() ?: 0)

    LaunchedEffect(search, days, station, source, sort, revision) {
        val query = SongQuery(search, days, station, source, sort)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                Triple(
                    uniffi.radiocove_mobile.filterSongs(query),
                    uniffi.radiocove_mobile.songs().size,
                    uniffi.radiocove_mobile.songStations(),
                )
            }
        }
        result.onSuccess { (list, count, names) ->
            songs = list; total = count; stations = names
        }.onFailure { songs = emptyList() }
    }

    Column(Modifier.fillMaxSize().background(p.primary)) {
        Column(
            Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.lerp(p.primary, p.secondary, 0.5f))
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onMenu != null) {
                    Box(Modifier.size(32.dp).clip(CircleShape).tap(onClick = onMenu), contentAlignment = Alignment.Center) {
                        Ico(R.drawable.ic_list, 18.dp, p.muted)
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Ico(R.drawable.ic_history, 18.dp, p.accent)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Txt(t("identified_songs.title", "Identified Songs"), size = 18.sp, weight = FontWeight.Bold)
                    Txt("${songs?.size ?: 0} / $total", Modifier.padding(start = 2.dp), size = 10.sp, color = p.subtle)
                }
                if (total > 0) {
                    ActionPill(t("identified_songs.clearHistory", "Clear History"), p.danger, icon = R.drawable.ic_trash_2) { confirmClear = true }
                }
            }
            if (total > 0) {
                SearchField(search, t("identified_songs.searchPlaceholder", "Search song or artist...")) { search = it }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        val options = listOf(
                            0u to t("identified_songs.allTime", "All Time"), 1u to t("identified_songs.today", "Today"),
                            7u to t("identified_songs.thisWeek", "This Week"), 30u to t("identified_songs.thisMonth", "This Month"),
                        )
                        FilterChip(options.first { it.first == days }.second, days != 0u, options.map { it.second }) { days = options[it].first }
                    }
                    item {
                        val names = listOf(t("identified_songs.allRadios", "All Radios")) + stations
                        FilterChip(station ?: names[0], station != null, names) { station = if (it == 0) null else stations[it - 1] }
                    }
                    item {
                        val names = listOf(t("identified_songs.allSources", "All Sources"), "Shazam", t("identified_songs.autoITunes", "Auto (iTunes)"))
                        val values = listOf(null, "Shazam", "iTunes")
                        FilterChip(names[values.indexOf(source)], source != null, names) { source = values[it] }
                    }
                    item {
                        val keys = listOf("newest", "oldest", "title", "artist")
                        val names = listOf(
                            t("identified_songs.newest", "Newest"), t("identified_songs.oldest", "Oldest"),
                            t("identified_songs.titleAZ", "Title (A-Z)"), t("identified_songs.artistAZ", "Artist (A-Z)"),
                        )
                        FilterChip(names[keys.indexOf(sort)], false, names, R.drawable.ic_arrow_down_narrow_wide) { sort = keys[it] }
                    }
                }
            }
        }
        Divider()
        val list = songs
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }
            total == 0 -> EmptyHistory(
                R.drawable.ic_music, t("identified_songs.noSongsFound", "No songs found yet"),
                t("identified_songs.noSongsFoundDesc", "The songs you identify will be listed here."),
            )
            list.isEmpty() -> EmptyHistory(
                R.drawable.ic_search, t("identified_songs.noResults", "No results found"),
                t("identified_songs.noResultsDesc", "You can try a different filter."),
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { "${it.foundAt}|${it.title}|${it.artist}" }) { song ->
                    SongRow(song) {
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.deleteSong(song) } }
                            HistoryState.changed()
                        }
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding()) }
            }
        }
    }

    Overlay(confirmClear, { confirmClear = false }, scrim = 0.6f) {
        ConfirmCard(
            t("identified_songs.clearHistoryConfirmTitle", "Clear History"),
            t("identified_songs.clearHistoryConfirmDesc", "Are you sure you want to delete all song history?"),
            t("identified_songs.yesClear", "Yes, Clear"),
            onCancel = { confirmClear = false },
        ) {
            confirmClear = false
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.clearSongs() } }
                HistoryState.changed()
            }
        }
    }
}

/** A dropdown chip: shows the current choice, picks one of [options] by index. */
@Composable
fun FilterChip(label: String, active: Boolean, options: List<String>, icon: Int = R.drawable.ic_chevron_down, onPick: (Int) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.height(30.dp).clip(RoundedCornerShape(8.dp))
                .background(if (active) p.accent.copy(alpha = 0.12f) else p.surface)
                .border(1.dp, if (active) p.accent.copy(alpha = 0.4f) else p.border, RoundedCornerShape(8.dp))
                .tap { open = true }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(label, Modifier.widthIn(max = 160.dp), size = 11.sp, weight = FontWeight.SemiBold, color = if (active) p.accent else p.muted)
            Spacer(Modifier.width(4.dp))
            Ico(icon, 12.dp, if (active) p.accent else p.muted)
        }
        Menu(open, { open = false }) {
            options.forEachIndexed { index, text ->
                MenuItem(text, checked = text == label) { open = false; onPick(index) }
            }
        }
    }
}

@Composable
private fun EmptyHistory(icon: Int, title: String, description: String) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(p.surface), contentAlignment = Alignment.Center) {
            Ico(icon, 28.dp, p.subtle)
        }
        Spacer(Modifier.height(14.dp))
        Txt(title, size = 15.sp, weight = FontWeight.Bold, align = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Txt(description, size = 12.sp, color = p.subtle, align = TextAlign.Center, maxLines = 3)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(song: Song, onDelete: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box {
        Row(
            Modifier.fillMaxWidth().clip(shape).background(p.secondary).border(1.dp, p.border.copy(alpha = 0.6f), shape)
                .combinedClickable(
                    interactionSource = rememberNoRipple(), indication = null,
                    onClick = { Radio.identifyCard = IdentifyCard.Found(song.takeIf { it.source == "Shazam" }, song.takeIf { it.source != "Shazam" }) },
                    onLongClick = { menu = true },
                )
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (song.cover.isNotBlank()) Artwork(song.cover, 52.dp)
            else Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(p.accent.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                Ico(R.drawable.ic_music, 22.dp, p.accent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt(song.title.ifBlank { t("identify.unknownSong", "Unknown Song") }, size = 14.sp, weight = FontWeight.Bold)
                Txt(song.artist.ifBlank { t("identify.unknownArtist", "Unknown Artist") }, size = 12.sp, weight = FontWeight.SemiBold, color = p.accent)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (song.stationName.isNotBlank()) {
                        Ico(R.drawable.ic_radio, 10.dp, p.subtle)
                        Spacer(Modifier.width(4.dp))
                        Txt(song.stationName, Modifier.weight(1f, fill = false), size = 10.sp, color = p.subtle)
                        Txt("  •  ", size = 10.sp, color = p.subtle)
                    }
                    Txt(relativeTime(song.foundAt), size = 10.sp, color = p.subtle)
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Badge(if (song.source == "Shazam") "Shazam" else "iTunes", faded = song.source != "Shazam")
                Box(Modifier.size(28.dp).clip(CircleShape).tap { menu = true }, contentAlignment = Alignment.Center) {
                    Ico(R.drawable.ic_ellipsis, 16.dp, p.muted)
                }
            }
        }
        Box(Modifier.align(Alignment.TopEnd)) {
            Menu(menu, { menu = false }) {
                val sources = song.sources.ifEmpty {
                    if (song.link.isNotBlank()) listOf(uniffi.radiocove_mobile.SongSource(song.source, song.link)) else emptyList()
                }
                for (s in sources) {
                    MenuItem(t("identified_songs.listenOn", "Listen on {{source}}", "source" to s.name), icon = R.drawable.ic_external_link) {
                        menu = false; openUrl(s.link)
                    }
                }
                if (song.link.isNotBlank()) {
                    MenuItem(t("identify.copyLink", "Copy Link"), icon = R.drawable.ic_copy) {
                        menu = false; copyText(context, song.link)
                    }
                }
                MenuItem(t("mobile.share", "Share"), icon = R.drawable.ic_upload) {
                    menu = false
                    shareText(context, listOf("${song.artist} - ${song.title}", song.link).filter { it.isNotBlank() }.joinToString("\n"))
                }
                HorizontalDivider(color = p.border)
                MenuItem(t("identified_songs.removeFromList", "Remove from List"), icon = R.drawable.ic_trash_2, color = p.danger) {
                    menu = false; onDelete()
                }
            }
        }
    }
}

fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Radiocove", text))
    if (android.os.Build.VERSION.SDK_INT < 33) Toasts.success(t("mobile.copied", "Copied"))
}

fun shareText(context: Context, text: String) {
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_TEXT, text)
    }
    context.startActivity(android.content.Intent.createChooser(intent, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** "5 minutes ago" etc., like the desktop's history list. */
fun relativeTime(timestamp: String): String {
    val date = runCatching { OffsetDateTime.parse(timestamp) }.getOrNull() ?: return ""
    val seconds = Duration.between(date, OffsetDateTime.now()).seconds.coerceAtLeast(0)
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24
    return when {
        minutes < 1 -> t("identified_songs.justNow", "just now")
        hours < 1 -> t("identified_songs.minutesAgo", "{{count}} minutes ago", "count" to minutes)
        days < 1 -> t("identified_songs.hoursAgo", "{{count}} hours ago", "count" to hours)
        days < 30 -> t("identified_songs.daysAgo", "{{count}} days ago", "count" to days)
        days < 365 -> t("identified_songs.monthsAgo", "{{count}} months ago", "count" to days / 30)
        else -> t("identified_songs.yearsAgo", "{{count}} years ago", "count" to days / 365)
    }
}

/** A small confirm dialog with a red action (delete / clear / reset). */
@Composable
fun ConfirmCard(title: String, message: String, confirm: String, danger: Boolean = true, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.widthIn(max = 400.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.secondary)
            .border(1.dp, p.border, RoundedCornerShape(12.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(R.drawable.ic_circle_alert, 20.dp, if (danger) p.danger else p.accent)
            Spacer(Modifier.width(10.dp))
            Txt(title, size = 15.sp, weight = FontWeight.Bold, maxLines = 2)
        }
        Txt(message, size = 13.sp, color = p.muted, lineHeight = 20.sp, maxLines = 8)
        FlowRow2 {
            ActionPill(t("common.cancel", "Cancel"), p.muted, onClick = onCancel)
            ActionPill(confirm, if (danger) p.danger else p.accent, solid = true, onClick = onConfirm)
        }
    }
}
