package dev.xacnio.radiocove.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.radiocove_mobile.IdentifyPhase
import uniffi.radiocove_mobile.PlaybackStatus
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What the player shows: cover (iTunes, then Shazam) or the station logo. */
data class PlayerArt(val image: String?, val isCover: Boolean, val hub: String?)

fun playerArt(): PlayerArt {
    val station = Radio.current
    val shazamCover = Radio.shazam?.takeIf { Radio.track == "${it.artist} - ${it.title}" }?.cover?.takeIf { it.isNotBlank() }
    val cover = Radio.itunes?.cover?.takeIf { it.isNotBlank() } ?: shazamCover
    val logo = station?.favicon?.takeIf { it.isNotBlank() }
    return if (cover != null) PlayerArt(cover, true, logo) else PlayerArt(logo, false, null)
}

fun openUrl(url: String) {
    if (url.isNotBlank()) Ui.link = url
}

fun launchUrl(url: String) {
    runCatching {
        Radio.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun easeOutQuint(t: Float) = 1f - (1f - t.coerceIn(0f, 1f)).pow(5)

/** RMS average color of the image, skipping transparent pixels. */
@Composable
fun rememberArtTint(url: String?): Color? {
    val context = LocalContext.current
    // Keeps the old color while the new artwork loads, so the backdrop can fade between them.
    var tint by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) {
            tint = null
            return@LaunchedEffect
        }
        val request = ImageRequest.Builder(context).data(url).size(24).allowHardware(false).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        val bitmap = (result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        tint = withContext(Dispatchers.Default) { averageColor(bitmap) }
    }
    return tint
}

private fun averageColor(bitmap: Bitmap): Color? {
    val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
    var r = 0.0; var g = 0.0; var b = 0.0; var w = 0.0
    for (y in 0 until small.height) for (x in 0 until small.width) {
        val c = small.getPixel(x, y)
        val a = (c ushr 24 and 0xFF) / 255.0
        if (a < 0.3) continue
        val rr = (c shr 16 and 0xFF) / 255.0; val gg = (c shr 8 and 0xFF) / 255.0; val bb = (c and 0xFF) / 255.0
        r += rr * rr * a; g += gg * gg * a; b += bb * bb * a; w += a
    }
    if (w <= 0) return null
    return Color(sqrt(r / w).toFloat(), sqrt(g / w).toFloat(), sqrt(b / w).toFloat())
}

/** The backdrop's solid layer. */
private fun ambient(tint: Color, p: Palette): Color {
    val brightness = (299 * tint.red + 587 * tint.green + 114 * tint.blue) / 1000f
    return if (!p.dark) {
        val (mix, alpha) = when {
            brightness < 40 / 255f -> 0.85f to 0.55f
            brightness < 120 / 255f -> 0.65f to 0.50f
            else -> 0.40f to 0.45f
        }
        Color(tint.red + (1 - tint.red) * mix, tint.green + (1 - tint.green) * mix, tint.blue + (1 - tint.blue) * mix, alpha)
    } else {
        val (mix, alpha) = when {
            brightness > 220 / 255f -> 0.10f to 0.92f
            brightness > 128 / 255f -> 0.22f to 0.88f
            else -> 0.55f to 0.82f
        }
        Color(tint.red * mix, tint.green * mix, tint.blue * mix, alpha)
    }
}

@Composable
fun PlayerBackdrop(art: PlayerArt, tint: Color?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val layer by animateColorAsState(tint?.let { ambient(it, p) } ?: Color.Transparent, tween(900), label = "ambient")
    Box(modifier.fillMaxSize().background(p.primary)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BackdropImage(art.image)
        Box(Modifier.fillMaxSize().background(layer))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(p.primary.copy(alpha = if (p.dark) 0.05f else 0.02f), p.primary)),
            ),
        )
    }
}

