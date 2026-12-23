package dev.xacnio.radiocove.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.layout.onSizeChanged
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.BuildConfig
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.Toasts
import dev.xacnio.radiocove.core.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.radiocove_mobile.BackupInfo
import uniffi.radiocove_mobile.BackupOptions
import uniffi.radiocove_mobile.ProgressListener
import java.io.File
import java.time.LocalDate

private data class SettingsPage(val icon: Int, val title: String, val description: String)

/** A menu of categories, each opening its own page; pages are composed only while open. */
@Composable
fun SettingsScreen(onMenu: (() -> Unit)?) {
    val p = LocalPalette.current
    val pages = listOf(
        SettingsPage(R.drawable.ic_settings, t("settings.tabGeneral", "General"), t("mobile.settingsGeneralDesc", "Language, theme, colors and playback")),
        SettingsPage(R.drawable.ic_zap, t("settings.tabAdvanced", "Advanced"), t("mobile.settingsAdvancedDesc", "Song recognition timing")),
        SettingsPage(R.drawable.ic_save, t("settings.tabReset", "Reset & Backup"), t("mobile.settingsBackupDesc", "Back up, restore or reset your data")),
        SettingsPage(R.drawable.ic_info, t("settings.tabAbout", "About"), t("mobile.settingsAboutDesc", "Version, links, diagnostics and credits")),
    )
    val page = Ui.settingsTab.takeIf { it in pages.indices }
    BackHandler(page != null) { Ui.settingsTab = -1 }
    Column(Modifier.fillMaxSize().background(p.primary)) {
        Row(
            Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.lerp(p.primary, p.secondary, 0.5f))
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val back = page != null
            if (back || onMenu != null) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape).tap { if (back) Ui.settingsTab = -1 else onMenu?.invoke() },
                    contentAlignment = Alignment.Center,
                ) {
                    Ico(if (back) R.drawable.ic_arrow_left else R.drawable.ic_list, 18.dp, p.muted)
                }
                Spacer(Modifier.width(6.dp))
            }
            Ico(page?.let { pages[it].icon } ?: R.drawable.ic_settings, 18.dp, p.accent)
            Spacer(Modifier.width(8.dp))
            Txt(page?.let { pages[it].title } ?: t("settings.title", "Settings"), Modifier.weight(1f), size = 18.sp, weight = FontWeight.Bold)
        }
        Divider()
        androidx.compose.animation.AnimatedContent(
            page,
            transitionSpec = {
                val forward = (targetState ?: -1) > (initialState ?: -1)
                (androidx.compose.animation.slideInHorizontally(tween(220)) { if (forward) it / 4 else -it / 4 } +
                    androidx.compose.animation.fadeIn(tween(220))) togetherWith androidx.compose.animation.fadeOut(tween(120))
            },
            label = "settings",
        ) { shown ->
            // Sub-pages follow the finger to the right and go back past a third of the width.
            val dragX = remember { androidx.compose.animation.core.Animatable(0f) }
            val swipeScope = rememberCoroutineScope()
            var width by remember { mutableFloatStateOf(1f) }
            val dragState = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
                swipeScope.launch { dragX.snapTo((dragX.value + delta).coerceAtLeast(0f)) }
            }
            Column(
                Modifier.fillMaxSize()
                    .onSizeChanged { width = it.width.toFloat() }
                    .then(
                        if (shown == null) Modifier else Modifier
                            .draggable(
                                state = dragState,
                                orientation = androidx.compose.foundation.gestures.Orientation.Horizontal,
                                onDragStopped = { velocity ->
                                    val target = if (dragX.value > width / 3f || velocity > 1500f) width else 0f
                                    dragX.animateTo(target, tween(160))
                                    if (target > 0f) {
                                        Ui.settingsTab = -1
                                        dragX.snapTo(0f)
                                    }
                                },
                            )
                            .graphicsLayer { translationX = dragX.value }
                    )
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (shown) {
                    null -> SettingsMenu(pages)
                    0 -> GeneralTab()
                    1 -> AdvancedTab()
                    2 -> BackupTab()
                    else -> AboutTab()
                }
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun SettingsMenu(pages: List<SettingsPage>) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.secondary)
            .border(1.dp, p.border, RoundedCornerShape(12.dp)),
    ) {
        pages.forEachIndexed { index, page ->
            if (index > 0) Divider(Modifier.padding(start = 64.dp))
            Row(
                Modifier.fillMaxWidth().tap { Ui.settingsTab = index }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(p.accent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) { Ico(page.icon, 16.dp, p.accent) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Txt(page.title, size = 14.sp, weight = FontWeight.SemiBold)
                    Txt(page.description, size = 11.sp, color = p.subtle, maxLines = 2)
                }
                Spacer(Modifier.width(8.dp))
                Ico(R.drawable.ic_chevron_right, 16.dp, p.subtle)
            }
        }
    }
}

