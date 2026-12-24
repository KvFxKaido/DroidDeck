package com.droiddeck.launcher.frontend

import com.droiddeck.launcher.ui.libraryArtSlot
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LibraryArtTest {
    private val app get() = RuntimeEnvironment.getApplication()
    @get:Rule val tmp = TemporaryFolder()
    private val key = "android:a.game/a.game.Main"

    private fun image(name: String, vararg bytes: Byte): AddedGameArt.Option {
        val file = File(tmp.root, name).apply { writeBytes(bytes) }
        return AddedGameArt.Option(AddedGameArt.FILE, file.path, file.path)
    }

    @Test fun eachEntryGetsAStableFolderNameThatIsSafeAsAPath() {
        assertEquals(LibraryArt.folder(key), LibraryArt.folder(key))
        assertNotEquals(LibraryArt.folder(key), LibraryArt.folder("android:b.game/b.game.Main"))
        assertTrue(Regex("[0-9a-f]{20}").matches(LibraryArt.folder(key)))
    }

    @Test fun aTileShowsTheArtForItsShapeAndFallsBackToTheOtherOne() {
        val cover = File("cover.jpg")
        val wide = File("wide.jpg")
        assertEquals(cover, LibraryArt.Chosen(0, cover, wide).of(tall = true))
        assertEquals(wide, LibraryArt.Chosen(0, cover, wide).of(tall = false))
        assertEquals(wide, LibraryArt.Chosen(0, null, wide).of(tall = true))
        assertEquals(cover, LibraryArt.Chosen(0, cover, null).of(tall = false))
        assertNull(LibraryArt.Chosen(0, null, null).of(tall = true))
    }

    @Test fun aPickIsShownAtOnceReplacedByTheNextAndRemovedByAReset() {
        val slot = AddedGameArt.Slot.COVER
        assertNull(LibraryArt.art(app, key, tall = true))

        val first = image("first.png", 1)
        assertTrue(LibraryArt.set(app, key, slot, first))
        assertArrayEquals(byteArrayOf(1), LibraryArt.art(app, key, tall = true)!!.readBytes())
        assertEquals(first.full, LibraryArt.chosenRef(app, key, slot))

        assertTrue(LibraryArt.set(app, key, slot, image("second.png", 2)))
        assertArrayEquals(byteArrayOf(2), LibraryArt.art(app, key, tall = true)!!.readBytes())
        assertNull(LibraryArt.art(app, "android:b.game/b.game.Main", tall = true))

        LibraryArt.reset(app, key)
        assertNull(LibraryArt.art(app, key, tall = true))
        assertEquals("", LibraryArt.chosenRef(app, key, slot))
    }

    @Test fun anImageThatCannotBeReadKeepsTheEarlierPick() {
        val key = "android:kept.game/kept.game.Main"
        val slot = AddedGameArt.Slot.WIDE
        assertTrue(LibraryArt.set(app, key, slot, image("kept.png", 3)))
        val missing = File(tmp.root, "missing.png").path
        assertFalse(LibraryArt.set(app, key, slot, AddedGameArt.Option(AddedGameArt.FILE, missing, missing)))
        assertArrayEquals(byteArrayOf(3), LibraryArt.art(app, key, tall = false)!!.readBytes())
    }

    @Test fun aResetInOneViewBringsTheIconBackInTheOtherToo() {
        val key = "android:reset.game/reset.game.Main"
        assertTrue(LibraryArt.set(app, key, AddedGameArt.Slot.WIDE, image("wide.png", 4)))
        assertArrayEquals(byteArrayOf(4), LibraryArt.art(app, key, tall = true)!!.readBytes())
        LibraryArt.reset(app, key)
        assertNull(LibraryArt.art(app, key, tall = true))
        assertNull(LibraryArt.art(app, key, tall = false))
    }

    @Test fun theChooserEditsTheArtForTheViewInUse() {
        assertEquals(AddedGameArt.Slot.COVER, libraryArtSlot("capsules"))
        assertEquals(AddedGameArt.Slot.WIDE, libraryArtSlot("grid"))
        assertEquals(AddedGameArt.Slot.WIDE, libraryArtSlot("list"))
    }
}
