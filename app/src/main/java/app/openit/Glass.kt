package app.openit

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Liquid-glass surface: translucent tint, top light, thin rim. Same look as the calculator. */
fun Modifier.glass(shape: Shape, tint: Color = Color.White, alpha: Float = 0.09f): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(tint.copy(alpha = alpha * 1.7f), tint.copy(alpha = alpha))))
    .border(
        1.dp,
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.05f))),
        shape,
    )

/** Neutral grey background with slow drifting grey glows. */
@Composable
fun GreyBackground() {
    val t = rememberInfiniteTransition(label = "bg")
    val a = t.animateFloat(0f, 1f, infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    val b = t.animateFloat(0f, 1f, infiniteRepeatable(tween(25000, easing = LinearEasing), RepeatMode.Reverse), label = "b")
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0B0C0F), Color(0xFF17191D))))
    ) {
        Blob(Color(0xFF8A9099), Alignment.TopStart, (-160).dp, (-80).dp) {
            translationX = a.value * 220f
            translationY = b.value * 160f
        }
        Blob(Color(0xFF6B7078), Alignment.CenterEnd, 170.dp, 60.dp) {
            translationX = -b.value * 180f
            translationY = a.value * 220f
        }
        Blob(Color(0xFF9AA0A8), Alignment.BottomStart, (-120).dp, 140.dp) {
            translationX = b.value * 200f
            translationY = -a.value * 180f
        }
    }
}

@Composable
private fun BoxScope.Blob(c: Color, al: Alignment, x: Dp, y: Dp, layer: GraphicsLayerScope.() -> Unit) {
    Box(
        Modifier
            .align(al)
            .offset(x, y)
            .size(460.dp)
            .graphicsLayer(layer)
            .background(Brush.radialGradient(listOf(c.copy(alpha = 0.32f), Color.Transparent)))
    )
}
