package dev.xacnio.radiocove.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.t

@Composable
fun LinkDialog() {
    val p = LocalPalette.current
    var shown by remember { mutableStateOf("") }
    Ui.link?.let { shown = it }
    val close = { Ui.link = null }
    Overlay(Ui.link != null, close, scrim = 0.6f) {
        val host = runCatching { Uri.parse(shown).host }.getOrNull()?.removePrefix("www.").orEmpty()
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.widthIn(max = 360.dp).fillMaxWidth().clip(shape).background(p.secondary)
                .border(1.dp, p.border.copy(alpha = 0.6f), shape).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Ico(R.drawable.ic_external_link, 24.dp, p.accent)
            }
            Txt(t("mobile.openLink", "Open external link?"), size = 18.sp, weight = FontWeight.Bold, align = TextAlign.Center)
            Txt(
                t("mobile.openLinkDesc", "This link opens in your browser, outside Radiocove."),
                size = 13.sp, color = p.muted, align = TextAlign.Center, maxLines = 3,
            )
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (host.isNotEmpty()) Txt(host, size = 14.sp, weight = FontWeight.SemiBold)
                Txt(shown, size = 11.sp, color = p.subtle, maxLines = 2)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).height(44.dp).clip(CircleShape).background(p.surface).tap(onClick = close),
                    contentAlignment = Alignment.Center,
                ) { Txt(t("common.cancel", "Cancel"), size = 14.sp, weight = FontWeight.SemiBold) }
                Box(
                    Modifier.weight(1f).height(44.dp).clip(CircleShape).background(p.accent).tap {
                        close()
                        launchUrl(shown)
                    },
                    contentAlignment = Alignment.Center,
                ) { Txt(t("mobile.open", "Open"), size = 14.sp, weight = FontWeight.Bold, color = p.primary) }
            }
        }
    }
}