/** The blurred artwork; the old image stays until the new one has loaded and faded in. */
@Composable
private fun BackdropImage(url: String?) {
    var below by remember { mutableStateOf<String?>(null) }
    var top by remember { mutableStateOf(url) }
    val fade = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(url) {
        if (url == top) return@LaunchedEffect
        below = if (fade.value >= 0.5f) top else below
        top = url
        fade.snapTo(0f)
        if (url == null) {
            fade.animateTo(1f, tween(900))
            below = null
        }
    }
    val image = Modifier.fillMaxSize().blur(48.dp)
    below?.let {
        AsyncImage(
            model = it, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = image.graphicsLayer { alpha = 0.4f * (if (top == null) 1f - fade.value else 1f) },
        )
    }
    top?.let { current ->
        key(current) {
            AsyncImage(
                model = current, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = image.graphicsLayer { alpha = 0.4f * fade.value },
                onSuccess = {
                    scope.launch {
                        fade.animateTo(1f, tween(900))
                        if (top == current) below = null
                    }
                },
                onError = { scope.launch { fade.snapTo(1f); below = null } },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Full player (the desktop's vertical panel)

@Composable
fun PlayerPanel(modifier: Modifier = Modifier, onClose: (() -> Unit)? = null) {
    val p = LocalPalette.current
    val station = Radio.current
    val art = playerArt()
    val tint = rememberArtTint(art.image)
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val dismiss = if (onClose == null) Modifier else Modifier.pointerInput(onClose) {
        var speed = 0f
        detectVerticalDragGestures(
            onDragEnd = {
                scope.launch {
                    if (drag.value > size.height * 0.18f || speed > 40f) onClose() else drag.animateTo(0f, tween(220))
                }
            },
            onDragCancel = { scope.launch { drag.animateTo(0f, tween(220)) } },
        ) { change, dy ->
            change.consume()
            speed = dy
            scope.launch { drag.snapTo((drag.value + dy).coerceAtLeast(0f)) }
        }
    }
    Box(modifier.fillMaxSize().graphicsLayer { translationY = drag.value }.background(p.primary).tap {}.then(dismiss)) {
        if (station == null) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Ico(R.drawable.ic_radio, 48.dp, p.muted.copy(alpha = 0.27f))
                Spacer(Modifier.height(10.dp))
                Txt(t("playing.selectRadio", "Select a radio"), size = 14.sp, weight = FontWeight.SemiBold, color = p.muted.copy(alpha = 0.7f))
            }
            return@Box
        }
        PlayerBackdrop(art, tint)
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            val compact = maxHeight < 620.dp
            val disc = (min(maxWidth.value * 0.78f, maxHeight.value * 0.42f)).coerceIn(150f, 340f).dp
            Column(
                Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = if (compact) 12.dp else 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onClose != null) {
                        Box(Modifier.size(40.dp).clip(CircleShape).tap(onClick = onClose), contentAlignment = Alignment.Center) {
                            Ico(R.drawable.ic_chevron_down, 22.dp, p.muted)
                        }
                    } else Spacer(Modifier.size(40.dp))
                    Spacer(Modifier.weight(1f))
                    Pills()
                    Spacer(Modifier.weight(1f))
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Box(Modifier.size(40.dp).clip(CircleShape).tap { menu = true }, contentAlignment = Alignment.Center) {
                            Ico(R.drawable.ic_ellipsis, 20.dp, p.muted)
                        }
                        StationMenu(station, menu) { menu = false }
                    }
                }
                Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
                val discColor by animateColorAsState(lerp(p.primary, tint ?: p.active, 0.48f), tween(900), label = "disc")
                Disc(art, disc, discColor)
                Spacer(Modifier.weight(1f).heightIn(min = 6.dp))
                SongText(center = true, titleSize = 22, detailSize = 15)
                Spacer(Modifier.weight(1f).heightIn(min = 8.dp))
                StatusRow()
                Spacer(Modifier.height(10.dp))
                Transport(size = 60.dp, skip = 30.dp, gap = 28.dp)
                Spacer(Modifier.height(10.dp))
                Tools()
                Spacer(Modifier.height(if (compact) 10.dp else 20.dp))
                Volume(Modifier.fillMaxWidth(0.85f))
            }
        }
    }
}

@Composable
private fun Pills() {
    val p = LocalPalette.current
    val station = Radio.current ?: return
    val tag = station.tags.split(',').map { it.trim() }.firstOrNull { it.isNotEmpty() }
    val bitrate = Radio.info?.bitrate?.takeIf { it.isNotBlank() } ?: station.bitrate.takeIf { it > 0u }?.toString()
    val site = Radio.info?.url
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tag != null) {
            Box(Modifier.height(22.dp).clip(RoundedCornerShape(5.dp)).background(p.accent.copy(alpha = 0.15f)).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Txt(tag, size = 10.sp, weight = FontWeight.Bold, color = p.accent, uppercase = true)
            }
        }
        if (bitrate != null) {
            Box(Modifier.height(22.dp).clip(RoundedCornerShape(5.dp)).background(p.primary.copy(alpha = 0.45f)).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Txt("${bitrate.substringBefore(',')}K", size = 10.sp, weight = FontWeight.Bold)
            }
        }
        if (site != null) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(p.primary.copy(alpha = 0.45f)).tap { openUrl(site) }, contentAlignment = Alignment.Center) {
                Ico(R.drawable.ic_globe, 13.dp)
            }
        }
    }
}

