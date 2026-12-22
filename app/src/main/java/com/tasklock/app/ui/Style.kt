package com.tasklock.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Colours that Material has no role for: the amber of breaks and overtime, and the glow of the accent. */
object Accent {
    val Amber = Color(0xFFF2A33A)
    val AmberDeep = Color(0xFF3A2710)
    val AmberText = Color(0xFFFFD59A)
    val Emerald = Color(0xFF2BD17E)
    val EmeraldDeep = Color(0xFF0E3B27)
    val Danger = Color(0xFFF07A7A)
}

val CardShape = RoundedCornerShape(20.dp)
val PillShape = RoundedCornerShape(50)

/** Dark green at the top, almost black lower down, with a soft light behind the top of the screen. */
@Composable
fun appBackground(): Brush {
    val colors = MaterialTheme.colorScheme
    return if (LocalIsDark.current) {
        Brush.verticalGradient(0f to Color(0xFF0B2219), 0.45f to Color(0xFF07150F), 1f to Color(0xFF040B08))
    } else {
        Brush.verticalGradient(listOf(colors.primaryContainer.copy(alpha = 0.55f), colors.background))
    }
}

@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.fillMaxSize().background(appBackground()), content = content)

/** The card every screen is made of. A thin light edge separates it from the dark background. */
@Composable
fun cardBorder(color: Color = MaterialTheme.colorScheme.outlineVariant) = BorderStroke(1.dp, color.copy(alpha = 0.7f))

@Composable
fun cardColor(): Color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = if (LocalIsDark.current) 0.92f else 1f)

/** Ring with a rounded end, used for the day's progress and the running task's time. */
@Composable
fun ProgressRing(
    progress: Float,
    size: Dp,
    stroke: Dp,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    track: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    animate: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val target = progress.coerceIn(0f, 1f)
    val shown by animateFloatAsState(target, if (animate) tween(700) else tween(0), label = "ring")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = stroke.toPx()
            val inset = width / 2
            val arc = Size(this.size.width - width, this.size.height - width)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(width))
            if (shown > 0f) {
                // A wider, faint arc under the line gives the soft glow of the reference design.
                drawArc(color.copy(alpha = 0.18f), -90f, 360f * shown, false, Offset(inset, inset), arc, style = Stroke(width * 2.2f, cap = StrokeCap.Round))
                drawArc(color, -90f, 360f * shown, false, Offset(inset, inset), arc, style = Stroke(width, cap = StrokeCap.Round))
            }
        }
        content()
    }
}

/** Main action of a screen, a rounded pill like the add buttons of the reference design. */
@Composable
fun PillButton(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp).semantics { contentDescription = text },
        shape = PillShape,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp))
        Text(text, Modifier.padding(start = 8.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall)
    }
}

/** Small rounded label with an icon, for a state or a mode. */
@Composable
fun Tag(text: String, container: Color, content: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Surface(modifier, color = container, contentColor = content, shape = PillShape) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Each mode keeps one colour everywhere: green flexible, amber medium, red strict. */
@Composable
fun modeColor(mode: com.tasklock.app.domain.CommitmentMode): Color = when (mode) {
    com.tasklock.app.domain.CommitmentMode.FLEXIBLE -> MaterialTheme.colorScheme.primary
    com.tasklock.app.domain.CommitmentMode.MODERATE -> Accent.Amber
    com.tasklock.app.domain.CommitmentMode.STRICT -> Accent.Danger
}

@Composable
fun ModeTag(mode: com.tasklock.app.domain.CommitmentMode, modifier: Modifier = Modifier) {
    val color = modeColor(mode)
    Tag(androidx.compose.ui.res.stringResource(mode.label), color.copy(alpha = 0.16f), color, modifier = modifier)
}

/** Number with a label under it, for the small figure cards. */
@Composable
fun Figure(value: String, label: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = color)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Round icon on a tinted disc, used before setting rows. */
@Composable
fun IconDisc(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Dp = 36.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(size * 0.55f), tint = tint) }
}

/** Thin bar with a rounded end, for levels and rates. */
@Composable
fun SlimBar(progress: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Box(modifier.fillMaxWidth().height(8.dp).clip(PillShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(8.dp).clip(PillShape).background(color))
    }
}
