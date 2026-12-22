package com.tasklock.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.tasklock.app.domain.DisciplineLevel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** One picture per level. Drawn in code for TaskLock, so there are no outside images and no licences. */
enum class GardenStage { SEEDLING, YOUNG_PLANT, STURDY_PLANT, YOUNG_TREE, LARGE_TREE, GARDEN }

val DisciplineLevel.stage: GardenStage
    get() = when (this) {
        DisciplineLevel.BEGINNER -> GardenStage.SEEDLING
        DisciplineLevel.CONSISTENT -> GardenStage.YOUNG_PLANT
        DisciplineLevel.DISCIPLINED -> GardenStage.STURDY_PLANT
        DisciplineLevel.ADVANCED -> GardenStage.YOUNG_TREE
        DisciplineLevel.ELITE -> GardenStage.LARGE_TREE
        DisciplineLevel.GARDENER -> GardenStage.GARDEN
    }

/** Low enough to read text on top of the picture. */
const val GARDEN_OPACITY = 0.25f

/**
 * The plant behind the dashboard. It takes no touches and is hidden from screen readers, which get a
 * description from the dashboard instead.
 *
 * [seenLevel] is the last level whose plant was shown, or -1. Only a higher level plays the growth
 * animation, once, and [onSeen] stores it. The level itself always comes from the earned points.
 */
@Composable
fun GardenBackdrop(level: DisciplineLevel, progress: Float, seenLevel: Int, height: Dp, modifier: Modifier = Modifier, onSeen: (Int) -> Unit) {
    val growth = remember { Animatable(1f) }
    var from by remember { mutableStateOf<GardenStage?>(null) }
    LaunchedEffect(level) {
        if (seenLevel == level.ordinal) return@LaunchedEffect
        // Stored first, so leaving the screen half way does not play it again.
        onSeen(level.ordinal)
        if (seenLevel in 0 until level.ordinal) {
            from = DisciplineLevel.entries[seenLevel].stage
            growth.snapTo(0f)
            growth.animateTo(1f, tween(1_600))
            from = null
        }
    }
    GardenPicture(level.stage, progress, height, modifier.graphicsLayer(alpha = GARDEN_OPACITY, compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        // The picture melts into the background at both sides, next to the navigation rail for example.
        drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.88f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }, from, growth.value)
}

/** The picture at full strength. [grown] runs from 0, the plant before, to 1. */
@Composable
fun GardenPicture(
    stage: GardenStage,
    progress: Float,
    height: Dp,
    modifier: Modifier = Modifier,
    before: GardenStage? = null,
    grown: Float = 1f,
) {
    val dark = LocalIsDark.current
    val plant = remember(stage) { GardenArt.plant(stage) }
    val old = remember(before) { before?.let(GardenArt::plant) }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val scale = minOf(size.width / GardenArt.WIDTH, size.height / GardenArt.HEIGHT)
        withTransform({
            translate((size.width - GardenArt.WIDTH * scale) / 2, size.height - GardenArt.HEIGHT * scale)
            scale(scale, scale, Offset.Zero)
        }) {
            ground(dark, size.width / scale)
            old?.let { drawPlant(it, dark, 1f, 1f - grown) }
            // Between two levels the plant still grows a little.
            drawPlant(plant, dark, (0.9f + 0.1f * progress.coerceIn(0f, 1f)) * (0.8f + 0.2f * grown), grown)
        }
    }
}

private fun DrawScope.ground(dark: Boolean, width: Float) {
    val left = GardenArt.WIDTH / 2 - width / 2
    val right = GardenArt.WIDTH / 2 + width / 2
    val hill = Path().apply {
        moveTo(left, 266f)
        quadraticTo(GardenArt.WIDTH / 2, 236f, right, 266f)
        lineTo(right, GardenArt.HEIGHT)
        lineTo(left, GardenArt.HEIGHT)
        close()
    }
    val color = Tone.GROUND.color(dark)
    // Fades out, so the picture has no lower edge.
    drawPath(hill, Brush.verticalGradient(listOf(color, color.copy(alpha = 0f)), 246f, GardenArt.HEIGHT))
}

