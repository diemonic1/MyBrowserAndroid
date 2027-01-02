package com.lokal.browser.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import com.lokal.browser.web.Eco

/**
 * Animations of the whole app (docs/SPEC.md, 15; the times are those of the PC's Motion.cs): short, starting at once,
 * ending softly, never in the way of a tap. Take them from here, don't invent new times on the spot.
 * In the power saving mode there are none: everything is in its place at once.
 */
object Motion {
    const val SHOW = 170
    const val HIDE = 110
    /** Something big moves across the screen. */
    const val MOVE = 220
    /** A whole screen appears in its place. */
    const val FADE = 240
    private val ease = CubicBezierEasing(0.16f, 0.84f, 0.3f, 1f)

    /** Even from the beginning to the end: with [ease] most of it would pass in the first frames and look like a blink. */
    private val even = CubicBezierEasing(0.35f, 0f, 0.4f, 1f)

    private fun <T> timed(ms: Int, easing: Easing = ease): FiniteAnimationSpec<T> = if (Eco.isOn) snap() else tween(ms, easing = easing)

    fun <T> fade(): FiniteAnimationSpec<T> = timed(FADE, even)
    fun <T> show(): FiniteAnimationSpec<T> = timed(SHOW)
    fun <T> hide(): FiniteAnimationSpec<T> = timed(HIDE)
    fun <T> move(): FiniteAnimationSpec<T> = timed(MOVE)
    /** [move] after something it has to wait for. */
    fun <T> moveAfter(ms: Int): FiniteAnimationSpec<T> = if (Eco.isOn) snap(ms) else tween(MOVE, ms, ease)

    /** A layer over the screen: comes from a bit below. */
    val riseIn get() = fadeIn(show()) + slideInVertically(show()) { it / 16 }
    val riseOut get() = fadeOut(hide()) + slideOutVertically(hide()) { it / 16 }

    /** Between folders: a deeper one comes from the right, the way back is to the right. */
    fun folders(deeper: Boolean): ContentTransform =
        if (deeper) fadeIn(show()) + slideInHorizontally(show()) { it / 6 } togetherWith fadeOut(hide())
        else fadeIn(show()) + slideInHorizontally(show()) { -it / 12 } togetherWith fadeOut(hide()) + slideOutHorizontally(hide()) { it / 6 }

    /** A sheet from the bottom edge. */
    val sheetIn get() = slideInVertically(move()) { it }
    val sheetOut get() = slideOutVertically(timed(150)) { it }

    /**
     * Between screens. The page is drawn under all of them, so its own place here is empty. The upper screen moves,
     * the lower one just stands under it: nothing blinks.
     */
    fun AnimatedContentTransitionScope<Screen>.screens(): ContentTransform {
        val deeper = targetState.level > initialState.level
        val moving = if (deeper) targetState else initialState
        val change = if (deeper) moving.enter() togetherWith ExitTransition.KeepUntilTransitionsFinished
        else EnterTransition.None togetherWith moving.exit(targetState)
        return ContentTransform(change.targetContentEnter, change.initialContentExit, targetState.level.toFloat(), sizeTransform = null)
    }

    private val Screen.level get() = when (this) {
        Screen.Page -> 0
        Screen.Home -> 1
        Screen.Tabs -> 2
        Screen.Settings, Screen.Downloads, Screen.History, Screen.Bookmarks -> 3
        // The main screen's page of the settings opens it.
        Screen.EditButtons -> 5
        // Opened from the settings.
        else -> 4
    }

    private fun Screen.enter(): EnterTransition = when (this) {
        Screen.Page -> EnterTransition.None
        Screen.Home -> fadeIn(fade())
        Screen.Tabs -> fadeIn(show()) + scaleIn(show(), 0.94f)
        else -> fadeIn(show()) + slideInHorizontally(show()) { it / 6 }
    }

    /** Leaving the main screen or the tabs is going into a page: they come nearer and melt. */
    private fun Screen.exit(to: Screen): ExitTransition = when (this) {
        Screen.Page -> ExitTransition.None
        // To a new tab: the main screen, which lies under the tabs, shows through them.
        Screen.Home, Screen.Tabs -> if (to == Screen.Home) fadeOut(fade()) else fadeOut(timed(150)) + scaleOut(timed(150), 1.05f)
        else -> fadeOut(hide()) + slideOutHorizontally(hide()) { it / 6 }
    }
}

/** A button gives way under the finger. */
fun Modifier.pressScale(source: InteractionSource, to: Float = 0.9f): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) to else 1f, tween(if (pressed) 50 else 140), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Something that has just come: a card of a question, a page of an error. */
fun Modifier.appear(from: Float = 0.94f): Modifier = composed {
    val part = remember { Animatable(0f) }
    LaunchedEffect(Unit) { part.animateTo(1f, Motion.show()) }
    graphicsLayer {
        alpha = part.value
        scaleX = from + (1 - from) * part.value
        scaleY = scaleX
    }
}