@Composable
private fun Section(title: String, description: String? = null, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.secondary)
            .border(1.dp, p.border, RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Txt(title, size = 15.sp, weight = FontWeight.Bold)
            if (description != null) Txt(description, size = 12.sp, color = p.subtle, maxLines = 3)
        }
        content()
    }
}

@Composable
private fun SwitchRow(title: String, description: String?, on: Boolean, warning: String? = null, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().tap { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt(title, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 2)
            if (description != null) Txt(description, size = 11.sp, color = p.subtle, maxLines = 4)
            if (warning != null) Txt(warning, size = 10.sp, color = Amber, maxLines = 3)
        }
        Spacer(Modifier.width(12.dp))
        Toggle(on, onChange)
    }
}

// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneralTab() {
    val p = LocalPalette.current
    val s = Radio.settings
    Section(t("settings.language", "Language"), t("settings.languageDesc", "Choose your preferred language for the interface")) {
        val languages = remember { uniffi.radiocove_mobile.languages() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OptionTile(t("settings.themeSystemShort", "System"), s.language == null) { Radio.updateSettings { it.copy(language = null) } }
            for (language in languages) {
                OptionTile(language.name, s.language == language.code) { Radio.updateSettings { it.copy(language = language.code) } }
            }
        }
    }
    Section(t("settings.theme", "Theme"), t("settings.themeDesc", "Choose the application's color theme")) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, icon, label) in listOf(
                Triple("system", R.drawable.ic_monitor, t("settings.themeSystemShort", "System")),
                Triple("dark", R.drawable.ic_moon, t("settings.themeDarkShort", "Dark")),
                Triple("light", R.drawable.ic_sun, t("settings.themeLightShort", "Light")),
            )) {
                val active = s.theme == key
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (active) p.accent.copy(alpha = 0.12f) else p.surface)
                        .border(1.dp, if (active) p.accent else p.border, RoundedCornerShape(10.dp))
                        .tap { Radio.updateSettings { it.copy(theme = key) } }.padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Ico(icon, 20.dp, if (active) p.accent else p.muted)
                    Txt(label, size = 12.sp, weight = FontWeight.SemiBold, color = if (active) p.accent else p.text)
                }
            }
        }
    }
    Section(t("settings.accentColor", "Accent Color"), t("settings.accentColorDesc", "Customize the highlight color used throughout the app")) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((preset, swatch) in accentPresets) {
                val active = s.accentColor == preset.first
                Box(
                    Modifier.size(34.dp).clip(CircleShape)
                        .border(2.dp, if (active) p.text else Color.Transparent, CircleShape).padding(4.dp)
                        .clip(CircleShape).background(swatch)
                        .tap { Radio.updateSettings { it.copy(accentColor = preset.first) } },
                    contentAlignment = Alignment.Center,
                ) { if (active) Ico(R.drawable.ic_check, 14.dp, Color.White) }
            }
        }
        SwitchRow(t("settings.mixAccent", "Accent Mixing (Tint)"), t("settings.mixAccentDesc", "Subtly mix the chosen accent color into backgrounds"), s.mixAccent) { on ->
            Radio.updateSettings { it.copy(mixAccent = on) }
        }
    }
    Section(t("mobile.playback", "Playback")) {
        SwitchRow(
            t("settings.skipAds", "Skip HLS Ads"), t("settings.skipAdsDesc", "Automatically skip ad segments in HLS streams"), s.skipAds,
            warning = t("settings.skipAdsWarning", "Note: May not work for every radio station."),
        ) { on -> Radio.updateSettings { it.copy(skipAds = on) } }
        SwitchRow(t("mobile.duck", "Lower volume for other sounds"), t("mobile.duckDesc", "Instead of pausing when another app plays a short sound"), s.duckOnInterruption) { on ->
            Radio.updateSettings { it.copy(duckOnInterruption = on) }
        }
        SwitchRow(t("mobile.keepPlaying", "Keep playing after closing"), t("mobile.keepPlayingDesc", "Keep the radio on when the app is swiped away from recent apps"), s.keepPlayingOnClose) { on ->
            Radio.updateSettings { it.copy(keepPlayingOnClose = on) }
        }
        Row(Modifier.fillMaxWidth().tap { Ui.equalizer = true }, verticalAlignment = Alignment.CenterVertically) {
            Ico(R.drawable.ic_audio_lines, 16.dp, p.accent)
            Spacer(Modifier.width(10.dp))
            Txt(t("equalizer.title", "Equalizer"), Modifier.weight(1f), size = 13.sp, weight = FontWeight.SemiBold)
            Txt(if (s.eqEnabled) "ON" else "OFF", size = 11.sp, weight = FontWeight.Bold, color = if (s.eqEnabled) p.accent else p.subtle)
            Spacer(Modifier.width(6.dp))
            Ico(R.drawable.ic_chevron_right, 14.dp, p.muted)
        }
    }
}