private fun DrawScope.drawPlant(pieces: List<Piece>, dark: Boolean, scale: Float, alpha: Float) {
    if (alpha <= 0f) return
    withTransform({ scale(scale, scale, Offset(GardenArt.WIDTH / 2, GardenArt.GROUND)) }) {
        pieces.forEach { piece ->
            val color = piece.tone.color(dark)
            if (piece.stroke > 0) {
                drawPath(piece.path, color, alpha, Stroke(piece.stroke, cap = StrokeCap.Round))
            } else {
                drawPath(piece.path, color, alpha)
            }
        }
    }
}

internal enum class Tone(private val light: Long, private val dark: Long) {
    GROUND(0xFF7E9A5B, 0xFF5E7A48),
    SOIL(0xFF6B4A2E, 0xFF8A6443),
    BARK(0xFF6E4B30, 0xFF94704F),
    BARK_LIGHT(0xFF94704F, 0xFFB8926B),
    STEM(0xFF4F7D3A, 0xFF7FB069),
    LEAF_DEEP(0xFF2C5B34, 0xFF3F7A48),
    LEAF(0xFF44803F, 0xFF62A35B),
    LEAF_LIGHT(0xFF7CAF55, 0xFF9CCB76),
    BLOSSOM(0xFFC9705A, 0xFFE39A84),
    SUN(0xFFD9A441, 0xFFF0C56B),
    BIRD(0xFF3D5A6C, 0xFF9DBFD1),
    ;

    fun color(isDark: Boolean) = Color(if (isDark) dark else light)
}

internal class Piece(val path: Path, val tone: Tone, val stroke: Float = 0f)

/** The shapes of every stage on a board of 400 by 300, always the same because the randomness is fixed. */
internal object GardenArt {
    const val WIDTH = 400f
    const val HEIGHT = 300f
    const val GROUND = 252f

    fun plant(stage: GardenStage): List<Piece> = Sketch().apply {
        when (stage) {
            GardenStage.SEEDLING -> seedling()
            GardenStage.YOUNG_PLANT -> youngPlant()
            GardenStage.STURDY_PLANT -> sturdyPlant()
            GardenStage.YOUNG_TREE -> youngTree()
            GardenStage.LARGE_TREE -> largeTree()
            GardenStage.GARDEN -> garden()
        }
    }.pieces

    private fun Sketch.seedling() {
        soil(34f)
        limb(200f, 252f, 207f, 232f, 200f, 208f, 5f, 3f, Tone.STEM)
        leaf(200f, 210f, -32f, 36f, 15f, Tone.LEAF)
        leaf(200f, 210f, -150f, 33f, 14f, Tone.LEAF_LIGHT)
        leaf(200f, 209f, -84f, 15f, 6f, Tone.LEAF_LIGHT)
    }

    private fun Sketch.youngPlant() {
        soil(42f)
        limb(200f, 252f, 209f, 210f, 200f, 158f, 6.5f, 3f, Tone.STEM)
        leaf(204f, 224f, -18f, 44f, 18f, Tone.LEAF_DEEP)
        leaf(204f, 218f, -164f, 46f, 18f, Tone.LEAF)
        leaf(204f, 194f, -34f, 42f, 17f, Tone.LEAF)
        leaf(203f, 188f, -148f, 40f, 16f, Tone.LEAF_LIGHT)
        leaf(201f, 168f, -48f, 32f, 13f, Tone.LEAF_LIGHT)
        leaf(201f, 165f, -128f, 31f, 12f, Tone.LEAF)
        leaf(200f, 160f, -88f, 24f, 9f, Tone.LEAF_LIGHT)
    }

    private fun Sketch.sturdyPlant() {
        soil(50f)
        limb(200f, 253f, 192f, 190f, 201f, 112f, 10f, 4f, Tone.STEM)
        val branches = listOf(
            Triple(222f, 1, 56f), Triple(206f, -1, 60f), Triple(182f, 1, 58f), Triple(166f, -1, 52f), Triple(146f, 1, 42f), Triple(132f, -1, 38f),
        )
        branches.forEachIndexed { index, (y, side, length) ->
            val endX = 198f + side * length
            val endY = y - length * 0.62f
            limb(197f, y, 198f + side * length * 0.6f, y - length * 0.12f, endX, endY, 4f, 2f, Tone.STEM)
            val tones = if (index % 2 == 0) listOf(Tone.LEAF_DEEP, Tone.LEAF, Tone.LEAF_LIGHT) else listOf(Tone.LEAF, Tone.LEAF_LIGHT, Tone.LEAF)
            val out = if (side > 0) -38f else -142f
            leaf(198f + side * length * 0.5f, y - length * 0.2f, if (side > 0) 12f else 168f, 28f, 13f, tones[0])
            leaf(198f + side * length * 0.72f, y - length * 0.36f, out - side * 48f, 27f, 12f, tones[1])
            leaf(endX, endY, out, 34f, 15f, tones[2])
            leaf(endX, endY, out + side * 46f, 27f, 12f, tones[1])
        }
        leaf(201f, 116f, -58f, 34f, 14f, Tone.LEAF_LIGHT)
        leaf(201f, 116f, -124f, 32f, 13f, Tone.LEAF)
        leaf(201f, 114f, -90f, 34f, 13f, Tone.LEAF_LIGHT)
    }

