package com.droiddeck.launcher.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * SCUF's PC controller dongle (Envision Pro and others on it) is a DirectInput pad. Android reads it through Generic.kl,
 * so its buttons arrive in HID order (X as BUTTON_C, Y as BUTTON_X, LB as BUTTON_Y, the SCUF button as SELECT...) and its
 * triggers on RX/RY. Measured on the dongle: `/root/scuf/` and the private briefs README.
 */
object ScufDongle {
    const val VENDOR = 0x2e95
    const val PRODUCT = 0x434e

    @JvmStatic
    fun matches(device: InputDevice?): Boolean = device != null && device.vendorId == VENDOR && device.productId == PRODUCT

    /** The Xbox-position key for the dongle's evdev button code, or KEYCODE_UNKNOWN to leave the key as it is. */
    internal fun key(scanCode: Int): Int = when (scanCode) {
        0x130 -> KeyEvent.KEYCODE_BUTTON_A
        0x131 -> KeyEvent.KEYCODE_BUTTON_B
        0x132 -> KeyEvent.KEYCODE_BUTTON_X
        0x133 -> KeyEvent.KEYCODE_BUTTON_Y
        0x134 -> KeyEvent.KEYCODE_BUTTON_L1
        0x135 -> KeyEvent.KEYCODE_BUTTON_R1
        0x136 -> KeyEvent.KEYCODE_BUTTON_SELECT
        0x137 -> KeyEvent.KEYCODE_BUTTON_START
        0x138 -> KeyEvent.KEYCODE_BUTTON_THUMBL
        0x139 -> KeyEvent.KEYCODE_BUTTON_THUMBR
        0x13a -> KeyEvent.KEYCODE_BUTTON_MODE
        else -> KeyEvent.KEYCODE_UNKNOWN
    }

    @JvmStatic
    fun normalize(event: KeyEvent): KeyEvent {
        if (!matches(event.device)) return event
        val code = key(event.scanCode)
        if (code == KeyEvent.KEYCODE_UNKNOWN || code == event.keyCode) return event
        return KeyEvent(event.downTime, event.eventTime, event.action, code, event.repeatCount, event.metaState,
            event.deviceId, event.scanCode, event.flags, event.source)
    }

    /**
     * The SCUF button after [normalize]. Other pads send their guide button as Home, which Android hands to the home app
     * (HomeActivity routes it to the Shelf or the session); this one sends a plain gamepad key, so the front end asks for
     * Home itself.
     */
    @JvmStatic
    fun isGuide(event: KeyEvent): Boolean = event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE && matches(event.device)

    /** The dongle's trigger pull from 0 to 1 (left on RX, right on RY), or 0 for any other device. */
    @JvmStatic
    fun trigger(event: MotionEvent, left: Boolean): Float {
        val device = event.device
        if (!matches(device)) return 0f
        val axis = if (left) MotionEvent.AXIS_RX else MotionEvent.AXIS_RY
        val range = device.getMotionRange(axis, event.source) ?: return 0f
        return pull(event.getAxisValue(axis), range.min, range.max)
    }

    internal fun pull(value: Float, min: Float, max: Float): Float =
        if (max > min) ((value - min) / (max - min)).coerceIn(0f, 1f) else 0f
}