@Composable
private fun OptionTile(label: String, active: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (active) p.accent.copy(alpha = 0.12f) else p.surface)
            .border(1.dp, if (active) p.accent else p.border, RoundedCornerShape(8.dp))
            .tap(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
    ) { Txt(label, size = 12.sp, weight = FontWeight.SemiBold, color = if (active) p.accent else p.text) }
}

// ---------------------------------------------------------------------------------------------

@Composable
private fun AdvancedTab() {
    val s = Radio.settings
    Section(t("settings.autoIdentifyAdv", "Auto Identification (Advanced)"), t("settings.fineTuneShazam", "Fine-tune song recognition behavior")) {
        SwitchRow(t("settings.autoIdentify", "Auto Identify"), t("settings.autoIdentifyDesc", "Automatically identifies playing songs."), s.autoIdentify) { on ->
            Radio.updateSettings { it.copy(autoIdentify = on) }
        }
        CooldownSlider(
            t("settings.successCooldown", "Success Cooldown Time"), t("settings.successCooldownDesc", ""),
            s.autoIdentifyCooldownSuccess.toInt(), 10..120,
        ) { v -> Radio.updateSettings { it.copy(autoIdentifyCooldownSuccess = v.toUInt()) } }
        CooldownSlider(
            t("settings.failCooldown", "Fail Cooldown Time"), t("settings.failCooldownDesc", ""),
            s.autoIdentifyCooldownFail.toInt(), 5..60,
        ) { v -> Radio.updateSettings { it.copy(autoIdentifyCooldownFail = v.toUInt()) } }
    }
}

@Composable
private fun CooldownSlider(title: String, description: String, value: Int, range: IntRange, onDone: (Int) -> Unit) {
    val p = LocalPalette.current
    var current by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val v = current.toInt()
    val span = range.last - range.first
    val label = when {
        v <= range.first + span / 4 -> t("settings.frequent", "Frequent")
        v <= range.first + span / 2 -> t("settings.balanced", "Balanced")
        v <= range.first + span * 3 / 4 -> t("settings.fast", "Fast")
        else -> t("settings.rare", "Rarely")
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(title, Modifier.weight(1f), size = 13.sp, weight = FontWeight.SemiBold)
            Txt("${v}s · $label", size = 12.sp, weight = FontWeight.Bold, color = p.accent)
        }
        if (description.isNotBlank()) Txt(description, size = 11.sp, color = p.subtle, maxLines = 3)
        Slider(
            value = current,
            onValueChange = { current = it },
            onValueChangeFinished = { onDone(current.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.active),
        )
    }
}

// ---------------------------------------------------------------------------------------------

