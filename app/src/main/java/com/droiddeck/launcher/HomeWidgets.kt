package com.droiddeck.launcher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.SizeF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.drawable.toBitmap
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.roundToInt

object HomeWidgets {
    data class Placed(
        val id: Int, val widthDp: Int, val heightDp: Int, val x: Float? = null, val y: Float? = null,
        val minCanvasWidth: Int = 0, val minCanvasHeight: Int = 0, val hidden: Boolean = false,
    )

    enum class BuiltIn(val id: Int, val width: Int, val height: Int = 144) {
        SOUNDTRACK(-1, 300), DOWNLOADS(-2, 212), SYSTEM(-3, 236), CLOCK(-4, 300, 220),
        LAST_PLAYED(-5, 460, 156), SEARCH(-6, 300, 76);

        fun placed() = Placed(id, width, height)

        companion object {
            val initial = listOf(SOUNDTRACK, DOWNLOADS, SYSTEM)
        }
    }

    enum class Layout(val key: String) {
        PORTRAIT("dashboard_widgets"), LANDSCAPE("dashboard_widgets_landscape"), TV("dashboard_widgets_tv"),
    }

    data class Provider(
        val info: AppWidgetProviderInfo,
        val label: String,
        val appLabel: String,
        val preview: Bitmap?,
        val widthDp: Int,
        val heightDp: Int,
    )

    private const val HOST_ID = 0x0DDE
    private const val PREFS = "home_launcher"
    private const val KEY = "widgets"
    private const val REQUEST_BIND = 0x0DD1
    private const val REQUEST_CONFIGURE = 0x0DD2
    private const val REQUEST_RECONFIGURE = 0x0DD3
    const val MIN_WIDTH_DP = 96
    const val MIN_HEIGHT_DP = 56

    var widgets by mutableStateOf<List<Placed>>(emptyList())
        private set
    var dashboard by mutableStateOf<List<Placed>>(emptyList())
        private set
    private val arranged = mutableStateMapOf<Layout, List<Placed>>()
    fun dashboard(layout: Layout) = arranged[layout] ?: dashboard
    fun visible(layout: Layout) = dashboard(layout).filterNot { it.hidden }

    private val undo = mutableStateMapOf<Layout, List<Placed>>()
    var locked by mutableStateOf(false)
        private set
    var guides by mutableStateOf(true)
        private set

    fun lockLayout(context: Context, value: Boolean) {
        locked = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("dashboard_locked", value).apply()
    }

    fun showGuides(context: Context, value: Boolean) {
        guides = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("dashboard_guides", value).apply()
    }

    fun canUndo(layout: Layout) = !locked && undo.containsKey(layout)

    fun undoDashboard(context: Context, layout: Layout) {
        if (!canUndo(layout)) return
        val previous = undo.remove(layout) ?: return
        if (previous.map { it.id } == dashboard(layout).map { it.id }) save(context, previous, true, layout)
    }

    fun commitDashboard(context: Context, layout: Layout, original: List<Placed>, result: List<Placed>) {
        if (locked || original == result || original != visible(layout)) return
        if (original.map { it.id } != result.map { it.id }) return
        val before = dashboard(layout)
        val changed = result.associateBy { it.id }
        save(context, before.map { changed[it.id] ?: it }, true, layout)
        undo[layout] = before
    }

    private fun others(layout: Layout) = Layout.entries.filter { (it == Layout.TV) != (layout == Layout.TV) }

    fun onlyHere(layout: Layout, id: Int) = others(layout).all { other -> dashboard(other).any { it.id == id && it.hidden } }

    /** The TV is one place and the phone, with both its orientations, the other. */
    fun showOnlyHere(context: Context, layout: Layout, id: Int, only: Boolean) {
        if (locked) return
        undo.clear()
        for (each in Layout.entries) {
            val hidden = only && each in others(layout)
            val items = dashboard(each).map { if (it.id == id) it.copy(hidden = hidden) else it }
            if (each == Layout.PORTRAIT) dashboard = items else arranged[each] = items
        }
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        for (each in Layout.entries) edit.putString(each.key, encode(dashboard(each)))
        edit.apply()
    }

