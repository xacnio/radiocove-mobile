package dev.xacnio.radiocove.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.View
import dev.xacnio.radiocove.core.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.radiocove_mobile.GroupKind
import uniffi.radiocove_mobile.GroupValue

/** The desktop sidebar: library card, views, filter groups, then songs and settings. */
@Composable
fun Sidebar(width: Dp, bottomAligned: Boolean = false, onPicked: () -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf<GroupKind?>(null) }
    Column(
        Modifier.width(width).fillMaxHeight().background(p.secondary).statusBarsPadding().navigationBarsPadding(),
    ) {
        // Library card.
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp).fillMaxWidth().height(50.dp)
                .clip(RoundedCornerShape(8.dp)).background(p.surface).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.13f))
                    .border(1.dp, p.accent.copy(alpha = 0.19f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(15.dp).clip(RoundedCornerShape(4.dp)).background(p.accent))
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Txt(t("sidebar.myLibrary", "My Library"), size = 12.sp, weight = FontWeight.Black, color = p.accent, uppercase = true)
                Txt("${Radio.library.size} ${t("common.stations", "radios")}", size = 10.sp, color = p.subtle, italic = true)
            }
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, if (bottomAligned) Alignment.Bottom else Alignment.Top),
        ) {
            val inLibrary = Radio.filter == null
            NavRow(R.drawable.ic_radio, t("sidebar.allRadios", "All Radios"), Radio.view == View.Library && inLibrary) {
                Radio.select(View.Library); onPicked()
            }
            NavRow(R.drawable.ic_heart, t("sidebar.favorites", "Favorites"), Radio.view == View.Favorites) {
                Radio.select(View.Favorites); onPicked()
            }
            for ((kind, icon, label) in listOf(
                Triple(GroupKind.CATEGORY, R.drawable.ic_tags, t("sidebar.categories", "Categories")),
                Triple(GroupKind.LOCATION, R.drawable.ic_map_pin, t("sidebar.cities", "Locations")),
                Triple(GroupKind.LANGUAGE, R.drawable.ic_languages, t("sidebar.languages", "Languages")),
            )) {
                GroupRow(icon, label, open == kind) { open = if (open == kind) null else kind }
                AnimatedVisibility(open == kind) { GroupValues(kind, onPicked) }
            }
        }
        }
        Divider()
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NavRow(R.drawable.ic_history, t("sidebar.identified", "Identified Songs"), Radio.view == View.History, semibold = true) {
                Radio.select(View.History); onPicked()
            }
            NavRow(R.drawable.ic_settings, t("sidebar.settings", "Settings"), Radio.view == View.Settings, semibold = true) {
                Radio.select(View.Settings); onPicked()
            }
        }
    }
}

@Composable
private fun NavRow(icon: Int, label: String, active: Boolean, semibold: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp))
            .background(if (active) p.accent.copy(alpha = 0.15f) else Color.Transparent)
            .tap(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, 18.dp, if (active) p.accent else p.text)
        Spacer(Modifier.width(12.dp))
        Txt(
            label, size = 14.sp,
            weight = if (semibold || active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) p.accent else p.text,
        )
    }
}

@Composable
private fun GroupRow(icon: Int, label: String, open: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp))
            .background(if (open) p.hover else Color.Transparent).tap(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, 18.dp, if (open) p.text else p.muted)
        Spacer(Modifier.width(12.dp))
        Txt(label, Modifier.weight(1f), size = 14.sp, weight = FontWeight.Medium, color = if (open) p.text else p.muted)
        Ico(if (open) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down, 14.dp, p.muted)
    }
}

@Composable
private fun GroupValues(kind: GroupKind, onPicked: () -> Unit) {
    val p = LocalPalette.current
    var values by remember { mutableStateOf<List<GroupValue>>(emptyList()) }
    LaunchedEffect(kind, Radio.library) {
        values = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.stationGroups(kind) }.getOrDefault(emptyList()) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        for (value in values) {
            val active = Radio.filter?.let { it.kind == kind && it.value == value.name.lowercase() } == true
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                    .background(if (active) p.accent.copy(alpha = 0.12f) else Color.Transparent)
                    .tap {
                        Radio.applyFilter(kind, value.name.lowercase(), value.name)
                        onPicked()
                    }
                    .padding(start = 32.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(value.name, Modifier.weight(1f), size = 12.sp, color = if (active) p.accent else p.muted, weight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                Txt(value.count.toString(), size = 10.sp, color = p.subtle)
            }
        }
    }
}
