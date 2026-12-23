package dev.xacnio.radiocove.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.BuildConfig
import dev.xacnio.radiocove.core.Release
import dev.xacnio.radiocove.core.Updater
import dev.xacnio.radiocove.core.t

@Composable
fun UpdateDialog() {
    val release = Updater.available
    Overlay(Updater.dialog && release != null, onDismiss = { Updater.dialog = false }) {
        if (release == null) return@Overlay
        ModalCard(t("settings.updateAvailable", "New Update Available!"), maxWidth = 440.dp, onClose = { Updater.dialog = false }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Txt(t("settings.updateFound", "New version found: {{version}}", "version" to release.version), size = 13.sp, weight = FontWeight.SemiBold)
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Notes(release.notes)
                }
                UpdateButton(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
fun WhatsNewDialog() {
    val releases = Updater.whatsNew
    Overlay(releases.isNotEmpty(), onDismiss = Updater::dismissWhatsNew) {
        ModalCard(t("whatsNew.title", "What's New"), maxWidth = 480.dp, onClose = Updater::dismissWhatsNew) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Txt(
                    t("whatsNew.subtitle", "Here's what changed since you last opened Radiocove (v{{version}})", "version" to BuildConfig.VERSION_NAME),
                    size = 12.sp, color = LocalPalette.current.subtle, maxLines = 3,
                )
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    for (release in releases) ReleaseEntry(release)
                }
                ActionPill(t("whatsNew.gotIt", "Got it"), LocalPalette.current.accent, Modifier.fillMaxWidth(), solid = true) {
                    Updater.dismissWhatsNew()
                }
            }
        }
    }
}

@Composable
fun UpdateButton(modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val progress = Updater.progress
    ActionPill(
        if (progress != null) t("settings.downloadingUpdate", "Downloading update... {{percent}}%", "percent" to progress)
        else t("settings.downloadUpdate", "Download Update"),
        p.accent, modifier, solid = true, enabled = progress == null,
    ) { Updater.install(context) }
}

@Composable
private fun ReleaseEntry(release: Release) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(release.title, size = 14.sp, weight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.clip(RoundedCornerShape(6.dp)).background(p.accent.copy(alpha = 0.1f)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                Txt(release.date, size = 10.sp, weight = FontWeight.Black, color = p.accent)
            }
        }
        Notes(release.notes)
    }
}

@Composable
fun Notes(text: String) {
    val p = LocalPalette.current
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) {
        Txt(t("mobile.noReleaseNotes", "No release notes."), size = 12.sp, color = p.subtle)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in lines) {
            val bullet = line.startsWith("- ") || line.startsWith("* ")
            val content = line.removePrefix("- ").removePrefix("* ").removePrefix("#").trim('#', ' ').replace("**", "")
            Row {
                if (bullet) {
                    Box(Modifier.padding(top = 6.dp).size(5.dp).clip(CircleShape).background(p.accent))
                    Spacer(Modifier.width(9.dp))
                }
                Txt(content, size = 12.sp, color = if (bullet) p.text else p.muted, lineHeight = 17.sp, maxLines = 6)
            }
        }
    }
}