/** Title and detail line with the 600 ms entrance. */
@Composable
fun SongText(center: Boolean, titleSize: Int, detailSize: Int, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val station = Radio.current ?: return
    val detail = Radio.error ?: Radio.track ?: ""
    val enter = remember { Animatable(0f) }
    LaunchedEffect(station.id, detail) {
        enter.snapTo(0f)
        enter.animateTo(1f, tween(600, easing = { easeOutQuint(it) }))
    }
    Column(
        modifier.fillMaxWidth().graphicsLayer { alpha = enter.value; translationY = (1 - enter.value) * 4.dp.toPx() },
        horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        MarqueeText(station.name, Modifier.fillMaxWidth(), titleSize.sp, FontWeight.ExtraBold, p.text, center)
        if (detail.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            MarqueeText(detail, Modifier.fillMaxWidth(), detailSize.sp, FontWeight.Normal, if (Radio.error != null) p.danger else p.muted, center)
        }
    }
}

@Composable
private fun StatusRow() {
    val p = LocalPalette.current
    val label = when (Radio.status) {
        PlaybackStatus.PLAYING -> t("playing.playing", "PLAYING")
        PlaybackStatus.PAUSED -> t("playing.paused", "PAUSED")
        PlaybackStatus.CONNECTING, PlaybackStatus.RECONNECTING -> t("playing.connecting", "CONNECTING...")
        PlaybackStatus.STOPPED -> t("playing.stopped", "STOPPED")
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LevelBars()
        Txt(label, size = 10.sp, weight = FontWeight.Black, uppercase = true, letterSpacing = 0.5.sp)
    }
}

/** Five bars driven by the audio level; a travelling crest while connecting. */
@Composable
fun LevelBars(modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val status = Radio.status
    var time by remember { mutableFloatStateOf(0f) }
    var level by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else (now - last) / 1e9f
                last = now
                time += dt
                val target = if (Radio.status == PlaybackStatus.PLAYING && Radio.settings.volume > 0f) max(Radio.level() * 1.4f, 0.02f) else 0f
                level += (target - level) * (1 - exp(-17f * dt))
            }
        }
    }
    val color = if (status == PlaybackStatus.PLAYING || status == PlaybackStatus.CONNECTING || status == PlaybackStatus.RECONNECTING) p.accent else p.subtle
    val connecting = status == PlaybackStatus.CONNECTING || status == PlaybackStatus.RECONNECTING
    Canvas(modifier.size(18.dp, 14.dp)) {
        val scales = floatArrayOf(0.55f, 0.9f, 1.25f, 0.95f, 0.6f)
        val speeds = floatArrayOf(9.2f, 12.7f, 10.9f, 13.8f, 8.4f)
        val bar = 2.dp.toPx()
        val gap = 2.dp.toPx()
        for (i in 0 until 5) {
            var alpha = 1f
            val l = if (connecting) {
                val crest = max(0f, sin(time * 6.5f - 0.75f * i))
                alpha = 0.4f + 0.6f * crest
                0.7f * crest * crest
            } else {
                (level * scales[i] * (1 + 0.3f * sin(time * speeds[i] + 1.7f * i))).coerceIn(0f, 1f)
            }
            val h = (2 + 12 * l).dp.toPx().coerceAtMost(size.height)
            drawRoundRect(
                color.copy(alpha = alpha),
                topLeft = Offset(i * (bar + gap), size.height - h),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

@Composable
fun Transport(size: Dp, skip: Dp, gap: Dp) {
    val p = LocalPalette.current
    val playing = Radio.isPlaying()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
        Box(Modifier.size(skip + 16.dp).clip(CircleShape).tap { Radio.previous() }, contentAlignment = Alignment.Center) {
            Ico(R.drawable.ic_skip_back_fill, skip, p.subtle)
        }
        Box(
            Modifier.size(size).shadow(8.dp, CircleShape).clip(CircleShape).background(p.text).tap { Radio.toggle() },
            contentAlignment = Alignment.Center,
        ) {
            Ico(if (playing) R.drawable.ic_pause else R.drawable.ic_play, size * 0.4f, p.primary)
        }
        Box(Modifier.size(skip + 16.dp).clip(CircleShape).tap { Radio.next() }, contentAlignment = Alignment.Center) {
            Ico(R.drawable.ic_skip_forward_fill, skip, p.subtle)
        }
    }
}

@Composable
private fun Tools() {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Radio.current?.let { station ->
            val pop = remember { Animatable(1f) }
            val scope = rememberCoroutineScope()
            Box(
                Modifier.size(40.dp).clip(CircleShape).tap {
                    Radio.toggleFavorite(station)
                    scope.launch { pop.snapTo(0.7f); pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.35f)) }
                },
                contentAlignment = Alignment.Center,
            ) {
                Ico(
                    if (station.favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart, 20.dp,
                    if (station.favorite) p.accent else p.muted,
                    Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value },
                )
            }
        }
        Box(Modifier.size(40.dp).clip(CircleShape).tap { Ui.equalizer = true }, contentAlignment = Alignment.Center) {
            Ico(R.drawable.ic_sliders_horizontal, 20.dp, if (Radio.settings.eqEnabled && Radio.settings.eqGains.any { it != 0f }) p.accent else p.muted)
        }
        IdentifyButton(20.dp)
    }
}

