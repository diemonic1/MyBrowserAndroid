package com.lokal.browser.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lokal.browser.web.Eco
import kotlin.math.ceil

/**
 * Slightly frosted glass at the bottom of a screen: what is drawn by [behind] shows through it a bit blurred, moving along. The blur works on a copy
 * [SMALLER] times smaller, so it costs little. Before Android 12 there is no such blur, and in the power saving mode it is not wanted: the glass is just dark.
 */
class Glass internal constructor(private val scene: GraphicsLayer, private val small: GraphicsLayer) {
    /** What the glass lies over; as big as the screen. */
    fun behind(): Modifier = if (!blurs) Modifier else Modifier.drawWithContent {
        scene.record { this@drawWithContent.drawContent() }
        drawLayer(scene)
    }

    /** The glass itself, at the bottom edge. [shade] — how dark it is, 0–1; [moves] reads what moves behind it. */
    fun pane(shade: () -> Float, moves: () -> Unit): Modifier = Modifier.drawBehind {
        if (!blurs) return@drawBehind drawRect(Tint.copy(alpha = 0.72f))
        moves()
        val up = scene.size.height - size.height
        val radius = RADIUS.toPx() / SMALLER
        small.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
        small.record(IntSize(ceil(size.width / SMALLER).toInt(), ceil(size.height / SMALLER).toInt())) {
            scale(1f / SMALLER, Offset.Zero) { translate(top = -up) { drawLayer(scene) } }
        }
        clipRect { scale(SMALLER, Offset.Zero) { drawLayer(small) } }
        drawRect(Tint.copy(alpha = shade()))
    }

    private companion object {
        val blurs get() = Build.VERSION.SDK_INT >= 31 && !Eco.isOn
        const val SMALLER = 2f
        val RADIUS = 6.dp
        val Tint = Color(0xFF14171A)
    }
}

@Composable
fun rememberGlass(): Glass {
    val scene = rememberGraphicsLayer()
    val small = rememberGraphicsLayer()
    return remember { Glass(scene, small) }
}
