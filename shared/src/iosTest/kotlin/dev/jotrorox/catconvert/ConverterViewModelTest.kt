package dev.jotrorox.catconvert

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Color
import org.jetbrains.skia.Surface
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

@OptIn(ExperimentalCoroutinesApi::class)
class ConverterViewModelTest {
    private val stateFolder = NSTemporaryDirectory() + "test-" + NSUUID().UUIDString
    private val storage = AppleStorage(stateFolder)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        deleteFolder(stateFolder)
    }

    private fun image(name: String, width: Int, height: Int) = IncomingImage { path ->
        val surface = Surface.makeRasterN32Premul(width, height)
        surface.canvas.clear(Color.RED)
        writeFile(path, surface.makeImageSnapshot().encodeToData()!!.bytes)
        name
    }

    private val broken = IncomingImage { path ->
        writeFile(path, ByteArray(50))
        "broken.png"
    }

    /** The work runs on real threads, so this waits in real time. */
    private suspend fun waitUntil(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(20.seconds) { while (!condition()) delay(5.milliseconds) }
    }

    private suspend fun ConverterViewModel.openAll(vararg images: IncomingImage) {
        open(images.toList())
        waitUntil { opening == null && !isConverting }
    }

    @Test
    fun savesABatchWithOneScaleAndOwnEdits() = runTest {
        val model = ConverterViewModel(storage)
        model.openAll(image("a.png", 100, 50), broken, image("a.png", 60, 80))
        assertEquals(Message.SOME_OPEN_FAILED, model.message)
        assertEquals(2, model.photos.size)

        model.changeScale(50)
        model.update(model.settings!!.copy(format = ImageFormat.PNG, keepMetadata = true, keepLocation = true))
        model.select(model.photos[1])
        waitUntil { !model.isConverting }
        model.applyEdit(Edit(turns = 1, crop = IntRect(0, 0, 40, 20)))
        waitUntil { !model.isConverting }
        assertEquals(20 to 10, model.settings!!.run { width to height })
        assertEquals(IntSize(20, 10), model.result!!.preview.run { IntSize(width, height) })

        model.startExport(SaveTarget.CUSTOM)
        waitUntil { model.export != null }
        val export = model.export!!
        assertTrue(model.claim(export) && !model.claim(export))
        assertEquals(listOf("a.png", "a (2).png"), export.files.map { it.name })
        assertEquals(
            listOf(IntSize(50, 25), IntSize(20, 10)),
            export.files.map { file -> openImage(readFile(file.path)).run { IntSize(width, height) } },
        )

        model.onSaved(SaveResult.SAVED)
        assertEquals(Tab.HISTORY, model.tab)
        assertTrue(model.photos.isEmpty())
        assertFails { readFile(export.files[0].path) }

        // As after a restart.
        val restarted = ConverterViewModel(storage)
        assertEquals(listOf("a.png", "a (2).png"), restarted.history.map { it.name })
        assertEquals(listOf(0, 1), restarted.history.map { it.id })
        restarted.openAll(image("b.png", 10, 10))
        val settings = restarted.settings!!
        assertTrue(settings.format == ImageFormat.PNG && settings.keepMetadata && !settings.keepLocation)
    }

    @Test
    fun namesABatchWithAPattern() = runTest {
        val model = ConverterViewModel(storage)
        model.openAll(image("a.png", 100, 50), image("b.png", 60, 80))
        assertEquals(listOf("a", "b"), model.photos.map(model::nameOf))
        model.namePattern = "x-{number}-{name}-{width}"
        model.changeScale(50)
        assertEquals(listOf("x-1-a-50", "x-2-b-30"), model.photos.map(model::nameOf))
        model.rename("mine")
        assertEquals(listOf("mine", "x-2-b-30"), model.photos.map(model::nameOf))
        model.rename("")
        waitUntil { !model.isConverting }
        assertTrue(!model.canExport)
        model.rename(null)
        assertTrue(model.canExport)

        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.export != null }
        model.onSaved(SaveResult.SAVED)
        assertEquals(listOf("x-1-a-50.jpg", "x-2-b-30.jpg"), model.history.map { it.name })

        // It is only for batches, and remembered for the next one.
        val restarted = ConverterViewModel(storage)
        restarted.openAll(image("c.png", 10, 10))
        assertEquals("c", restarted.nameOf(restarted.photo!!))
        assertEquals("x-{number}-{name}-{width}", restarted.namePattern)
    }

    @Test
    fun opensSharesAndConvertsPastResults() = runTest {
        val model = ConverterViewModel(storage)
        model.openAll(image("a.png", 100, 50))
        model.applyEdit(Edit(turns = 1, crop = IntRect(0, 0, 40, 60)))
        model.changeScale(50)
        model.rename("small")
        waitUntil { !model.isConverting }
        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.export != null }
        model.onSaved(SaveResult.SAVED)

        // As after a restart, which must not delete the files.
        val restarted = ConverterViewModel(storage)
        val entry = restarted.history.single()
        assertTrue(entry.hasOriginal)
        assertTrue(restarted.thumbnail(entry) != null)
        restarted.openEntry(entry)
        waitUntil { restarted.openedEntry?.original != null }
        val opened = restarted.openedEntry!!
        assertEquals(IntSize(40, 60) to IntSize(20, 30), opened.original!!.size to opened.result!!.size)
        val part = restarted.decode(opened.original!!, IntRect(10, 20, 30, 60), 1000)!!
        assertEquals(20 to 40, part.width to part.height)

        // The history keeps its files after sharing them.
        repeat(2) {
            restarted.shareEntry(entry)
            assertEquals("small.jpg", restarted.export!!.files.single().path.substringAfterLast('/'))
            restarted.onShared()
        }

        restarted.convertAgain(entry)
        waitUntil { restarted.opening == null && !restarted.isConverting }
        assertNull(restarted.openedEntry)
        val photo = restarted.photo!!
        assertEquals("a.png" to "small", photo.name to restarted.nameOf(photo))
        assertEquals(Edit(turns = 1, crop = IntRect(0, 0, 40, 60)), photo.edit)
        assertEquals(IntSize(20, 30), restarted.result!!.size)
        restarted.close()

        val folder = "${storage.historyFolder}/${entry.folder}"
        assertEquals(setOf("small.jpg", ORIGINAL), listFolder(folder).toSet())
        restarted.removeFromHistory(entry)
        assertTrue(listFolder(folder).isEmpty() && restarted.history.isEmpty())
    }

    @Test
    fun missingHistoryFilesAreNoProblem() = runTest {
        val left = "${storage.historyFolder}/left over"
        val file = storage.newFolder() + "/file"
        writeFile(file, ByteArray(5))
        moveFile(file, "$left/file")
        assertEquals(listOf("file"), listFolder(left))
        val model = ConverterViewModel(storage)
        assertTrue(listFolder(storage.historyFolder).isEmpty())

        model.openAll(image("a.png", 10, 10))
        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.export != null }
        model.onSaved(SaveResult.SAVED)
        deleteFolder(storage.historyFolder)
        model.openEntry(model.history.single())
        waitUntil { model.message != null }
        assertEquals(Message.OPEN_FAILED, model.message)
        assertNull(model.openedEntry)
        assertNull(model.thumbnail(model.history.single()))
    }

    @Test
    fun cancelledSavesAndSharesKeepThePhotosOpen() = runTest {
        val model = ConverterViewModel(storage)
        model.openAll(image("a.png", 100, 50))
        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.export != null }
        model.onSaved(SaveResult.CANCELLED)
        assertTrue(model.canExport && model.photos.size == 1 && model.history.isEmpty() && model.message == null)

        model.startExport(null)
        waitUntil { model.export != null }
        val shared = model.export!!
        model.onShared()
        assertTrue(model.canExport && model.photos.size == 1)
        model.close()
        readFile(shared.files[0].path) // Another app may still read it.
    }

    @Test
    fun aCropKeepsTheChosenScale() = runTest {
        val model = ConverterViewModel(storage)
        model.openAll(image("a.png", 100, 50))
        model.changeScale(50)
        model.applyEdit(Edit(crop = IntRect(0, 0, 40, 40)))
        assertEquals(20 to 20, model.settings!!.run { width to height })
        model.applyEdit(Edit())
        assertEquals(50 to 25, model.settings!!.run { width to height })

        model.setStretch(true)
        model.setHeight(50)
        model.applyEdit(Edit(turns = 1))
        assertEquals(50 to 50, model.settings!!.run { width to height })
        waitUntil { !model.isConverting }
        assertEquals(IntSize(50, 50), model.result!!.preview.run { IntSize(width, height) })
    }

    @Test
    fun closingStopsEverything() = runTest {
        val model = ConverterViewModel(storage)
        model.openAll(broken)
        assertEquals(Message.OPEN_FAILED, model.message)
        assertTrue(model.photos.isEmpty() && !model.canGoBack)

        model.openAll(image("a.png", 2000, 2000), image("b.png", 2000, 2000))
        model.startExport(SaveTarget.LIBRARY)
        model.goBack()
        assertNull(model.exporting)
        assertEquals(2, model.photos.size)
        model.goBack()
        assertTrue(model.photos.isEmpty() && model.export == null && !model.canGoBack)
    }
}
