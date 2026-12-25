package com.droiddeck.launcher

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.droiddeck.launcher.HomeWidgets.BuiltIn
import com.droiddeck.launcher.HomeWidgets.Placed
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeWidgetsTest {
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

    @Test fun dashboardEditsPersistSeparatelyAndAnEmptyBoardStaysEmpty() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("home_launcher", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        HomeWidgets.load(context)
        val original = HomeWidgets.dashboard
        assertEquals(BuiltIn.entries.map { it.placed() }, original)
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
        repeat(2) { HomeWidgets.addBuiltIn(context, BuiltIn.SYSTEM) }
        assertEquals(listOf(BuiltIn.SYSTEM.placed()), HomeWidgets.dashboard)
        assertTrue(HomeWidgets.widgets.isEmpty())
        assertTrue(!prefs.contains("widgets"))
    }
}
