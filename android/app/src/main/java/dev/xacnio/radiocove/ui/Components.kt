package dev.xacnio.radiocove.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.xacnio.radiocove.R

/** Text in Manrope with the desktop's sizes. */
@Composable
fun Txt(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Normal,
    color: Color = LocalPalette.current.text,
    lineHeight: TextUnit = TextUnit.Unspecified,
    maxLines: Int = 1,
    align: TextAlign? = null,
    italic: Boolean = false,
    uppercase: Boolean = false,
    letterSpacing: TextUnit = TextUnit.Unspecified,
) {
    Text(
        text = if (uppercase) text.uppercase(java.util.Locale.ROOT) else text,
        modifier = modifier,
        style = TextStyle(
            fontFamily = Manrope,
            fontSize = size,
            fontWeight = weight,
            color = color,
            lineHeight = lineHeight,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            letterSpacing = letterSpacing,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

/** Scrolls when it doesn't fit, after 1.5 s, at 45 dp/s with a 64 dp gap. */
@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit,
    weight: FontWeight,
    color: Color,
    center: Boolean = true,
) {
    Box(modifier, contentAlignment = if (center) Alignment.Center else Alignment.CenterStart) {
        Text(
            text = text,
            maxLines = 1,
            style = TextStyle(fontFamily = Manrope, fontSize = size, fontWeight = weight, color = color),
            modifier = Modifier.basicMarquee(
                iterations = Int.MAX_VALUE,
                initialDelayMillis = 1500,
                repeatDelayMillis = 1000,
                spacing = MarqueeSpacing(64.dp),
                velocity = 45.dp,
            ),
        )
    }
}

@Composable
fun Ico(@DrawableRes id: Int, size: Dp = 18.dp, tint: Color = LocalPalette.current.text, modifier: Modifier = Modifier) {
    Icon(painterResource(id), contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/** Click without the Material ripple (the desktop uses hover colors instead). */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = this.then(
    Modifier.clickable(
        enabled = enabled,
        // null keeps clickable's own source; a new one per recomposition would reset the gesture.
        interactionSource = null,
        indication = null,
        onClick = onClick,
    ),
)

/** The desktop's "action" pill: tinted background, colored text. */
@Composable
fun ActionPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    solid: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val background = when {
        solid && enabled -> color
        solid -> p.active
        else -> color.copy(alpha = 0.12f)
    }
    val content = when {
        solid && enabled -> p.primary
        solid -> p.subtle
        else -> color
    }
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .tap(enabled, onClick)
            .alpha(if (enabled || solid) 1f else 0.5f)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Ico(icon, 14.dp, content)
        Txt(text, size = 12.sp, weight = FontWeight.SemiBold, color = content)
    }
}

/** 40×20 switch with a 12 dp knob. */
@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .size(40.dp, 22.dp)
            .clip(CircleShape)
            .background(if (on) p.accent else p.active)
            .border(1.dp, if (on) p.accent else p.border.copy(alpha = 0.5f), CircleShape)
            .tap { onChange(!on) }
            .padding(4.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
fun CheckBox(checked: Boolean, size: Dp = 16.dp, radius: Dp = 4.dp, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(radius)
    Box(
        Modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.3f)
            .clip(shape)
            .background(if (checked) p.accent else Color.Transparent)
            .border(if (size > 18.dp) 2.dp else 1.dp, if (checked) p.accent else p.subtle.copy(alpha = 0.6f), shape)
            .tap(enabled) { onChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Ico(R.drawable.ic_check, size * 0.75f, p.primary)
    }
}

/** Station art: the image, or the app logo greyed out. */
@Composable
fun Artwork(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    border: Boolean = true,
) {
    val p = LocalPalette.current
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(p.active)
            .then(if (border) Modifier.border(1.dp, p.border.copy(alpha = 0.65f), shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        // The placeholder sits underneath and the image draws over it once loaded: a plain
        // AsyncImage is much cheaper in scrolling lists than a subcomposing one.
        var loaded by remember(url) { mutableStateOf(false) }
        if (url.isNullOrBlank() || !loaded) Placeholder(size * 0.5f, 0.42f)
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                onSuccess = { loaded = true },
                onError = { loaded = false },
            )
        }
    }
}

private val greyscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

@Composable
fun Placeholder(size: Dp, opacity: Float) {
    Image(
        painterResource(R.drawable.app_logo),
        contentDescription = null,
        colorFilter = greyscale,
        modifier = Modifier.size(size).alpha(opacity),
    )
}

/** A full-screen layer over a [scrim] backdrop; tapping the backdrop or back dismisses it. */
@Composable
fun Overlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    scrim: Float = 0.5f,
    alignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    if (visible) BackHandler(onBack = onDismiss)
    AnimatedVisibility(visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrim))
                .tap(onClick = onDismiss)
                .systemBarsPadding()
                .imePadding()
                .padding(16.dp),
            contentAlignment = alignment,
        ) {
            Box(
                Modifier.animateEnterExit(
                    enter = scaleIn(tween(220), initialScale = 0.96f),
                    exit = scaleOut(tween(160), targetScale = 0.96f),
                ).tap { },
                content = content,
            )
        }
    }
}

/** The desktop's modal card: header strip on `surface`, rounded 12. */
@Composable
fun ModalCard(
    title: String,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 576.dp,
    onClose: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    androidx.compose.foundation.layout.Column(
        modifier
            .widthIn(max = maxWidth)
            .fillMaxWidth()
            .clip(shape)
            .background(p.secondary)
            .border(1.dp, p.border, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(title, Modifier.weight(1f), size = 17.sp, weight = FontWeight.Bold)
            trailing?.invoke()
            if (onClose != null) {
                Box(Modifier.size(28.dp).clip(CircleShape).tap(onClick = onClose), contentAlignment = Alignment.Center) {
                    Ico(R.drawable.ic_x, 18.dp, p.muted)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        content()
    }
}

/** Uppercase 10 dp pill with an accent background. */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, maxWidth: Dp = 160.dp, faded: Boolean = false, onClick: (() -> Unit)? = null) {
    val p = LocalPalette.current
    Box(
        modifier
            .height(20.dp)
            .alpha(if (faded) 0.7f else 1f)
            .clip(RoundedCornerShape(4.dp))
            .background(p.accent.copy(alpha = 0.15f))
            .then(if (onClick != null) Modifier.tap(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(
            text, Modifier.widthIn(max = maxWidth - 16.dp), size = 10.sp, weight = FontWeight.Medium,
            color = p.accent, uppercase = true, letterSpacing = 0.2.sp,
        )
    }
}

/** A thin divider in the border color. */
@Composable
fun Divider(modifier: Modifier = Modifier, alpha: Float = 1f) {
    Box(modifier.fillMaxWidth().height(1.dp).background(LocalPalette.current.border.copy(alpha = alpha)))
}

@Composable
fun Spinner(size: Dp = 18.dp, color: Color = LocalPalette.current.accent) {
    androidx.compose.material3.CircularProgressIndicator(
        modifier = Modifier.size(size),
        color = color,
        strokeWidth = 2.dp,
    )
}

@Composable
fun rememberNoRipple() = remember { MutableInteractionSource() }