    private fun Sketch.youngTree() {
        limb(200f, 256f, 194f, 205f, 201f, 130f, 19f, 7f, Tone.BARK)
        limb(198f, 188f, 214f, 166f, 236f, 148f, 7f, 3f, Tone.BARK)
        limb(198f, 176f, 182f, 158f, 164f, 144f, 7f, 3f, Tone.BARK)
        limb(196f, 248f, 193f, 205f, 199f, 160f, 4f, 2f, Tone.BARK_LIGHT)
        canopy(
            listOf(
                Triple(160f, 136f, 30f), Triple(241f, 138f, 30f), Triple(182f, 110f, 34f), Triple(222f, 108f, 34f), Triple(201f, 130f, 33f), Triple(202f, 82f, 28f),
            ),
            leaves = 30, size = 13f, seed = 4,
        )
        tufts(listOf(150f, 252f), 5)
    }

    private fun Sketch.largeTree() {
        tree(1f)
        tufts(listOf(118f, 152f, 250f, 288f), 6)
    }

    private fun Sketch.tree(scale: Float) {
        fun x(value: Float) = 200f + (value - 200f) * scale
        fun y(value: Float) = 256f + (value - 256f) * scale
        fun branch(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, w0: Float, w1: Float, tone: Tone) =
            limb(x(x0), y(y0), x(cx), y(cy), x(x1), y(y1), w0 * scale, w1 * scale, tone)
        branch(190f, 244f, 172f, 252f, 154f, 259f, 12f, 2f, Tone.BARK)
        branch(211f, 244f, 230f, 252f, 248f, 259f, 12f, 2f, Tone.BARK)
        branch(200f, 258f, 193f, 200f, 201f, 112f, 34f, 10f, Tone.BARK)
        branch(200f, 190f, 226f, 160f, 264f, 140f, 13f, 4f, Tone.BARK)
        branch(198f, 178f, 172f, 150f, 134f, 134f, 13f, 4f, Tone.BARK)
        branch(201f, 150f, 216f, 120f, 236f, 98f, 8f, 3f, Tone.BARK)
        branch(194f, 250f, 188f, 205f, 197f, 160f, 5f, 2f, Tone.BARK_LIGHT)
        branch(206f, 246f, 202f, 210f, 205f, 176f, 3f, 1.5f, Tone.BARK_LIGHT)
        canopy(
            listOf(
                Triple(122f, 136f, 32f), Triple(279f, 140f, 32f), Triple(150f, 108f, 38f), Triple(252f, 108f, 38f), Triple(168f, 146f, 30f),
                Triple(236f, 148f, 30f), Triple(201f, 124f, 40f), Triple(178f, 74f, 36f), Triple(226f, 76f, 36f), Triple(202f, 52f, 30f),
            ).map { (cx, cy, r) -> Triple(x(cx), y(cy), r * scale) },
            leaves = 40, size = 13f * scale, seed = 5,
        )
    }

    private fun Sketch.garden() {
        tufts(listOf(-130f, -84f, -36f, 4f, 34f, 366f, 398f, 440f, 486f, 530f), 7)
        tree(1.04f)
        bush(86f, 254f, 1f, 11)
        bush(322f, 255f, 1.15f, 12)
        bush(-70f, 264f, 0.9f, 13)
        bush(470f, 264f, 0.95f, 14)
        tufts(listOf(52f, 124f, 146f, 168f, 238f, 262f, 284f, 356f), 7)
        flower(58f, 258f, 24f, Tone.BLOSSOM)
        flower(132f, 260f, 20f, Tone.SUN)
        flower(150f, 264f, 26f, Tone.BLOSSOM)
        flower(268f, 262f, 24f, Tone.BLOSSOM)
        flower(290f, 264f, 18f, Tone.SUN)
        flower(362f, 262f, 25f, Tone.SUN)
        flower(16f, 264f, 22f, Tone.SUN)
        flower(392f, 266f, 22f, Tone.BLOSSOM)
        // Two birds rest on the outer branches and on the ground, three fly.
        restingBird(304f, 166f, -1f)
        limb(262f, 146f, 288f, 166f, 322f, 172f, 5f, 2f, Tone.BARK)
        restingBird(226f, 250f, 1f)
        flyingBird(58f, 74f, 15f)
        flyingBird(88f, 50f, 11f)
        flyingBird(344f, 58f, 14f)
    }