private class Progress(val onUpdate: (Int, Int) -> Unit) : ProgressListener {
    override fun onProgress(done: UInt, total: UInt) = onUpdate(done.toInt(), total.toInt())
}

@Composable
private fun BackupTab() {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportOptions by remember { mutableStateOf(BackupOptions(radios = true, songs = true, images = true)) }
    var importInfo by remember { mutableStateOf<BackupInfo?>(null) }
    var importFile by remember { mutableStateOf<File?>(null) }
    var importOptions by remember { mutableStateOf(BackupOptions(radios = true, songs = true, images = true)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var confirmReset by remember { mutableStateOf(false) }
    val cache = File(context.cacheDir, "exports").apply { mkdirs() }

    fun listener() = Progress { done, total ->
        scope.launch { progress = if (total > 0) done.toFloat() / total else 0f }
    }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = t("settings.prepareExport", "Prepare Export"); progress = 0f
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(cache, "backup.zip")
                    uniffi.radiocove_mobile.backupExport(file.path, exportOptions, listener())
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
                    file.delete()
                }
            }
            busy = null
            result.onSuccess { Toasts.success(t("settings.exportSuccessTitle", "Export Completed"), t("settings.exportSuccessMsg", "Backup file saved successfully.")) }
                .onFailure { Toasts.error(t("settings.exportErrorTitle", "Backup Error"), it.message.orEmpty()) }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(cache, "restore.zip")
                    context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
                    file to uniffi.radiocove_mobile.backupAnalyze(file.path)
                }
            }
            result.onSuccess { (file, info) ->
                importFile = file; importInfo = info
                importOptions = BackupOptions(info.radioCount > 0u, info.songCount > 0u, info.hasImages)
            }.onFailure {
                Toasts.error(t("settings.analysisErrorTitle", "Analysis Error"), t("settings.analysisErrorMsg", "Error analyzing backup file: ") + it.message)
            }
        }
    }
    LaunchedEffect(Unit) {
        if (Ui.pickBackupOnOpen) {
            Ui.pickBackupOnOpen = false
            picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
        }
    }

    Section(t("settings.backupRestore", "Backup and Restore"), t("settings.manageData", "Manage your application data and security")) {
        Txt(t("settings.exportBackup", "Export (Backup)"), size = 13.sp, weight = FontWeight.Bold)
        Txt(t("settings.exportDesc", ""), size = 11.sp, color = p.subtle, maxLines = 4)
        CheckRow(t("settings.includeRadios", "Include Custom Radios"), exportOptions.radios) { exportOptions = exportOptions.copy(radios = it) }
        CheckRow(t("settings.includeSongs", "Include Song History"), exportOptions.songs) { exportOptions = exportOptions.copy(songs = it) }
        CheckRow(t("settings.includeImages", "Include Station Images"), exportOptions.images) { exportOptions = exportOptions.copy(images = it) }
        ActionPill(t("settings.saveBackup", "Save Backup File"), p.accent, icon = R.drawable.ic_download, enabled = busy == null) {
            if (!exportOptions.radios && !exportOptions.songs && !exportOptions.images) {
                Toasts.error(t("app.error", "Error"), t("settings.selectOneItem", "Please select at least one item to proceed."))
            } else {
                saver.launch("radiocove_backup_${LocalDate.now()}.zip")
            }
        }
        Divider()
        Txt(t("settings.importBackup", "Import (Restore)"), size = 13.sp, weight = FontWeight.Bold)
        Txt(t("settings.importDesc", ""), size = 11.sp, color = p.subtle, maxLines = 4)
        val info = importInfo
        if (info == null) {
            ActionPill(t("settings.selectFile", "Select File"), p.accent, icon = R.drawable.ic_upload, enabled = busy == null) {
                picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }
        } else {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(p.surface).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Txt(t("settings.backupAnalysis", "Backup File Analysis"), size = 12.sp, weight = FontWeight.Bold, color = p.accent)
                CheckRow("${t("settings.includeRadios", "Include Custom Radios")} (${info.radioCount})", importOptions.radios, info.radioCount > 0u) {
                    importOptions = importOptions.copy(radios = it)
                }
                CheckRow("${t("settings.includeSongs", "Include Song History")} (${info.songCount})", importOptions.songs, info.songCount > 0u) {
                    importOptions = importOptions.copy(songs = it)
                }
                CheckRow(t("settings.includeImages", "Include Station Images"), importOptions.images, info.hasImages) {
                    importOptions = importOptions.copy(images = it)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionPill(t("common.cancel", "Cancel"), p.muted) { importInfo = null; importFile?.delete(); importFile = null }
                    ActionPill(t("settings.startRestore", "Start Restore"), p.accent, solid = true, enabled = busy == null) {
                        val file = importFile ?: return@ActionPill
                        if (!importOptions.radios && !importOptions.songs && !importOptions.images) {
                            Toasts.error(t("app.error", "Error"), t("settings.selectOneItem", "Please select at least one item to proceed."))
                            return@ActionPill
                        }
                        busy = t("settings.processFinalizing", "Finalizing Process"); progress = 0f
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { uniffi.radiocove_mobile.backupRestore(file.path, importOptions, listener()) }
                            }
                            busy = null
                            file.delete(); importFile = null; importInfo = null
                            result.onSuccess {
                                Radio.reloadLibrary()
                                HistoryState.changed()
                                Toasts.success(t("settings.importSuccessTitle", "Import Completed"), t("settings.importSuccessMsg", "Backup file restored successfully."))
                            }.onFailure { Toasts.error(t("settings.importErrorTitle", "Restore Error"), it.message.orEmpty()) }
                        }
                    }
                }
            }
        }
        busy?.let { label ->
            Txt(label, size = 11.sp, color = p.muted)
            LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = p.accent, trackColor = p.active,
            )
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.danger.copy(alpha = 0.06f))
            .border(1.dp, p.danger.copy(alpha = 0.35f), RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Txt(t("settings.dangerZone", "DANGER ZONE"), size = 11.sp, weight = FontWeight.Black, color = p.danger, letterSpacing = 1.sp)
        Txt(t("settings.factoryReset", "Factory Reset"), size = 14.sp, weight = FontWeight.Bold)
        Txt(t("settings.resetSetupWarning2", ""), size = 11.sp, color = p.subtle, maxLines = 5)
        ActionPill(t("settings.factoryReset", "Factory Reset"), p.danger, icon = R.drawable.ic_trash_2) { confirmReset = true }
    }
    Overlay(confirmReset, { confirmReset = false }, scrim = 0.6f) {
        ConfirmCard(
            t("app.resetSetupTitle", "Reset Setup"), t("app.resetSetupMsg", "Are you sure you want to reset the app setup?"),
            t("settings.factoryReset", "Factory Reset"), onCancel = { confirmReset = false },
        ) {
            confirmReset = false
            Radio.factoryReset()
            HistoryState.changed()
            Ui.settingsTab = -1
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().tap(enabled) { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        CheckBox(checked && enabled, enabled = enabled, onChange = onChange)
        Spacer(Modifier.width(10.dp))
        Txt(label, size = 12.sp, color = if (enabled) p.text else p.subtle, maxLines = 2)
    }
}

// ---------------------------------------------------------------------------------------------

@Composable
private fun AboutTab() {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(Modifier.height(8.dp))
        Image(painterResource(R.drawable.app_logo), null, Modifier.size(84.dp))
        Txt("Radiocove", size = 22.sp, weight = FontWeight.ExtraBold)
        Txt(t("mobile.version", "Version {{version}}", "version" to BuildConfig.VERSION_NAME), size = 12.sp, color = p.subtle)
        Txt(t("mobile.builtWithPassion", "Built with passion"), size = 11.sp, color = p.subtle, align = TextAlign.Center)
    }
    if (!BuildConfig.PLAY) Section(t("settings.checkForUpdates", "Check for Updates")) {
        SwitchRow(
            t("settings.autoUpdate", "Automatic Update"),
            t("settings.autoUpdateDesc", "Check for new updates in the background"),
            Radio.settings.autoUpdate,
        ) { on -> Radio.updateSettings { it.copy(autoUpdate = on) } }
        val status = dev.xacnio.radiocove.core.Updater.status
        val release = dev.xacnio.radiocove.core.Updater.available
        when {
            release != null -> {
                Txt(t("settings.updateFound", "New version found: {{version}}", "version" to release.version), size = 13.sp, weight = FontWeight.SemiBold, color = p.accent)
                Notes(release.notes)
                UpdateButton(Modifier.fillMaxWidth())
            }
            else -> ActionPill(
                when (status) {
                    dev.xacnio.radiocove.core.UpdateStatus.Checking -> t("settings.checkingUpdates", "Checking...")
                    dev.xacnio.radiocove.core.UpdateStatus.Latest -> t("settings.updateLatest", "App is Up to Date")
                    else -> t("settings.checkForUpdates", "Check for Updates")
                },
                p.accent, Modifier.fillMaxWidth(), icon = R.drawable.ic_refresh_cw,
                enabled = status != dev.xacnio.radiocove.core.UpdateStatus.Checking,
            ) { dev.xacnio.radiocove.core.Updater.check() }
        }
    }
    Section(t("mobile.developer", "Developer")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Txt("AÇ", size = 17.sp, weight = FontWeight.ExtraBold, color = p.accent)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Txt("Alperen Çetin", size = 15.sp, weight = FontWeight.Bold)
                Txt("@xacnio", size = 12.sp, color = p.subtle)
            }
        }
        LinkRow(R.drawable.ic_github, "GitHub", "https://github.com/xacnio")
        LinkRow(R.drawable.ic_coffee, t("mobile.buyMeCoffee", "Buy me a coffee"), "https://buymeacoffee.com/xacnio")
    }
    Section(t("settings.about", "About")) {
        LinkRow(R.drawable.ic_github, t("mobile.sourceCode", "Source Code"), "https://github.com/${dev.xacnio.radiocove.core.Updater.REPOSITORY}")
        LinkRow(R.drawable.ic_globe, t("settings.website", "Website"), "https://xacnio.github.io/radiocove/")
        LinkRow(R.drawable.ic_file_text, t("mobile.license", "License") + " · GPL-3.0", "https://www.gnu.org/licenses/gpl-3.0.html")
    }
    Section(t("mobile.diagnostics", "Diagnostics"), t("mobile.diagnosticsDesc", "")) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var sharing by remember { mutableStateOf(false) }
        ActionPill(t("mobile.shareDiagnostics", "Share diagnostics log"), p.accent, icon = R.drawable.ic_file_text, enabled = !sharing) {
            sharing = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { dev.xacnio.radiocove.core.Diagnostics.share(context) } }
                    .onFailure { Toasts.error(t("app.error", "Error"), it.message.orEmpty()) }
                sharing = false
            }
        }
    }
    Section(t("settings.credits", "Credits & Open Source")) {
        for ((name, key, url) in listOf(
            Triple("SongRec", "mobile.creditSongrec", "https://github.com/marin-m/SongRec"),
            Triple("radio-browser.info", "mobile.creditRadioBrowser", "https://www.radio-browser.info"),
            Triple("Symphonia", "mobile.creditSymphonia", "https://github.com/pdeljanov/Symphonia"),
            Triple("UniFFI", "mobile.creditUniffi", "https://github.com/mozilla/uniffi-rs"),
            Triple("Lucide", "", "https://lucide.dev"),
        )) {
            Column(Modifier.fillMaxWidth().tap { openUrl(url) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(name, Modifier.weight(1f), size = 13.sp, weight = FontWeight.SemiBold)
                    Ico(R.drawable.ic_external_link, 12.dp, p.subtle)
                }
                if (key.isNotEmpty()) Txt(t(key, ""), size = 11.sp, color = p.subtle, maxLines = 3)
            }
        }
    }
}

@Composable
private fun LinkRow(icon: Int, label: String, url: String) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().tap { openUrl(url) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Ico(icon, 16.dp, p.accent)
        Spacer(Modifier.width(10.dp))
        Txt(label, Modifier.weight(1f), size = 13.sp, weight = FontWeight.SemiBold)
        Ico(R.drawable.ic_external_link, 12.dp, p.subtle)
    }
}