    private var pendingDashboard = false
    var providers by mutableStateOf<List<Provider>?>(null)
        private set
    private var loaded = false
    private var host: Host? = null
    private var pending: AppWidgetProviderInfo? = null
    private var pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pinRequest: LauncherApps.PinItemRequest? = null
    private val main = Handler(Looper.getMainLooper())

    private class Host(context: Context) : AppWidgetHost(context, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
            HomeWidgetView(context)
    }

    interface DashboardHold {
        fun tap()
        fun start()
        fun move(dx: Float, dy: Float)
        fun release(moved: Boolean)
        fun cancel()
    }

    class HomeWidgetView(context: Context) : AppWidgetHostView(context) {
        var onLongPress: (() -> Unit)? = null
        var dashboardHold: DashboardHold? = null
        private var held: DashboardHold? = null
        private var originX = 0f
        private var originY = 0f
        private var moved = false
        private var fallback = false
        private var fired = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val longPress = Runnable {
            fired = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val hold = dashboardHold
            if (hold != null) {
                held = hold
                parent?.requestDisallowInterceptTouchEvent(true)
                hold.start()
            } else onLongPress?.invoke()
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            // Some providers size their centered RemoteViews in phone pixels even on an external display.
            val child = getChildAt(0) ?: return
            if (child.width <= 0 || child.height <= 0) return
            val availableWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
            val availableHeight = (height - paddingTop - paddingBottom).coerceAtLeast(0)
            val scale = minOf(1f, availableWidth.toFloat() / child.width, availableHeight.toFloat() / child.height)
            child.scaleX = scale
            child.scaleY = scale
        }

        private fun cancelHold() {
            removeCallbacks(longPress)
            held?.cancel()
            held = null
            fired = false
        }