    private fun Sketch.soil(radius: Float) = oval(200f, GROUND + 4f, radius, 9f, Tone.SOIL)
}

private class Sketch {
    val pieces = mutableListOf<Piece>()

    fun oval(cx: Float, cy: Float, rx: Float, ry: Float, tone: Tone) {
        pieces += Piece(Path().apply { addOval(Rect(cx - rx, cy - ry, cx + rx, cy + ry)) }, tone)
    }

    private fun Path.addLeaf(x: Float, y: Float, degrees: Float, length: Float, width: Float) {
        val angle = degrees * PI.toFloat() / 180
        val (dx, dy) = cos(angle) to sin(angle)
        val tipX = x + dx * length
        val tipY = y + dy * length
        val midX = x + dx * length * 0.45f
        val midY = y + dy * length * 0.45f
        moveTo(x, y)
        quadraticTo(midX - dy * width, midY + dx * width, tipX, tipY)
        quadraticTo(midX + dy * width, midY - dx * width, x, y)
        close()
    }

    /** A leaf with its middle vein. Degrees as on screen: 0 is right, -90 is up. */
    fun leaf(x: Float, y: Float, degrees: Float, length: Float, width: Float, tone: Tone) {
        pieces += Piece(Path().apply { addLeaf(x, y, degrees, length, width) }, tone)
        val angle = degrees * PI.toFloat() / 180
        val vein = Path().apply {
            moveTo(x, y)
            lineTo(x + cos(angle) * length * 0.8f, y + sin(angle) * length * 0.8f)
        }
        pieces += Piece(vein, if (tone == Tone.LEAF_LIGHT) Tone.LEAF else Tone.LEAF_LIGHT, 0.9f)
    }

    /** A curved stem or branch that gets thinner towards its end. */
    fun limb(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, from: Float, to: Float, tone: Tone) {
        val left = mutableListOf<Offset>()
        val right = mutableListOf<Offset>()
        for (step in 0..STEPS) {
            val t = step / STEPS.toFloat()
            val s = 1 - t
            val x = s * s * x0 + 2 * s * t * cx + t * t * x1
            val y = s * s * y0 + 2 * s * t * cy + t * t * y1
            val dx = 2 * s * (cx - x0) + 2 * t * (x1 - cx)
            val dy = 2 * s * (cy - y0) + 2 * t * (y1 - cy)
            val half = (from + (to - from) * t) / 2 / hypot(dx, dy).coerceAtLeast(0.01f)
            left += Offset(x - dy * half, y + dx * half)
            right += Offset(x + dy * half, y - dx * half)
        }
        val path = Path().apply {
            moveTo(left[0].x, left[0].y)
            left.drop(1).forEach { lineTo(it.x, it.y) }
            right.asReversed().forEach { lineTo(it.x, it.y) }
            close()
        }
        pieces += Piece(path, tone)
    }

    /** Dark masses first, then leaves that get lighter towards the top left, where the light comes from. */
    fun canopy(clusters: List<Triple<Float, Float, Float>>, leaves: Int, size: Float, seed: Int) {
        val random = Random(seed)
        clusters.forEach { (cx, cy, r) -> oval(cx, cy, r, r * 0.92f, Tone.LEAF_DEEP) }
        clusters.forEach { (cx, cy, r) -> oval(cx - r * 0.1f, cy - r * 0.14f, r * 0.78f, r * 0.7f, Tone.LEAF) }
        val paths = listOf(Tone.LEAF_DEEP, Tone.LEAF, Tone.LEAF_LIGHT).associateWith { Path() }
        clusters.forEach { (cx, cy, r) ->
            repeat(leaves) {
                val angle = random.nextFloat() * 2 * PI.toFloat()
                val distance = r * (0.35f + 0.65f * random.nextFloat())
                val dx = cos(angle) * distance
                val dy = sin(angle) * distance * 0.92f
                val light = -(dx * 0.4f + dy) / r + (random.nextFloat() - 0.5f) * 0.7f
                val tone = if (light > 0.35f) Tone.LEAF_LIGHT else if (light > -0.3f) Tone.LEAF else Tone.LEAF_DEEP
                val outward = angle * 180 / PI.toFloat() + (random.nextFloat() - 0.5f) * 90
                paths.getValue(tone).addLeaf(cx + dx, cy + dy, outward, size * (0.75f + random.nextFloat() * 0.5f), size * 0.42f)
            }
        }
        paths.forEach { (tone, path) -> pieces += Piece(path, tone) }
    }