/** Tap: identify (or turn auto off). Hold: toggle auto mode. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IdentifyButton(icon: Dp) {
    val p = LocalPalette.current
    val busy = Radio.identifyBusy
    val auto = Radio.settings.autoIdentify
    val enabled = Radio.status == PlaybackStatus.PLAYING || auto
    Box(contentAlignment = Alignment.Center) {
        if (busy) {
            val ping = rememberInfiniteTransition(label = "ping")
            val t by ping.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "t")
            val eased = 1 - (1 - t).pow(3)
            Box(
                Modifier.size((22 + 14 * eased).dp).clip(CircleShape)
                    .border(2.dp, p.accent.copy(alpha = 0.5f * (1 - t)), CircleShape),
            )
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { Radio.identifyTap() },
                    onLongClick = { Radio.identifyHold() },
                )
                .alpha(if (enabled) 1f else 0.3f),
            contentAlignment = Alignment.Center,
        ) {
            Ico(R.drawable.ic_shazam, icon, if (busy || auto) p.accent else p.muted)
        }
    }
}

@Composable
fun Volume(modifier: Modifier = Modifier, track: Dp? = null) {
    val p = LocalPalette.current
    val volume = Radio.settings.volume
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(CircleShape).tap { Radio.toggleMute() }, contentAlignment = Alignment.Center) {
            Ico(if (volume <= 0f) R.drawable.ic_volume_x else R.drawable.ic_volume_2, 18.dp, p.muted)
        }
        Spacer(Modifier.width(8.dp))
        BoxWithConstraints(
            (if (track != null) Modifier.width(track) else Modifier.weight(1f)).height(32.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val width = constraints.maxWidth.toFloat()
            val trackWidth = this.maxWidth
            Box(
                Modifier.fillMaxWidth().height(32.dp)
                    .pointerInput(width) {
                        detectTapGestures { Radio.setVolume(it.x / width) }
                    }
                    .pointerInput(width) {
                        detectHorizontalDragGestures { change, _ -> Radio.setVolume(change.position.x / width) }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(p.muted.copy(alpha = 0.16f))) {
                    Box(Modifier.fillMaxWidth(volume).fillMaxHeight().clip(CircleShape).background(p.text))
                }
                Box(
                    Modifier.offset(x = trackWidth * volume - 6.dp).size(12.dp).clip(CircleShape).background(p.text),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Txt("${(volume * 100).toInt()}%", Modifier.width(34.dp), size = 10.sp, color = p.subtle, align = androidx.compose.ui.text.style.TextAlign.End)
    }
}

// ---------------------------------------------------------------------------------------------
// Disc

@Composable
fun Disc(art: PlayerArt, size: Dp, ring: Color) {
    val p = LocalPalette.current
    val station = Radio.current
    val intro = remember { Animatable(1f) }
    var spin by remember { mutableFloatStateOf(0f) }
    var previous by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(art.image) }
    val fade = remember { Animatable(1f) }

    // Intro on a new station or a new cover.
    LaunchedEffect(station?.id, art.image?.takeIf { art.isCover }) {
        intro.snapTo(0f)
        intro.animateTo(1f, tween(1100, easing = LinearEasing))
    }
    LaunchedEffect(art.image) {
        if (art.image == shown) return@LaunchedEffect
        previous = shown
        shown = art.image
        fade.snapTo(0f)
        fade.animateTo(1f, tween(800, easing = { easeOutQuint(it) }))
        previous = null
    }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            val dt = if (last == 0L) 0f else (now - last) / 1e9f
            last = now
            if (Radio.status == PlaybackStatus.PLAYING && intro.value >= 1f) spin = (spin + dt / 12f) % 1f
        }
    }

    val progress = easeOutQuint(intro.value)
    val scale: Float
    val y: Float
    val rotation: Float
    val opacity: Float
    if (progress < 0.7f) {
        val tt = progress / 0.7f
        scale = 0.4f + 0.65f * tt
        y = 120f * (1 - tt) * scale
        rotation = -1080f + 1095f * tt
        opacity = tt
    } else {
        val tt = (1 - progress) / 0.3f
        scale = 1 + 0.05f * tt
        y = 0f
        rotation = 15f * tt
        opacity = 1f
    }
    val spinning = art.isCover
    Box(
        Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale; scaleY = scale; translationY = y.dp.toPx(); alpha = opacity
                rotationZ = if (spinning) rotation + spin * 360f else 0f
            }
            .shadow(16.dp, CircleShape)
            .clip(CircleShape)
            .background(ring)
            .tap { Radio.showSongCard() },
        contentAlignment = Alignment.Center,
    ) {
        if (previous != null && art.isCover) {
            AsyncImage(
                previous, null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(size * 0.84f).clip(CircleShape).alpha((1 - fade.value) * 0.4f),
            )
        }
        when {
            art.image == null -> Box(Modifier.size(size * 0.75f).clip(CircleShape).background(p.active), contentAlignment = Alignment.Center) {
                Placeholder(size * 0.35f, 0.42f)
            }
            art.isCover -> {
                AsyncImage(
                    art.image, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size * 0.84f).clip(CircleShape).alpha(fade.value),
                )
                val hub = (0.75f - 0.55f * progress).coerceAtLeast(0.20f)
                Box(
                    Modifier.size(size * hub).graphicsLayer { rotationZ = -720f * (1 - progress) }
                        .clip(CircleShape).background(p.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    if (art.hub != null) {
                        AsyncImage(art.hub, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size * hub * 0.8f).clip(CircleShape))
                    }
                }
            }
            else -> AsyncImage(
                art.image, null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(size * 0.75f).clip(CircleShape)
                    .graphicsLayer { val s = 0.94f + 0.06f * fade.value; scaleX = s; scaleY = s; alpha = fade.value },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Mini player (the desktop's horizontal bar)

@Composable
fun MiniPlayer(onOpen: () -> Unit) {
    val p = LocalPalette.current
    val station = Radio.current ?: return
    val art = playerArt()
    val tint = rememberArtTint(art.image)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var drag by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .background(p.primary)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (drag > 120) Radio.previous() else if (drag < -120) Radio.next()
                        drag = 0f
                    },
                ) { _, amount -> drag += amount }
            }
            .tap(onClick = onOpen),
    ) {
        Box(Modifier.matchParentSize()) { PlayerBackdrop(art, tint) }
        Divider(Modifier.align(Alignment.TopCenter))
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniArt(art)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                MarqueeText(station.name, Modifier.fillMaxWidth(), 14.sp, FontWeight.ExtraBold, p.text, center = false)
                val detail = Radio.error ?: Radio.track
                if (!detail.isNullOrBlank()) {
                    MarqueeText(detail, Modifier.fillMaxWidth(), 12.sp, FontWeight.Normal, if (Radio.error != null) p.danger else p.muted, center = false)
                }
            }
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(34.dp).clip(CircleShape).tap { scope.launch { Radio.previous() } }, contentAlignment = Alignment.Center) {
                Ico(R.drawable.ic_skip_back_fill, 18.dp, p.subtle)
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(p.text).tap { Radio.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                Ico(if (Radio.isPlaying()) R.drawable.ic_pause else R.drawable.ic_play, 15.dp, p.primary)
            }
            Box(Modifier.size(34.dp).clip(CircleShape).tap { scope.launch { Radio.next() } }, contentAlignment = Alignment.Center) {
                Ico(R.drawable.ic_skip_forward_fill, 18.dp, p.subtle)
            }
        }
    }
}

@Composable
private fun MiniArt(art: PlayerArt) {
    val fade = remember { Animatable(1f) }
    var previous by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(art.image) }
    LaunchedEffect(art.image) {
        if (art.image == shown) return@LaunchedEffect
        previous = shown
        shown = art.image
        fade.snapTo(0f)
        fade.animateTo(1f, tween(800, easing = { easeOutQuint(it) }))
        previous = null
    }
    Box(Modifier.size(54.dp)) {
        if (previous != null) {
            Artwork(previous, 54.dp, Modifier.graphicsLayer { alpha = 1 - fade.value; val s = 1 + 0.1f * fade.value; scaleX = s; scaleY = s })
        }
        Artwork(art.image, 54.dp, Modifier.graphicsLayer { alpha = fade.value; val s = 0.8f + 0.2f * fade.value; scaleX = s; scaleY = s })
    }
}

