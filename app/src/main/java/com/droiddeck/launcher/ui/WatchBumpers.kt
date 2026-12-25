package com.droiddeck.launcher.ui

import android.content.Context
import android.view.KeyEvent
import com.droiddeck.launcher.TvOutput
import com.droiddeck.launcher.input.PadBridge
import com.droiddeck.launcher.session.SessionState

/**
 * Docked, the Shelf's Watch page is another app, and LB and RB turn away from it as from any other page. The keys come
 * from the shortcuts companion, which hears them whatever is in front, and are kept from the app.
 */
internal object WatchBumpers {
    class Page(val app: String, val turnTo: (ShelfPage) -> Unit)

    /** The composed Shelf's Watch page; null without a Shelf to come back to. */
    var page: Page? = null
    private val held = HashSet<Pair<Int, Int>>()

    fun target(keyCode: Int): ShelfPage? = when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_L1 -> ShelfPage.WATCH.turn(-1, ShelfPage.entries.size)
        KeyEvent.KEYCODE_BUTTON_R1 -> ShelfPage.WATCH.turn(1, ShelfPage.entries.size)
        else -> null
    }

    fun onKeyEvent(context: Context, event: KeyEvent): Boolean {
        val target = target(event.keyCode) ?: return false
        val key = event.deviceId to event.keyCode
        if (event.action == KeyEvent.ACTION_UP) return held.remove(key)
        if (event.repeatCount > 0) return key in held
        held -= key
        val watch = page ?: return false
        if (CompanionQuit.app?.packageName != watch.app || SessionState.running || !TvOutput.docked(context)) return false
        if (!PadBridge.isControllerKeyEvent(event)) return false
        held += key
        TvOutput.log(context, "Shelf: ${KeyEvent.keyCodeToString(event.keyCode)} in ${watch.app} turns to $target")
        watch.turnTo(target)
        CompanionQuit.showFrontEnd(context.applicationContext)
        return true
    }
}
