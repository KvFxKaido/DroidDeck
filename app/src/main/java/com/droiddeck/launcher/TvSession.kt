package com.droiddeck.launcher

import android.view.InputEvent

/**
 * Docked to a TV, who has it: the session whose activity is in front on the phone (or whose picture is kept on the TV
 * behind a phone app), or the front end. The front end is never stopped by such a session, so neither its lifecycle
 * nor `SessionState.running` says which one it is. Main thread only.
 */
internal object TvSession {
    private var owner: Any? = null
    private var leave: () -> Unit = {}
    private var takePad: (InputEvent) -> Boolean = { false }

    /** A session has the TV. It captures the mouse through its window on the phone, which a mouse pinned to the TV bypasses. */
    val holds: Boolean get() = owner != null

    /** [onHome] runs when Home asks for the front end on the TV instead of the session. */
    fun hold(session: Any, onPad: (InputEvent) -> Boolean = { false }, onHome: () -> Unit) {
        owner = session
        leave = onHome
        takePad = onPad
    }

    /** False when another session has taken over, as when a relaunched one starts before the old one is gone. */
    fun release(session: Any): Boolean {
        if (owner !== session) return false
        owner = null
        leave = {}
        takePad = { false }
        return true
    }

    /** A controller event that reached the front end on the TV, offered to the session: a pad can be pinned there. */
    fun padEvent(event: InputEvent): Boolean = takePad(event)

    fun homePressed() = leave()

    /** Whether a session whose activity stops leaves its picture on the TV. */
    fun keepsPicture(
        docked: Boolean,
        gameOnTv: Boolean,
        running: Boolean,
        ended: Boolean,
        closing: Boolean,
        leftForHome: Boolean,
    ): Boolean = docked && gameOnTv && running && !ended && !closing && !leftForHome
}