        override fun onDetachedFromWindow() {
            cancelHold()
            super.onDetachedFromWindow()
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) cancelHold()
            val hold = held
            if (hold == null) {
                val target = dashboardHold ?: return super.dispatchTouchEvent(ev)
                if (ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) return super.dispatchTouchEvent(ev)
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        originX = ev.rawX
                        originY = ev.rawY
                        moved = false
                        fallback = !super.dispatchTouchEvent(ev)
                        postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                        return true
                    }
                    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                        moved = true
                        removeCallbacks(longPress)
                    }
                    MotionEvent.ACTION_MOVE -> if (hypot(ev.rawX - originX, ev.rawY - originY) > slop) {
                        moved = true
                        removeCallbacks(longPress)
                    }
                    MotionEvent.ACTION_UP -> {
                        removeCallbacks(longPress)
                        if (fallback && !moved) target.tap()
                    }
                }
                return fallback || super.dispatchTouchEvent(ev)
            }
            if (fired) {
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                fired = false
            }
            if (ev.pointerCount != 1 || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                cancelHold()
                return true
            }
            // Raw displacement stays independent of the translated, TV-scaled host view.
            val dx = ev.rawX - originX
            val dy = ev.rawY - originY
            if (hypot(dx, dy) > slop) moved = true
            if (moved) hold.move(dx, dy)
            if (ev.actionMasked == MotionEvent.ACTION_UP) {
                held = null
                hold.release(moved)
            }
            return true
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (onLongPress == null) return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fired = false
                    originX = ev.x
                    originY = ev.y
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (hypot(ev.x - originX, ev.y - originY) > slop) removeCallbacks(longPress)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(longPress)
            }
            return fired
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (fired) {
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) fired = false
                return true
            }
            return super.onTouchEvent(event)
        }
    }

    private fun host(context: Context): Host = host ?: Host(context.applicationContext).also { host = it }

    fun load(context: Context) {
        if (loaded) return
        reload(context)
    }

    internal fun reload(context: Context) {
        undo.clear()
        loaded = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        locked = prefs.getBoolean("dashboard_locked", false)
        guides = prefs.getBoolean("dashboard_guides", true)
        val manager = AppWidgetManager.getInstance(context)
        fun parse(key: String, initial: List<Placed>): List<Placed> {
            val raw = prefs.getString(key, null) ?: return initial
            return runCatching {
                val array = JSONArray(raw)
                List(array.length()) { i ->
                    val o = array.getJSONObject(i)
                    Placed(
                        o.getInt("id"), o.getInt("w"), o.getInt("h"),
                        o.optDouble("x").toFloat().takeIf { it.isFinite() },
                        o.optDouble("y").toFloat().takeIf { it.isFinite() },
                        o.optInt("minCanvasWidth", 0), o.optInt("minCanvasHeight", 0),
                        o.optBoolean("hidden", false),
                    )
                }
            }.getOrElse { return initial }
        }
        fun read(key: String, initial: List<Placed>): List<Placed> {
            val parsed = parse(key, initial)
            val live = parsed.filter {
                if (it.id < 0) key == Layout.PORTRAIT.key && BuiltIn.entries.any { card -> card.id == it.id }
                else manager.getAppWidgetInfo(it.id) != null
            }
            if (parsed.size != live.size) {
                parsed.filter { it.id >= 0 && it !in live }.forEach { host(context).deleteAppWidgetId(it.id) }
                save(context, live, key == Layout.PORTRAIT.key)
            }
            return live
        }
        widgets = read(KEY, emptyList())
        val landscape = parse(Layout.LANDSCAPE.key, emptyList())
        arranged[Layout.LANDSCAPE] = landscape
        arranged[Layout.TV] = parse(Layout.TV.key, landscape)
        dashboard = read(Layout.PORTRAIT.key, BuiltIn.initial.map { it.placed() })
        arrange(dashboard)
    }

    private val listeners: MutableSet<Any> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())

    fun startListening(context: Context) {
        listeners.add(context)
        load(context)
        runCatching { host(context).startListening() }
    }

    // A restarted launcher starts before the old one stops; the host keeps listening until the last owner stops.
    fun stopListening(context: Context) {
        listeners.remove(context)
        if (listeners.isNotEmpty()) return
        runCatching { host(context).stopListening() }
    }

    fun info(context: Context, id: Int): AppWidgetProviderInfo? = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)

    fun createView(context: Context, id: Int): HomeWidgetView? {
        val info = info(context, id) ?: return null
        return host(context).createView(context, id, info) as? HomeWidgetView
    }

    fun applySize(view: AppWidgetHostView, widthDp: Int, heightDp: Int) {
        if (Build.VERSION.SDK_INT >= 31) {
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp.toFloat(), heightDp.toFloat())))
        } else {
            @Suppress("DEPRECATION")
            view.updateAppWidgetSize(null, widthDp, heightDp, widthDp, heightDp)
        }
    }

    fun loadProviders(context: Context) {
        if (providers != null) return
        val app = context.applicationContext
        Thread({
            val pm = app.packageManager
            val manager = AppWidgetManager.getInstance(app)
            val dpi = app.resources.displayMetrics.densityDpi
            val list = manager.installedProviders.mapNotNull { info ->
                runCatching {
                    val appLabel = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString() }
                        .getOrDefault(info.provider.packageName)
                    val drawable = info.loadPreviewImage(app, dpi) ?: info.loadIcon(app, dpi)
                    val preview = drawable?.let { d ->
                        val w = d.intrinsicWidth.takeIf { it > 0 } ?: 192
                        val h = d.intrinsicHeight.takeIf { it > 0 } ?: 192
                        val scale = minOf(1f, 360f / maxOf(w, h))
                        d.toBitmap((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
                    }
                    val (w, h) = defaultSize(app, info)
                    Provider(info, info.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { appLabel }, appLabel, preview, w, h)
                }.getOrNull()
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Provider::appLabel).thenBy(String.CASE_INSENSITIVE_ORDER, Provider::label))
            main.post { providers = list }
        }, "widget-providers").start()
    }

    fun refreshProviders(context: Context) {
        providers = null
        loadProviders(context)
    }

    internal fun defaultSize(context: Context, info: AppWidgetProviderInfo): Pair<Int, Int> {
        val density = context.resources.displayMetrics.density
        var w = (info.minWidth / density).roundToInt()
        var h = (info.minHeight / density).roundToInt()
        if (Build.VERSION.SDK_INT >= 31) {
            if (info.targetCellWidth > 0) w = maxOf(w, info.targetCellWidth * 80)
            if (info.targetCellHeight > 0) h = maxOf(h, info.targetCellHeight * 80)
        }
        return w.coerceIn(160, 560) to h.coerceIn(MIN_HEIGHT_DP, 360)
    }

    fun minSize(context: Context, id: Int): Pair<Int, Int> {
        val info = info(context, id) ?: return MIN_WIDTH_DP to MIN_HEIGHT_DP
        val density = context.resources.displayMetrics.density
        val w = (if (info.minResizeWidth > 0) info.minResizeWidth else info.minWidth) / density
        val h = (if (info.minResizeHeight > 0) info.minResizeHeight else info.minHeight) / density
        return w.roundToInt().coerceAtLeast(MIN_WIDTH_DP) to h.roundToInt().coerceAtLeast(MIN_HEIGHT_DP)
    }

    fun add(activity: Activity, provider: Provider, toDashboard: Boolean = false) {
        if (pendingId != AppWidgetManager.INVALID_APPWIDGET_ID) return
        load(activity)
        if (toDashboard && locked) return
        pendingDashboard = toDashboard
        add(activity, provider.info, null)
    }

    fun addPinned(activity: Activity, request: LauncherApps.PinItemRequest): Boolean {
        if (pendingId != AppWidgetManager.INVALID_APPWIDGET_ID) return false
        val info = request.getAppWidgetProviderInfo(activity) ?: return false
        load(activity)
        add(activity, info, request)
        return pending != null
    }

    private fun add(activity: Activity, info: AppWidgetProviderInfo, request: LauncherApps.PinItemRequest?) {
        val h = host(activity)
        val id = h.allocateAppWidgetId()
        pending = info
        pendingId = id
        pinRequest = request
        val manager = AppWidgetManager.getInstance(activity)
        val bound = runCatching { manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)
        if (bound) {
            bound(activity, id, info)
            return
        }
        val bind = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        @Suppress("DEPRECATION")
        runCatching { activity.startActivityForResult(bind, REQUEST_BIND) }.onFailure { abandon(activity) }
    }

    private fun bound(activity: Activity, id: Int, info: AppWidgetProviderInfo) {
        val request = pinRequest
        if (request == null) {
            configure(activity, id, info)
            return
        }
        val accepted = runCatching { request.isValid && request.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }) }
            .getOrDefault(false)
        if (accepted) place(activity, id, info) else abandon(activity)
    }

    private fun configure(activity: Activity, id: Int, info: AppWidgetProviderInfo) {
        val optional = Build.VERSION.SDK_INT >= 31 &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure == null || optional) {
            place(activity, id, info)
            return
        }
        runCatching { host(activity).startAppWidgetConfigureActivityForResult(activity, id, 0, REQUEST_CONFIGURE, null) }
            .onFailure { place(activity, id, info) }
    }

    fun canReconfigure(context: Context, id: Int): Boolean {
        val info = info(context, id) ?: return false
        if (info.configure == null) return false
        return Build.VERSION.SDK_INT < 28 || info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
    }

    fun reconfigure(activity: Activity, id: Int) {
        runCatching { host(activity).startAppWidgetConfigureActivityForResult(activity, id, 0, REQUEST_RECONFIGURE, null) }
    }

    fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int): Boolean {
        when (requestCode) {
            REQUEST_BIND -> {
                val info = pending
                if (resultCode == Activity.RESULT_OK && info != null) bound(activity, pendingId, info) else abandon(activity)
            }
            REQUEST_CONFIGURE -> {
                val info = pending
                if (resultCode == Activity.RESULT_OK && info != null) place(activity, pendingId, info) else abandon(activity)
            }
            REQUEST_RECONFIGURE -> Unit
            else -> return false
        }
        return true
    }

    private fun abandon(context: Context) {
        if (pendingId != AppWidgetManager.INVALID_APPWIDGET_ID) host(context).deleteAppWidgetId(pendingId)
        clearPending()
    }

    private fun clearPending() {
        pending = null
        pinRequest = null
        pendingDashboard = false
        pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    }

    private fun place(context: Context, id: Int, info: AppWidgetProviderInfo) {
        val (w, h) = defaultSize(context, info)
        val target = pendingDashboard
        if (target && locked) return abandon(context)
        clearPending()
        save(context, (if (target) dashboard else widgets) + Placed(id, w, h), target)
    }

    fun addBuiltIn(context: Context, layout: Layout, card: BuiltIn) {
        if (locked) return
        if (dashboard.none { it.id == card.id }) save(context, dashboard + card.placed(), true)
        else if (visible(layout).none { it.id == card.id }) showOnlyHere(context, layout, card.id, false)
    }

    private fun edit(context: Context, id: Int, layout: Layout = Layout.PORTRAIT, change: (List<Placed>) -> List<Placed>) {
        val target = dashboard.any { it.id == id }
        if (target && locked) return
        val items = if (target) dashboard(layout) else widgets
        val result = change(items)
        if (items != result) save(context, result, target, layout)
    }

    fun positionDashboard(context: Context, items: List<Placed>, layout: Layout = Layout.PORTRAIT) {
        commitDashboard(context, layout, visible(layout), items)
    }

    fun resize(context: Context, id: Int, widthDp: Int, heightDp: Int, layout: Layout = Layout.PORTRAIT) {
        edit(context, id, layout) { items ->
            items.map { if (it.id == id) it.copy(widthDp = widthDp, heightDp = heightDp) else it }
        }
    }

    internal fun moved(items: List<Placed>, id: Int, by: Int): List<Placed> {
        val i = items.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 0 || j !in items.indices) return items
        return items.toMutableList().apply { add(j, removeAt(i)) }
    }

    fun move(context: Context, id: Int, by: Int) = edit(context, id) { moved(it, id, by) }

    fun remove(context: Context, id: Int) {
        if (locked && dashboard.any { it.id == id }) return
        if (id >= 0) host(context).deleteAppWidgetId(id)
        edit(context, id) { items -> items.filterNot { it.id == id } }
    }

    private fun arrange(items: List<Placed>) {
        for (layout in listOf(Layout.LANDSCAPE, Layout.TV)) {
            val byId = arranged[layout].orEmpty().associateBy { it.id }
            arranged[layout] = items.map { byId[it.id] ?: it }
        }
    }

    private fun save(context: Context, items: List<Placed>, target: Boolean, layout: Layout = Layout.PORTRAIT) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (target) {
            if (dashboard.map { it.id } != items.map { it.id }) undo.clear() else undo.remove(layout)
            if (layout == Layout.PORTRAIT) {
                arrange(items)
                dashboard = items
            } else {
                arranged[layout] = items
            }
            for (each in Layout.entries) edit.putString(each.key, encode(dashboard(each)))
        } else {
            widgets = items
            edit.putString(KEY, encode(items))
        }
        edit.apply()
    }

    private fun encode(items: List<Placed>): String {
        val array = JSONArray()
        for (w in items) {
            val entry = JSONObject().put("id", w.id).put("w", w.widthDp).put("h", w.heightDp)
            if (w.x != null && w.y != null) entry.put("x", w.x.toDouble()).put("y", w.y.toDouble())
            if (w.minCanvasWidth > 0) entry.put("minCanvasWidth", w.minCanvasWidth)
            if (w.minCanvasHeight > 0) entry.put("minCanvasHeight", w.minCanvasHeight)
            if (w.hidden) entry.put("hidden", true)
            array.put(entry)
        }
        return array.toString()
    }
}
