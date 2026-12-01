package com.themerchdept.kokoro

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * Sort mode: long-press (or L2) on a tile/row picks it up. Move it with the d-pad or by dragging,
 * tap a spot to drop it there, A/B/L2 to finish. Orders are saved per list in [Store.orders].
 */
object Sorter {
    var key by mutableStateOf<String?>(null)
        private set
    private var cursorKey = ""
    private var cols = 1
    private var ids: List<String> = emptyList()
    var drag by mutableStateOf(Offset.Zero)

    val active: Boolean get() = key != null

    fun isHeld(cursor: String, index: Int) = active && cursorKey == cursor && AppState.cursor(cursor) == index

    fun start(orderKey: String, cursor: String, items: List<String>, columns: Int, index: Int) {
        if (items.isEmpty()) return
        key = orderKey
        cursorKey = cursor
        ids = items
        cols = columns
        drag = Offset.Zero
        AppState.setCursor(cursor, index.coerceIn(0, items.lastIndex))
        Sfx.play(Sfx.S.SELECT)
        AppState.toast("SORTING · D-PAD OR DRAG TO MOVE · A TO DROP")
    }

    fun moveTo(target: Int) {
        val k = key ?: return
        val i = AppState.cursor(cursorKey).coerceIn(0, ids.lastIndex)
        val t = target.coerceIn(0, ids.lastIndex)
        if (t == i) return
        val m = ids.toMutableList()
        val x = m.removeAt(i)
        m.add(t, x)
        ids = m
        Store.setOrder(k, m)
        AppState.setCursor(cursorKey, t)
        Sfx.play(Sfx.S.NAV)
    }

    fun onAct(a: Act) {
        val i = AppState.cursor(cursorKey)
        when (a) {
            Act.LEFT -> if (cols > 1) moveTo(i - 1) else moveTo(i - 1)
            Act.RIGHT -> moveTo(i + 1)
            Act.UP -> if (i - cols >= 0) moveTo(i - cols)
            Act.DOWN -> if (i + cols <= ids.lastIndex) moveTo(i + cols)
            Act.L1 -> moveTo(i - cols * 3)
            Act.R1 -> moveTo(i + cols * 3)
            Act.A, Act.B, Act.L2, Act.START -> end()
            else -> {}
        }
    }

    fun end() {
        if (!active) return
        key = null
        drag = Offset.Zero
        Sfx.play(Sfx.S.FAVE)
        AppState.toast("ORDER SAVED")
    }

    fun dropDrag(cellW: Float, cellH: Float) {
        if (!active) return
        val d = drag
        drag = Offset.Zero
        val dx = if (cols > 1 && cellW > 0f) (d.x / cellW).roundToInt() else 0
        val dy = if (cellH > 0f) (d.y / cellH).roundToInt() else 0
        moveTo(AppState.cursor(cursorKey) + dx + dy * cols)
    }
}

/**
 * Tap to open, long-press to start sorting, drag while sorting to move.
 * While sorting, tapping another spot drops the held item there.
 */
fun Modifier.sortable(index: Int, held: Boolean, start: () -> Unit, onTap: () -> Unit): Modifier = this.composed {
    val size = remember { mutableStateOf(IntSize.Zero) }
    val tapCb = rememberUpdatedState(onTap)
    val startCb = rememberUpdatedState(start)
    Modifier
        .onSizeChanged { size.value = it }
        .graphicsLayer {
            if (held) {
                translationX = Sorter.drag.x
                translationY = Sorter.drag.y
                scaleX = 1.07f
                scaleY = 1.07f
                rotationZ = -2f
            }
        }
        .pointerInput(index) {
            detectDragGesturesAfterLongPress(
                onDragStart = { if (!Sorter.active) startCb.value() },
                onDrag = { change, amount ->
                    change.consume()
                    Sorter.drag = Sorter.drag + amount
                },
                onDragEnd = { Sorter.dropDrag(size.value.width * 1.08f, size.value.height * 1.12f) },
                onDragCancel = { Sorter.drag = Offset.Zero },
            )
        }
        .pointerInput(index) {
            detectTapGestures(
                onLongPress = { if (!Sorter.active) startCb.value() },
                onTap = { if (Sorter.active) Sorter.moveTo(index) else tapCb.value() },
            )
        }
}