    fun bush(x: Float, y: Float, scale: Float, seed: Int) = canopy(
        listOf(
            Triple(x - 22 * scale, y - 12 * scale, 17 * scale), Triple(x + 22 * scale, y - 12 * scale, 17 * scale), Triple(x, y - 20 * scale, 22 * scale),
        ),
        leaves = 22, size = 10f * scale, seed = seed,
    )

    /** Short grass in small groups. */
    fun tufts(places: List<Float>, blades: Int) {
        val random = Random(places.size * 31 + blades)
        val front = Path()
        val back = Path()
        places.forEach { x ->
            // Follows the hill: lower towards the sides.
            val y = GardenArt.GROUND + 3 + (x - 200) * (x - 200) * 0.00012f
            repeat(blades) { blade ->
                val foot = x + (blade - blades / 2f) * 3.4f
                val height = 10 + random.nextFloat() * 10
                val lean = (blade - blades / 2f) * 2.4f + random.nextFloat() * 3
                (if (blade % 2 == 0) front else back).apply {
                    moveTo(foot - 1.4f, y)
                    quadraticTo(foot, y - height * 0.6f, foot + lean, y - height)
                    quadraticTo(foot + 1.6f, y - height * 0.5f, foot + 1.4f, y)
                    close()
                }
            }
        }
        pieces += Piece(back, Tone.LEAF_DEEP)
        pieces += Piece(front, Tone.LEAF)
    }

    fun flower(x: Float, y: Float, height: Float, tone: Tone) {
        limb(x, y, x + 2, y - height / 2, x, y - height, 2f, 1.4f, Tone.STEM)
        leaf(x, y - height * 0.35f, -35f, 10f, 4f, Tone.LEAF)
        val petals = Path()
        repeat(6) { petals.addLeaf(x, y - height, it * 60f, 8.5f, 4f) }
        pieces += Piece(petals, tone)
        oval(x, y - height, 2.4f, 2.4f, if (tone == Tone.SUN) Tone.BARK else Tone.SUN)
    }

    /** [side] is 1 when it looks right, -1 when it looks left. */
    fun restingBird(x: Float, y: Float, side: Float) {
        val body = Path().apply {
            moveTo(x - side * 15, y + 1)
            quadraticTo(x - side * 4, y - 9, x + side * 5, y - 10)
            quadraticTo(x + side * 13, y - 6, x + side * 6, y + 3)
            quadraticTo(x - side * 2, y + 6, x - side * 15, y + 1)
            close()
        }
        pieces += Piece(body, Tone.BIRD)
        oval(x + side * 8, y - 9, 4.6f, 4.4f, Tone.BIRD)
        val beak = Path().apply {
            moveTo(x + side * 12, y - 11)
            lineTo(x + side * 17, y - 8.5f)
            lineTo(x + side * 12, y - 7)
            close()
        }
        pieces += Piece(beak, Tone.SUN)
    }

    fun flyingBird(x: Float, y: Float, span: Float) {
        val wings = Path().apply {
            moveTo(x - span, y - span * 0.35f)
            quadraticTo(x - span * 0.4f, y - span * 0.75f, x, y)
            quadraticTo(x + span * 0.4f, y - span * 0.75f, x + span, y - span * 0.35f)
            quadraticTo(x + span * 0.4f, y - span * 0.35f, x, y + span * 0.28f)
            quadraticTo(x - span * 0.4f, y - span * 0.35f, x - span, y - span * 0.35f)
            close()
        }
        pieces += Piece(wings, Tone.BIRD)
    }

    private companion object {
        const val STEPS = 14
    }
}
