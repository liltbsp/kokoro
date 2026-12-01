package com.themerchdept.kokoro

import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/** Turns gamepad / keyboard / hat / stick input from either screen into [Act]s. */
object Input {
    private val handler = Handler(Looper.getMainLooper())
    private var held: Act? = null
    private val repeatable = setOf(Act.UP, Act.DOWN, Act.LEFT, Act.RIGHT, Act.L1, Act.R1)

    private val repeater = object : Runnable {
        override fun run() {
            val h = held ?: return
            AppState.act(h)
            handler.postDelayed(this, 85)
        }
    }

    private fun map(code: Int): Act? {
        val n = Store.settings.nintendo
        return when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> Act.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> Act.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> Act.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> Act.RIGHT
            KeyEvent.KEYCODE_BUTTON_A -> if (n) Act.B else Act.A
            KeyEvent.KEYCODE_BUTTON_B -> if (n) Act.A else Act.B
            KeyEvent.KEYCODE_BUTTON_X -> if (n) Act.Y else Act.X
            KeyEvent.KEYCODE_BUTTON_Y -> if (n) Act.X else Act.Y
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Act.A
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> Act.B
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> Act.L1
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN -> Act.R1
            KeyEvent.KEYCODE_BUTTON_L2 -> Act.L2
            KeyEvent.KEYCODE_BUTTON_R2 -> Act.R2
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> Act.START
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_TAB -> Act.SELECT
            else -> null
        }
    }

    fun onKey(e: KeyEvent): Boolean {
        val act = map(e.keyCode)
        if (act == null) {
            // Physical keyboard typing on the search page.
            if (AppState.page == Page.Search && e.action == KeyEvent.ACTION_DOWN && AppState.booted) {
                val c = e.unicodeChar
                if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c == ' '.code) {
                    SearchPage.type(c.toChar().uppercaseChar().toString())
                    return true
                }
                if (e.keyCode == KeyEvent.KEYCODE_DEL) {
                    SearchPage.del()
                    return true
                }
            }
            return false
        }
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (e.repeatCount == 0 || act in repeatable) AppState.act(act)
        }
        return true
    }

    fun onMotion(e: MotionEvent): Boolean {
        val joystick = (e.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!joystick || e.action != MotionEvent.ACTION_MOVE) return false
        val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val sx = e.getAxisValue(MotionEvent.AXIS_X)
        val sy = e.getAxisValue(MotionEvent.AXIS_Y)
        val x = if (abs(hx) > 0.5f) hx else if (abs(sx) > 0.6f) sx else 0f
        val y = if (abs(hy) > 0.5f) hy else if (abs(sy) > 0.6f) sy else 0f
        val dir = when {
            y < -0.5f -> Act.UP
            y > 0.5f -> Act.DOWN
            x < -0.5f -> Act.LEFT
            x > 0.5f -> Act.RIGHT
            else -> null
        }
        if (dir != held) {
            held = dir
            handler.removeCallbacks(repeater)
            if (dir != null) {
                AppState.act(dir)
                handler.postDelayed(repeater, 380)
            }
        }
        return true
    }
}
