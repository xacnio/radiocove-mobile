package dev.xacnio.radiocove.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.IdentifyCard
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.Toast
import dev.xacnio.radiocove.core.ToastKind
import dev.xacnio.radiocove.core.Toasts
import dev.xacnio.radiocove.core.t
import kotlinx.coroutines.delay
import uniffi.radiocove_mobile.Song

// ---------------------------------------------------------------------------------------------
// Add New Radio: manual or database

@Composable
fun AddChoiceDialog() {
    val p = LocalPalette.current
    Overlay(Ui.addChoice, { Ui.addChoice = false }) {
        ModalCard(t("app.addRadioTitle", "Add New Radio"), maxWidth = 384.dp, onClose = { Ui.addChoice = false }) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Txt(
                    t("app.addRadioMsg", "How would you like to add a radio?"), Modifier.fillMaxWidth(),
                    size = 14.sp, color = p.subtle, align = TextAlign.Center, maxLines = 2,
                )
                ChoiceCard(R.drawable.ic_pencil, t("app.addManual", "Add Manually"), t("app.addManualDesc", "Add with your own stream link")) {
                    Ui.addChoice = false
                    Ui.editor = EditorRequest(null)
                }
                ChoiceCard(
                    R.drawable.ic_globe, t("app.addFromDB", "Search from Radio Database"),
                    t("app.addFromDBDesc", "Find ready radios and save to your list"),
                    extra = "radio-browser.info • ${t("app.thirdPartyApi", "3rd Party API")}",
                ) {
                    Ui.addChoice = false
                    Ui.databaseConfirm = true
                }
            }
        }
    }
}

@Composable
private fun ChoiceCard(icon: Int, title: String, description: String, extra: String? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(8.dp)).tap(onClick = onClick).padding(vertical = 16.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Ico(icon, 28.dp, p.accent)
        Txt(title, size = 14.sp, weight = FontWeight.Bold)
        Txt(description, size = 12.sp, color = p.subtle, align = TextAlign.Center, maxLines = 2)
        if (extra != null) Txt(extra, size = 9.sp, color = p.subtle.copy(alpha = 0.8f))
    }
}

@Composable
fun DatabaseConfirmDialog() {
    val p = LocalPalette.current
    Overlay(Ui.databaseConfirm, { Ui.databaseConfirm = false }, scrim = 0.6f) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.secondary)
                .border(1.dp, p.border, RoundedCornerShape(12.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ico(R.drawable.ic_circle_alert, 20.dp, Amber)
                Spacer(Modifier.width(10.dp))
                Txt(t("app.thirdPartyApiTitle", "3rd Party Radio Database"), size = 15.sp, weight = FontWeight.Bold, maxLines = 2)
            }
            Txt(
                t("app.thirdPartyApiMsg", "This search uses radio-browser.info, a third-party service."),
                size = 13.sp, color = p.muted, lineHeight = 20.sp, maxLines = 12,
            )
            FlowRow2 {
                ActionPill(t("app.visitWebsite", "Visit Website"), p.accent) { openUrl("https://www.radio-browser.info") }
                ActionPill(t("common.cancel", "Cancel"), p.muted) { Ui.databaseConfirm = false }
                ActionPill(t("app.thirdPartyApiConfirm", "Continue"), p.accent, solid = true) {
                    Ui.databaseConfirm = false
                    Ui.database = true
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowRow2(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

// ---------------------------------------------------------------------------------------------
// Identify result card

@Composable
fun IdentifyCardDialog(wide: Boolean) {
    val p = LocalPalette.current
    val card = Radio.identifyCard
    val close = {
        if (card == IdentifyCard.Busy) Radio.cancelIdentify()
        Radio.identifyCard = null
    }
    Overlay(card != null, close, scrim = 0.7f, alignment = if (wide) Alignment.CenterEnd else Alignment.Center) {
        val shape = RoundedCornerShape(28.dp)
        val found = card as? IdentifyCard.Found
        var source by remember(found) { mutableStateOf(0) }
        val songs = listOfNotNull(found?.shazam, found?.itunes)
        val song = songs.getOrNull(source.coerceAtMost(songs.lastIndex.coerceAtLeast(0)))
        Box(
            Modifier.widthIn(max = 340.dp).fillMaxWidth().shadow(32.dp, shape).clip(shape)
                .background(p.secondary).border(1.dp, p.border.copy(alpha = 0.6f), shape),
        ) {
            CardBackdrop(song?.cover)
            androidx.compose.animation.AnimatedContent(
                targetState = card,
                contentKey = { it?.javaClass },
                transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) },
                label = "identify",
            ) { state ->
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (state) {
                        IdentifyCard.Busy, null -> BusyCard()
                        is IdentifyCard.Found -> {
                            if (songs.size > 1) {
                                SourceSwitch(listOf("Shazam", "iTunes"), source) { source = it }
                                Spacer(Modifier.height(18.dp))
                            }
                            song?.let { SongCard(it) }
                        }
                        IdentifyCard.NotFound -> Problem(R.drawable.ic_headphones, p.accent, t("identify.notFoundTitle", "Song Not Found"), t("identify.identificationFailed", "The playing song could not be identified. Try again."))
                        is IdentifyCard.ApiError -> Problem(R.drawable.ic_x, p.danger, t("identify.apiError", "API Error"), state.message)
                        IdentifyCard.Failed -> Problem(R.drawable.ic_headphones, p.danger, t("identify.errorOccurred", "Error Occurred"), t("identify.identificationError", "An error occurred during identification."))
                    }
                }
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(12.dp).size(32.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.25f)).tap(onClick = close),
                contentAlignment = Alignment.Center,
            ) { Ico(R.drawable.ic_x, 14.dp, p.text.copy(alpha = 0.8f)) }
        }
    }
}

