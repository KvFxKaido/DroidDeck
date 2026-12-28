package com.droiddeck.launcher.playback

import android.app.Application
import android.content.Context
import android.os.Environment
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WatchFoldersTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun moviesStaysUntilItIsRemoved() {
        val movies = File(Environment.getExternalStorageDirectory(), "Movies")
        val drive = File("/storage/1234-ABCD/Shows")
        assertEquals(listOf(movies), WatchFolders.of(context))
        assertFalse(WatchFolders.chosen(context))
        WatchFolders.add(context, drive)
        WatchFolders.add(context, drive)
        assertEquals(listOf(movies, drive), WatchFolders.of(context))
        assertTrue(WatchFolders.chosen(context))
        WatchFolders.remove(context, movies)
        WatchFolders.remove(context, drive)
        assertEquals(emptyList<File>(), WatchFolders.of(context))
        assertEquals(listOf("Movies", "Drive: Shows", "Drive"), listOf(movies, drive, drive.parentFile!!).map(WatchFolders::label))
    }
}
