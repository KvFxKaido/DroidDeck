package com.droiddeck.launcher

import android.app.Activity
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.droiddeck.launcher.HomeWidgets.BuiltIn
import com.droiddeck.launcher.HomeWidgets.Layout
import com.droiddeck.launcher.HomeWidgets.Placed
import com.droiddeck.launcher.ui.DockPrefs
import com.droiddeck.launcher.ui.Handle
import com.droiddeck.launcher.ui.WidgetBox
import com.droiddeck.launcher.ui.adjustWidget
import com.droiddeck.launcher.ui.fitDashboard
import com.droiddeck.launcher.ui.hostedWidgetLimits
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeWidgetsTest {
    @Test fun hostedHoldConsumesReleaseAndReturnsTapsToTheWidget() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val host = HomeWidgets.HomeWidgetView(activity.get())
        val events = mutableListOf<String>()
        host.dashboardHold = object : HomeWidgets.DashboardHold {
            override fun tap() { events.add("background") }
            override fun start() { events.add("start") }
            override fun move(dx: Float, dy: Float) { events.add("move") }
            override fun release(moved: Boolean) { events.add(if (moved) "drop" else "options") }
            override fun cancel() { events.add("cancel") }
        }
        val child = View(activity.get())
        child.setOnClickListener { events.add("widget") }
        host.addView(child, FrameLayout.LayoutParams(280, 180))
        activity.get().setContentView(host)
        val main = shadowOf(Looper.getMainLooper())
        main.idle()
        val timeout = Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 20L)
        fun dispatch(action: Int, x: Float = 80f) {
            val e = MotionEvent.obtain(0, 0, action, x, 80f, 0)
            host.dispatchTouchEvent(e)
            e.recycle()
            main.idle()
        }
        dispatch(MotionEvent.ACTION_DOWN)
        main.idleFor(timeout)
        dispatch(MotionEvent.ACTION_UP)
        assertEquals(listOf("start", "options"), events)
        events.clear()
        dispatch(MotionEvent.ACTION_DOWN)
        dispatch(MotionEvent.ACTION_UP)
        main.idleFor(timeout)
        assertEquals(listOf("widget"), events)
        events.clear()
        dispatch(MotionEvent.ACTION_DOWN)
        main.idleFor(timeout)
        dispatch(MotionEvent.ACTION_MOVE, 210f)
        dispatch(MotionEvent.ACTION_CANCEL, 210f)
        assertEquals(listOf("start", "move", "cancel"), events)
        activity.pause().stop().destroy()
    }

    @Test fun horizontalMusicWidgetCanResizeItsFrameWithoutChangingProviderHeight() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val density = context.resources.displayMetrics.density
        val provider = AppWidgetProviderInfo().apply {
            resizeMode = AppWidgetProviderInfo.RESIZE_HORIZONTAL
            minWidth = (180 * density).toInt()
            minHeight = (110 * density).toInt()
            targetCellHeight = 2
        }
        val box = WidgetBox(0, 200, 240, 160)
        val limits = hostedWidgetLimits(context, provider, box, 560)
        assertTrue(Handle.TOP in limits.handles && Handle.BOTTOM in limits.handles)
        assertEquals(220, adjustWidget(box, Handle.BOTTOM, limits, 560, 900, 0, 60).box.height)
        assertEquals(110, adjustWidget(box, Handle.TOP, limits, 560, 900, 0, 100).box.height)
        assertEquals(160, limits.fixedProviderHeight)
        provider.resizeMode = AppWidgetProviderInfo.RESIZE_BOTH
        assertEquals(null, hostedWidgetLimits(context, provider, box, 560).fixedProviderHeight)
        provider.resizeMode = AppWidgetProviderInfo.RESIZE_NONE
        assertTrue(hostedWidgetLimits(context, provider, box, 560).handles.isEmpty())
    }

    @Test fun shrinkingFullHeightSurvivesReloadWithoutChangingPortrait() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("home_launcher", Context.MODE_PRIVATE).edit().clear().commit()
        HomeWidgets.reload(context)
        val portrait = HomeWidgets.dashboard(Layout.PORTRAIT)
        val id = portrait.first().id
        HomeWidgets.resize(context, id, 560, 360, Layout.LANDSCAPE)
        val fit = fitDashboard(HomeWidgets.dashboard(Layout.LANDSCAPE), 795, 239)
        val shorter = fit.boxes.getValue(id).copy(height = 280)
        HomeWidgets.commitDashboard(context, Layout.LANDSCAPE, fit.items, fit.result(id, shorter))
        HomeWidgets.reload(context)
        val restored = fitDashboard(HomeWidgets.dashboard(Layout.LANDSCAPE), 795, 239)
        assertEquals(fit.scale, restored.scale, 0.001f)
        assertEquals(shorter, restored.boxes[id])
        assertEquals(portrait, HomeWidgets.dashboard(Layout.PORTRAIT))
    }

    @Test fun oversizedProviderFitsTheHostAndRecoversWhenEnlarged() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val host = HomeWidgets.HomeWidgetView(context)
        host.setPadding(8, 8, 8, 8)
        val content = View(context)
        host.addView(content, FrameLayout.LayoutParams(845, 845, Gravity.CENTER))
        fun resize(width: Int, height: Int) {
            host.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, width, height)
        }
        resize(489, 378)
        assertEquals(362f / 845, content.scaleX, 0.001f)
        assertEquals(content.scaleX, content.scaleY, 0.001f)
        resize(416, 720)
        assertEquals(400f / 845, content.scaleY, 0.001f)
        resize(920, 920)
        assertEquals(1f, content.scaleX, 0.001f)
        assertEquals(1f, content.scaleY, 0.001f)
    }

    @Test fun reorderingKeepsAndroidWidgetsAndBuiltInsIntact() {
        val first = BuiltIn.SYSTEM.placed()
        val android = Placed(42, 340, 220)
        val last = BuiltIn.DOWNLOADS.placed()
        val list = listOf(first, android, last)
        assertEquals(listOf(android, first, last), HomeWidgets.moved(list, android.id, -1))
        assertEquals(listOf(android, last, first), HomeWidgets.moved(list, first.id, 2))
        assertEquals(list, HomeWidgets.moved(list, first.id, -1))
        assertEquals(list, HomeWidgets.moved(list, last.id, 1))
        assertEquals(list, HomeWidgets.moved(list, 123, 1))
    }

    @Test fun legacyWidgetPlacementSeedsBothOrientationsAndEditsSurviveReload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("home_launcher", Context.MODE_PRIVATE)
        val legacy = """[{"id":-2,"w":210,"h":140,"x":0.25,"y":0.5}]"""
        prefs.edit().clear().putString("dashboard_widgets", legacy).commit()
        HomeWidgets.reload(context)
        val original = listOf(Placed(-2, 210, 140, 0.25f, 0.5f))
        assertEquals(original, HomeWidgets.dashboard(Layout.PORTRAIT))
        assertEquals(original, HomeWidgets.dashboard(Layout.LANDSCAPE))
        HomeWidgets.resize(context, -2, 186, 120, Layout.PORTRAIT)
        assertEquals(original, HomeWidgets.dashboard(Layout.LANDSCAPE))
        val wide = listOf(Placed(-2, 270, 160, 0.75f, 0.125f))
        HomeWidgets.positionDashboard(context, wide, Layout.LANDSCAPE)
        HomeWidgets.reload(context)
        assertEquals(listOf(Placed(-2, 186, 120, 0.25f, 0.5f)), HomeWidgets.dashboard(Layout.PORTRAIT))
        assertEquals(wide, HomeWidgets.dashboard(Layout.LANDSCAPE))
        HomeWidgets.positionDashboard(context, listOf(Placed(-2, 186, 120)), Layout.PORTRAIT)
        HomeWidgets.resize(context, -2, 320, 160, Layout.LANDSCAPE)
        HomeWidgets.addBuiltIn(context, Layout.PORTRAIT, BuiltIn.SYSTEM)
        HomeWidgets.reload(context)
        assertEquals(listOf(Placed(-2, 186, 120), BuiltIn.SYSTEM.placed()), HomeWidgets.dashboard(Layout.PORTRAIT))
        assertEquals(listOf(wide.single().copy(widthDp = 320), BuiltIn.SYSTEM.placed()), HomeWidgets.dashboard(Layout.LANDSCAPE))
        HomeWidgets.remove(context, -2)
        HomeWidgets.reload(context)
        assertEquals(listOf(BuiltIn.SYSTEM.placed()), HomeWidgets.dashboard(Layout.LANDSCAPE))
        assertEquals(HomeWidgets.dashboard(Layout.PORTRAIT), HomeWidgets.dashboard(Layout.LANDSCAPE))
    }

    @Test fun theTvStartsFromTheLandscapeLayoutAndThenKeepsItsOwn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("home_launcher", Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putString("dashboard_widgets", """[{"id":-2,"w":210,"h":140}]""")
            .putString("dashboard_widgets_landscape", """[{"id":-2,"w":300,"h":160,"x":0.5,"y":0.25}]""").commit()
        HomeWidgets.reload(context)
        val landscape = listOf(Placed(-2, 300, 160, 0.5f, 0.25f))
        assertEquals(landscape, HomeWidgets.dashboard(Layout.TV))
        val phone = listOf(Placed(-2, 280, 150, 0.75f, 0.5f))
        HomeWidgets.commitDashboard(context, Layout.LANDSCAPE, landscape, phone)
        HomeWidgets.reload(context)
        assertEquals(phone, HomeWidgets.dashboard(Layout.LANDSCAPE))
        assertEquals(landscape, HomeWidgets.dashboard(Layout.TV))
        val tv = listOf(Placed(-2, 520, 300, 0f, 0f))
        HomeWidgets.commitDashboard(context, Layout.TV, landscape, tv)
        assertTrue(!HomeWidgets.canUndo(Layout.LANDSCAPE))
        HomeWidgets.addBuiltIn(context, Layout.PORTRAIT, BuiltIn.SYSTEM)
        HomeWidgets.reload(context)
        assertEquals(tv + BuiltIn.SYSTEM.placed(), HomeWidgets.dashboard(Layout.TV))
        assertEquals(phone + BuiltIn.SYSTEM.placed(), HomeWidgets.dashboard(Layout.LANDSCAPE))
        assertEquals(listOf(Placed(-2, 210, 140), BuiltIn.SYSTEM.placed()), HomeWidgets.dashboard(Layout.PORTRAIT))
        HomeWidgets.remove(context, -2)
        for (layout in Layout.entries) assertEquals(listOf(BuiltIn.SYSTEM.placed()), HomeWidgets.dashboard(layout))
    }

    @Test fun aWidgetShownOnlyOnTheTvStaysOffThePhoneAndKeepsItsPlaceThere() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("home_launcher", Context.MODE_PRIVATE).edit().clear()
            .putString("dashboard_widgets", """[{"id":-2,"w":210,"h":140},{"id":-3,"w":236,"h":144}]""").commit()
        HomeWidgets.reload(context)
        HomeWidgets.showOnlyHere(context, Layout.TV, -2, true)
        HomeWidgets.reload(context)
        assertTrue(HomeWidgets.onlyHere(Layout.TV, -2))
        assertTrue(!HomeWidgets.onlyHere(Layout.LANDSCAPE, -2))
        assertEquals(listOf(-2, -3), HomeWidgets.visible(Layout.TV).map { it.id })
        for (phone in listOf(Layout.PORTRAIT, Layout.LANDSCAPE)) assertEquals(listOf(-3), HomeWidgets.visible(phone).map { it.id })
        val shown = HomeWidgets.visible(Layout.PORTRAIT)
        HomeWidgets.commitDashboard(context, Layout.PORTRAIT, shown, shown.map { it.copy(x = 0.5f, y = 0.5f) })
        HomeWidgets.reload(context)
        assertEquals(listOf(-3), HomeWidgets.visible(Layout.PORTRAIT).map { it.id })
        assertEquals(0.5f, HomeWidgets.visible(Layout.PORTRAIT).single().x)
        HomeWidgets.addBuiltIn(context, Layout.PORTRAIT, BuiltIn.DOWNLOADS)
        for (layout in Layout.entries) assertEquals(listOf(-2, -3), HomeWidgets.visible(layout).map { it.id })
        assertEquals(Placed(-2, 210, 140), HomeWidgets.visible(Layout.PORTRAIT).first())
    }

    @Test fun dockOrdersSurviveReloadAndShareAddedAndRemovedShortcuts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val initial = listOf("page:desktop", DockPrefs.LIBRARY, "page:setup")
        context.getSharedPreferences("home_dock", Context.MODE_PRIVATE).edit()
            .clear().putString("items", initial.joinToString("\n")).commit()
        DockPrefs.reload(context)
        DockPrefs.move(context, DockPrefs.LIBRARY, 1, landscape = true)
        DockPrefs.reload(context)
        assertEquals(initial, DockPrefs.items(false))
        val wide = listOf("page:desktop", "page:setup", DockPrefs.LIBRARY)
        assertEquals(wide, DockPrefs.items(true))
        DockPrefs.move(context, DockPrefs.LIBRARY, -1, landscape = false)
        DockPrefs.add(context, "page:steam")
        DockPrefs.remove(context, "page:desktop")
        DockPrefs.reload(context)
        assertEquals(listOf(DockPrefs.LIBRARY, "page:setup", "page:steam"), DockPrefs.items(false))
        assertEquals(listOf("page:setup", DockPrefs.LIBRARY, "page:steam"), DockPrefs.items(true))
    }

    @Test fun dashboardEditsPersistSeparatelyAndAnEmptyBoardStaysEmpty() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("home_launcher", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        HomeWidgets.reload(context)
        val original = HomeWidgets.dashboard
        assertEquals(BuiltIn.initial.map { it.placed() }, original)
        val id = original.first().id
        HomeWidgets.move(context, id, 1)
        HomeWidgets.resize(context, id, 312, 200)
        assertEquals(Placed(id, 312, 200), HomeWidgets.dashboard[1])
        val saved = JSONArray(prefs.getString("dashboard_widgets", null)!!)
        assertEquals(312, saved.getJSONObject(1).getInt("w"))
        assertEquals(200, saved.getJSONObject(1).getInt("h"))
        val moved = HomeWidgets.dashboard.map { it.copy(x = 0.25f, y = 0.75f) }
        HomeWidgets.positionDashboard(context, moved)
        val placed = JSONArray(prefs.getString("dashboard_widgets", null)!!).getJSONObject(1)
        assertEquals(0.25, placed.getDouble("x"), 0.0001)
        assertEquals(0.75, placed.getDouble("y"), 0.0001)
        HomeWidgets.positionDashboard(context, original)
        assertEquals(moved, HomeWidgets.dashboard)
        HomeWidgets.positionDashboard(context, moved.map { it.copy(x = null, y = null) })
        assertEquals(Placed(id, 312, 200), HomeWidgets.dashboard[1])
        assertTrue(!JSONArray(prefs.getString("dashboard_widgets", null)!!).getJSONObject(0).has("x"))
        for (w in original) HomeWidgets.remove(context, w.id)
        assertTrue(HomeWidgets.dashboard.isEmpty())
        assertEquals("[]", prefs.getString("dashboard_widgets", null))
        repeat(2) { HomeWidgets.addBuiltIn(context, Layout.PORTRAIT, BuiltIn.SYSTEM) }
        assertEquals(listOf(BuiltIn.SYSTEM.placed()), HomeWidgets.dashboard)
        assertTrue(HomeWidgets.widgets.isEmpty())
        assertTrue(!prefs.contains("widgets"))
    }

    @Test fun dashboardDraftCommitsTogetherAndUndoIsScopedToOrientation() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("home_launcher", Context.MODE_PRIVATE).edit().clear().commit()
        HomeWidgets.reload(ctx)
        val original = HomeWidgets.dashboard
        val resized = original.map { it.copy(widthDp = 235, x = 0.5f, y = 0.2f) }
        HomeWidgets.commitDashboard(ctx, Layout.PORTRAIT, original, resized)
        HomeWidgets.commitDashboard(ctx, Layout.LANDSCAPE, original, resized)
        HomeWidgets.commitDashboard(ctx, Layout.PORTRAIT, original, original.reversed())
        assertEquals(resized, HomeWidgets.dashboard)
        HomeWidgets.undoDashboard(ctx, Layout.LANDSCAPE)
        assertEquals(original, HomeWidgets.dashboard(Layout.LANDSCAPE))
        assertEquals(resized, HomeWidgets.dashboard)
        HomeWidgets.undoDashboard(ctx, Layout.PORTRAIT)
        assertEquals(original, HomeWidgets.dashboard)
        assertTrue(!HomeWidgets.canUndo(Layout.PORTRAIT))
        HomeWidgets.commitDashboard(ctx, Layout.LANDSCAPE, original, resized)
        HomeWidgets.reload(ctx)
        assertEquals(resized, HomeWidgets.dashboard(Layout.LANDSCAPE))
        assertEquals(original, HomeWidgets.dashboard)
    }

    @Test fun membershipChangeRejectsStaleEditsAndLayoutLockSurvivesReload() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("home_launcher", Context.MODE_PRIVATE).edit().clear().commit()
        HomeWidgets.reload(ctx)
        val original = HomeWidgets.dashboard
        val changed = original.map { it.copy(heightDp = 240) }
        HomeWidgets.commitDashboard(ctx, Layout.LANDSCAPE, original, changed)
        HomeWidgets.remove(ctx, original.first().id)
        assertTrue(!HomeWidgets.canUndo(Layout.LANDSCAPE))
        HomeWidgets.commitDashboard(ctx, Layout.PORTRAIT, original, changed)
        assertEquals(original.drop(1), HomeWidgets.dashboard)
        HomeWidgets.lockLayout(ctx, true)
        HomeWidgets.reload(ctx)
        HomeWidgets.remove(ctx, original.last().id)
        HomeWidgets.addBuiltIn(ctx, Layout.PORTRAIT, BuiltIn.SOUNDTRACK)
        HomeWidgets.commitDashboard(ctx, Layout.PORTRAIT, original.drop(1), changed.drop(1))
        assertEquals(original.drop(1), HomeWidgets.dashboard)
        HomeWidgets.lockLayout(ctx, false)
    }
}