@Composable
private fun BoxScope.CardBackdrop(cover: String?) {
    val p = LocalPalette.current
    if (!cover.isNullOrBlank()) {
        coil.compose.AsyncImage(
            model = cover, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.matchParentSize().blur(48.dp).graphicsLayer { alpha = 0.55f },
        )
    }
    Box(
        Modifier.matchParentSize().background(
            Brush.verticalGradient(listOf(p.accent.copy(alpha = 0.16f), p.secondary.copy(alpha = 0.75f), p.secondary)),
        ),
    )
}

@Composable
private fun SourceSwitch(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.2f)).padding(3.dp)) {
        labels.forEachIndexed { index, label ->
            val on = index == selected
            Box(
                Modifier.clip(CircleShape).background(if (on) p.accent else Color.Transparent)
                    .tap { onSelect(index) }.padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Txt(label, size = 11.sp, weight = FontWeight.Bold, color = if (on) p.primary else p.muted)
            }
        }
    }
}

@Composable
private fun BusyCard() {
    val p = LocalPalette.current
    val wave = androidx.compose.animation.core.rememberInfiniteTransition(label = "wave")
    val progress by wave.animateFloat(
        0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "rings",
    )
    val beat by wave.animateFloat(
        0.94f, 1.06f,
        androidx.compose.animation.core.infiniteRepeatable(tween(600), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "beat",
    )
    Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(120.dp).clip(CircleShape).background(Brush.radialGradient(listOf(p.accent.copy(alpha = 0.3f), Color.Transparent))))
        for (i in 0 until 3) {
            val ring = (progress + i / 3f) % 1f
            Box(
                Modifier.size(180.dp).graphicsLayer { scaleX = 0.4f + 0.6f * ring; scaleY = 0.4f + 0.6f * ring; alpha = 1f - ring }
                    .border(2.dp, p.accent.copy(alpha = 0.6f), CircleShape),
            )
        }
        Box(
            Modifier.size(84.dp).graphicsLayer { scaleX = beat; scaleY = beat }.clip(CircleShape).background(Brush.linearGradient(listOf(p.accent, p.accent.copy(alpha = 0.7f)))),
            contentAlignment = Alignment.Center,
        ) { Ico(R.drawable.ic_audio_lines, 36.dp, p.primary) }
    }
    Spacer(Modifier.height(18.dp))
    val step = when (Radio.identifyPhase) {
        uniffi.radiocove_mobile.IdentifyPhase.ENCODING -> 1
        uniffi.radiocove_mobile.IdentifyPhase.SENDING -> 2
        else -> 0
    }
    val label = listOf(
        t("identify.listening", "Listening..."),
        t("identify.analyzing", "Analyzing..."),
        t("identify.sending", "Sending..."),
    )[step]
    androidx.compose.animation.AnimatedContent(label, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "phase") {
        Txt(it, size = 20.sp, weight = FontWeight.ExtraBold)
    }
    Spacer(Modifier.height(4.dp))
    Txt(t("identify.wait", "Please wait..."), size = 12.sp, color = p.subtle)
    Spacer(Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0 until 3) {
            val width by androidx.compose.animation.core.animateDpAsState(if (i == step) 28.dp else 8.dp, label = "step")
            Box(Modifier.height(6.dp).width(width).clip(CircleShape).background(if (i <= step) p.accent else p.text.copy(alpha = 0.15f)))
        }
    }
}

