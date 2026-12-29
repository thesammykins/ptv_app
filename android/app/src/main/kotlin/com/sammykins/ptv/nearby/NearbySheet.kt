package com.sammykins.ptv.nearby

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ROUND
import com.sammykins.ptv.ui.arrives
import com.sammykins.ptv.ui.ground
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

enum class Height { Full, Half, Low }

/** Distance from the top of the safe area to the sheet, in pixels. The dock and any trip in progress stay put. */
@Composable
fun rememberNearbySheet(bar: Dp, detail: Boolean = false): AnchoredDraggableState<Height> {
    val state = rememberSaveable(saver = AnchoredDraggableState.Saver<Height>()) { AnchoredDraggableState(Height.Half) }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val room = LocalWindowInfo.current.containerDpSize.height - insets.calculateTopPadding() - insets.calculateBottomPadding()
    val anchors = with(LocalDensity.current) {
        DraggableAnchors {
            Height.Full at (if (detail) 68.dp else TOP).toPx()
            Height.Half at (room * if (detail) 0.42f else 0.5f).toPx()
            Height.Low at (room - if (detail) 176.dp else 104.dp + bar).toPx()
        }
    }
    if (state.anchors != anchors) state.updateAnchors(anchors, state.settledValue)
    return state
}

/** Drag anywhere until the list fills the screen. Then the list scrolls and the handle still moves the sheet. */
@Composable
fun NearbySheet(
    sheet: AnchoredDraggableState<Height>?,
    detail: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (sheet == null) {
        Column(Modifier.fillMaxSize().padding(top = if (detail) 68.dp else 10.dp)) { content() }
        return
    }
    val scope = rememberCoroutineScope()
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val fling = AnchoredDraggableDefaults.flingBehavior(sheet, animationSpec = spring)
    val height = sheet.settledValue
    fun move(to: Height): Boolean {
        scope.launch { sheet.animateTo(to, spring) }
        return true
    }
    Column(
        Modifier.fillMaxSize().padding(top = if (detail) 68.dp else TOP).offset { IntOffset(0, (sheet.requireOffset() - sheet.anchors.positionOf(Height.Full)).roundToInt()) }
            .background(MaterialTheme.colorScheme.ground, RoundedCornerShape(topStart = ROUND, topEnd = ROUND))
            .anchoredDraggable(sheet, Orientation.Vertical, flingBehavior = fling),
    ) {
        Box(
            Modifier.fillMaxWidth().height(20.dp).arrives().semantics {
                contentDescription = if (detail) "Vehicles and stops" else "Nearby lines"
                if (height != Height.Full) expand { move(if (height == Height.Low) Height.Half else Height.Full) }
                if (height != Height.Low) collapse { move(if (height == Height.Full) Height.Half else Height.Low) }
            }.clickable(interactionSource = null, indication = null) { move(if (height == Height.Half) Height.Full else Height.Half) },
            Alignment.Center,
        ) {
            Box(Modifier.size(36.dp, 4.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f), CircleShape))
        }
        val open by remember(sheet) { derivedStateOf { sheet.requireOffset() < sheet.anchors.positionOf(Height.Low) } }
        if (detail) {
            content()
        } else if (open) {
            Column(Modifier.graphicsLayer { alpha = ((sheet.anchors.positionOf(Height.Low) - sheet.requireOffset()) / 64.dp.toPx()).coerceIn(0f, 1f) }) { content() }
        }
    }
}

private val TOP = 12.dp