@Composable
fun SongCard(song: Song) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.size(220.dp).shadow(28.dp, shape, spotColor = p.accent.copy(alpha = 0.5f))) {
        if (song.cover.isNotBlank()) {
            Artwork(song.cover, 220.dp, shape = shape, border = false)
        } else {
            Box(Modifier.size(220.dp).clip(shape).background(p.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Ico(R.drawable.ic_music, 64.dp, p.accent)
            }
        }
    }
    Spacer(Modifier.height(22.dp))
    Txt(song.title.ifBlank { t("identify.unknownSong", "Unknown Song") }, size = 21.sp, weight = FontWeight.ExtraBold, align = TextAlign.Center, maxLines = 2, lineHeight = 26.sp)
    Spacer(Modifier.height(4.dp))
    Txt(song.artist.ifBlank { t("identify.unknownArtist", "Unknown Artist") }, size = 15.sp, weight = FontWeight.SemiBold, color = p.accent, align = TextAlign.Center, maxLines = 2)
    val details = listOf(song.album, song.releaseDate.take(4)).filter { it.isNotBlank() }
    if (details.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Txt(details.joinToString("  ·  "), size = 12.sp, color = p.muted, align = TextAlign.Center, maxLines = 2)
    }
    Spacer(Modifier.height(22.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (song.link.isNotBlank()) {
            Row(
                Modifier.weight(1f).height(46.dp).clip(CircleShape).background(p.accent).tap { openUrl(song.link) },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(R.drawable.ic_play, 16.dp, p.primary)
                Spacer(Modifier.width(8.dp))
                Txt(t("identify.listen", "Listen"), size = 14.sp, weight = FontWeight.Bold, color = p.primary)
            }
        }
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(p.text.copy(alpha = 0.08f)).tap {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("song", "${song.artist} - ${song.title}"))
                Toasts.success(t("mobile.copied", "Copied"), "${song.artist} - ${song.title}")
            },
            contentAlignment = Alignment.Center,
        ) { Ico(R.drawable.ic_copy, 18.dp, p.text) }
    }
}

@Composable
private fun Problem(icon: Int, color: Color, title: String, message: String) {
    val p = LocalPalette.current
    Spacer(Modifier.height(8.dp))
    Box(Modifier.size(96.dp).clip(CircleShape).background(color.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(color.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Ico(icon, 28.dp, color)
        }
    }
    Spacer(Modifier.height(18.dp))
    Txt(title, size = 19.sp, weight = FontWeight.ExtraBold, align = TextAlign.Center)
    Spacer(Modifier.height(6.dp))
    Txt(message, size = 13.sp, color = p.muted, align = TextAlign.Center, maxLines = 6, lineHeight = 18.sp)
    Spacer(Modifier.height(22.dp))
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(CircleShape).background(p.accent).tap { Radio.identifyAgain() },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(R.drawable.ic_rotate_cw, 16.dp, p.primary)
        Spacer(Modifier.width(8.dp))
        Txt(t("mobile.tryAgain", "Try again"), size = 14.sp, weight = FontWeight.Bold, color = p.primary)
    }
}

// ---------------------------------------------------------------------------------------------
// Toasts

@Composable
fun ToastHost(modifier: Modifier, bottomInset: Dp, navigationBars: Boolean = true) {
    Column(
        modifier.fillMaxWidth().then(if (navigationBars) Modifier.navigationBarsPadding() else Modifier).padding(bottom = bottomInset).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (toast in Toasts.items) key(toast.id) { ToastCard(toast) }
    }
}

@Composable
private fun ToastCard(toast: Toast) {
    val p = LocalPalette.current
    val visible = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    LaunchedEffect(toast.id) {
        delay(4000)
        visible.targetState = false
        delay(250)
        Toasts.dismiss(toast.id)
    }
    val color = when (toast.kind) {
        ToastKind.Error -> p.danger
        else -> p.accent
    }
    AnimatedVisibility(
        visible,
        enter = fadeIn(tween(200)) + slideInVertically(tween(220)) { it / 2 },
        exit = fadeOut(tween(220)),
    ) {
        val shape = RoundedCornerShape(50)
        Row(
            Modifier.widthIn(max = 340.dp).shadow(6.dp, shape).clip(shape)
                .background(p.secondary.copy(alpha = 0.97f))
                .border(1.dp, p.border.copy(alpha = 0.5f), shape)
                .tap {
                    if (toast.kind == ToastKind.Shazam && toast.song != null) {
                        Radio.identifyCard = IdentifyCard.Found(toast.song, null)
                    }
                    Toasts.dismiss(toast.id)
                }
                .padding(start = if (toast.kind == ToastKind.Shazam && toast.song?.cover?.isNotBlank() == true) 5.dp else 14.dp, end = 16.dp, top = 5.dp, bottom = 5.dp)
                .heightIn(min = 30.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (toast.kind == ToastKind.Shazam && toast.song?.cover?.isNotBlank() == true) {
                Artwork(toast.song.cover, 30.dp, shape = CircleShape, border = false)
            } else {
                Ico(
                    when (toast.kind) {
                        ToastKind.Success -> R.drawable.ic_circle_check
                        ToastKind.Error -> R.drawable.ic_circle_alert
                        ToastKind.Shazam -> R.drawable.ic_music
                        else -> R.drawable.ic_info
                    },
                    16.dp, color,
                )
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Txt(toast.title, size = 12.sp, weight = FontWeight.SemiBold, lineHeight = 15.sp, maxLines = 1)
                if (toast.message.isNotBlank()) Txt(toast.message, size = 11.sp, color = p.subtle, lineHeight = 14.sp, maxLines = 1)
            }
        }
    }
}
