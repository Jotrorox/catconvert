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
import kotlinx.coroutines.awaitCancellation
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

    /** What saving to the photo library gives. Without it, the tests answer with onSaved themselves. */
    private var isSaved: Boolean? = null
    private val reported = mutableListOf<Float>()
    private var startedWorks = 0
    private var endedWorks = 0

    /** Written instead of a whole converted video. */
    private var convertedVideo: ByteArray? = null

    /** The tests are no app, so they have no photo library and nothing to keep running. */
    private val device = object : Device by AppleDevice() {
        private val real = AppleDevice()

        override suspend fun encodeVideo(
            path: String,
            info: VideoInfo,
            settings: ConvertSettings,
            output: String,
            onProgress: (Float) -> Unit,
        ) {
            val bytes = convertedVideo.takeIf { !output.endsWith("/sample.mp4") }
            if (bytes == null) real.encodeVideo(path, info, settings, output, onProgress) else writeFile(output, bytes)
        }

        override suspend fun saveToLibrary(files: List<OutputFile>): Boolean = isSaved ?: awaitCancellation()

        override suspend fun startWork(): Work {
            startedWorks++
            return object : Work {
                override fun report(progress: Float) {
                    reported += progress
                }

                override fun end() {
                    endedWorks++
                }
            }
        }
    }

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

    private val video = object : IncomingImage {
        override val isVideo = true

        override suspend fun copyTo(path: String): String {
            writeFile(path, testVideo)
            return "clip.MOV"
        }
    }

    private val broken = IncomingImage { path ->
        writeFile(path, ByteArray(50))
        "broken.png"
    }

    /** The work runs on real threads, so this waits in real time. */
    private suspend fun waitUntil(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(20.seconds) { while (!condition()) delay(5.milliseconds) }
    }

    /** The tests look on from another thread, so they can also see the moment before the photos are there. */
    private val ConverterViewModel.isLoaded: Boolean
        get() = opening == null && !isConverting &&
            (result != null || conversionFailed || message == Message.OPEN_FAILED)

    private suspend fun ConverterViewModel.openAll(vararg images: IncomingImage) {
        open(images.toList())
        waitUntil { isLoaded }
    }

    @Test
    fun choosingALevelKeepsTheOpenPhotoAndSeparateSettings() = runTest {
        storage.save(SavedState(format = ImageFormat.PNG, keepMetadata = true, saveTarget = SaveTarget.CUSTOM))
        val model = ConverterViewModel(storage, device)
        assertNull(model.level)
        model.chooseLevel(Level.PROFESSIONAL)
        model.openAll(image("cat.png", 300, 180))
        model.changeScale(50)
        model.rename("manual")
        val manual = model.settings
        model.chooseLevel(Level.BEGINNER)
        waitUntil { model.isLoaded }
        assertEquals("cat", model.nameOf(model.photo!!))
        assertEquals(IntSize(300, 180), model.result!!.size)
        assertTrue(!model.settings!!.keepMetadata)
        model.chooseSize(250)
        model.quickExport(share = true)
        waitUntil { model.export != null }
        val export = model.export!!
        assertNull(export.target)
        assertTrue(readFile(export.files.single().path).contentEquals(model.result!!.bytes))
        model.onShared()
        assertTrue(ConverterViewModel(storage, device).isBeginner)
        model.chooseLevel(Level.PROFESSIONAL)
        waitUntil { model.isLoaded }
        assertEquals(manual, model.settings)
        assertEquals("manual", model.nameOf(model.photo!!))
        assertEquals(Level.PROFESSIONAL, storage.load().level)
        assertEquals(ImageFormat.PNG, storage.load().format)
        assertTrue(storage.load().keepMetadata)
        model.close()
    }

    @Test
    fun beginnerSavesEachPhotoWithItsOwnSettings() = runTest {
        isSaved = true
        val model = ConverterViewModel(storage, device)
        model.chooseLevel(Level.BEGINNER)
        model.openAll(image("a.png", 120, 80), image("b.jpg", 80, 120))
        model.chooseSize(250)
        model.applyEdit(Edit(turns = 1))
        model.quickExport(share = false)
        waitUntil { model.history.size == 2 }
        assertEquals(listOf("a.webp", "b.jpg"), model.history.map { it.name })
        for (entry in model.history) {
            assertTrue(entry.size <= 250_000)
            val actual = openImage(readFile("${storage.historyFolder}/${entry.folder}/${entry.name}"))
            assertEquals(80 to 120, actual.width to actual.height)
            assertEquals(80 to 120, entry.settings!!.run { width to height })
        }
    }

    @Test
    fun beginnerFormatFollowsEditsAndSizeForTheWholeSelection() = runTest {
        val model = ConverterViewModel(storage, device)
        model.chooseLevel(Level.BEGINNER)
        model.openAll(image("cat.png", 180, 90), image("cat.jpg", 160, 80))
        assertEquals(ImageFormat.WEBP, model.settings!!.format)
        model.chooseFormat(ImageFormat.PNG)
        model.chooseSize(250)
        model.applyEdit(Edit(turns = 1))
        model.select(model.photos.last())
        model.quickExport(share = true)
        waitUntil { model.export != null }
        val files = model.export!!.files
        assertEquals(listOf("cat.png", "cat (2).png"), files.map { it.name })
        assertEquals(250, model.quickKilobytes)
        assertTrue(files.all { it.settings.format == ImageFormat.PNG && it.size <= 250_000 })
        assertEquals(listOf(90 to 180, 160 to 80), files.map { file ->
            val bytes = readFile(file.path)
            assertTrue(bytes.copyOfRange(1, 4).decodeToString() == "PNG")
            openImage(bytes).run { width to height }
        })
        assertTrue(readFile(files.last().path).contentEquals(model.result!!.bytes))
        model.onShared()
        model.chooseFormat(null)
        waitUntil { model.isLoaded }
        assertEquals(ImageFormat.JPG, model.settings!!.format)
        model.chooseFormat(ImageFormat.PNG)
        model.openAll(image("new.png", 90, 90))
        assertNull(model.quickFormat)
        assertEquals(ImageFormat.WEBP, model.settings!!.format)
        model.close()
    }

    @Test
    fun fittingChangesOnlyTheSettingsThatWorked() = runTest {
        val model = ConverterViewModel(storage, device)
        model.chooseLevel(Level.PROFESSIONAL)
        model.openAll(image("cat.png", 1200, 900))
        val before = model.result!!
        assertTrue(before.fileSize > 4000)
        model.fitToSize(4, 50, allowResize = false)
        waitUntil { !model.isConverting }
        assertEquals(Message.FIT_FAILED, model.message)
        assertEquals(before, model.result)
        assertTrue(model.canExport)
        model.fitToSize(4, 50, allowResize = true)
        waitUntil { !model.isConverting }
        assertTrue(model.result!!.fileSize <= 4000)
        assertEquals(model.result!!.size, model.settings!!.run { IntSize(width, height) })
        model.close()
    }

    @Test
    fun savesABatchWithOneScaleAndOwnEdits() = runTest {
        val model = ConverterViewModel(storage, device)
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
        val restarted = ConverterViewModel(storage, device)
        assertEquals(listOf("a.png", "a (2).png"), restarted.history.map { it.name })
        assertEquals(listOf(0, 1), restarted.history.map { it.id })
        restarted.openAll(image("b.png", 10, 10))
        val settings = restarted.settings!!
        assertTrue(settings.format == ImageFormat.PNG && settings.keepMetadata && !settings.keepLocation)
    }

    @Test
    fun namesABatchWithAPattern() = runTest {
        val model = ConverterViewModel(storage, device)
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
        val restarted = ConverterViewModel(storage, device)
        restarted.openAll(image("c.png", 10, 10))
        assertEquals("c", restarted.nameOf(restarted.photo!!))
        assertEquals("x-{number}-{name}-{width}", restarted.namePattern)
    }

    @Test
    fun opensSharesAndConvertsPastResults() = runTest {
        val model = ConverterViewModel(storage, device)
        model.openAll(image("a.png", 100, 50))
        model.applyEdit(Edit(turns = 1, crop = IntRect(0, 0, 40, 60)))
        model.changeScale(50)
        model.rename("small")
        waitUntil { !model.isConverting }
        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.export != null }
        model.onSaved(SaveResult.SAVED)

        // As after a restart, which must not delete the files.
        val restarted = ConverterViewModel(storage, device)
        val entry = restarted.history.single()
        assertTrue(entry.hasOriginal)
        assertTrue(restarted.thumbnail(entry) != null)
        restarted.openEntry(entry)
        waitUntil { restarted.openedEntry?.original != null }
        val opened = restarted.openedEntry!!
        assertNull(opened.clip)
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
        waitUntil { restarted.isLoaded }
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
        val model = ConverterViewModel(storage, device)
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
        val model = ConverterViewModel(storage, device)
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
        val model = ConverterViewModel(storage, device)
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
        val model = ConverterViewModel(storage, device)
        model.openAll(broken)
        assertEquals(Message.OPEN_FAILED, model.message)
        assertTrue(model.photos.isEmpty() && !model.canGoBack)
        model.message = null

        model.openAll(image("a.png", 2000, 2000), image("b.png", 2000, 2000))
        model.startExport(SaveTarget.LIBRARY)
        model.goBack()
        assertNull(model.exporting)
        assertEquals(2, model.photos.size)
        model.goBack()
        assertTrue(model.photos.isEmpty() && model.export == null && !model.canGoBack)
    }

    @Test
    fun savesABatchToTheLibraryWithoutTheScreen() = runTest {
        isSaved = true
        val model = ConverterViewModel(storage, device)
        model.openAll(image("a.png", 100, 50), image("b.png", 60, 80))
        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.history.size == 2 && endedWorks == 1 }
        assertEquals(listOf(0f, 0.5f), reported)
        assertEquals(1, startedWorks)
        assertTrue(model.export == null && model.exporting == null && model.photos.isEmpty())

        isSaved = false
        model.openAll(image("a.png", 100, 50))
        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.message == Message.SAVE_FAILED }
        assertTrue(model.photos.size == 1 && model.history.size == 2)
        // A single photo is already converted, which needs no more time.
        assertEquals(1, startedWorks)
    }

    @Test
    fun convertsAVideoAndOpensItAgain() = runTest {
        isSaved = true
        val model = ConverterViewModel(storage, device)
        model.openAll(video)
        val settings = model.settings!!
        assertTrue(settings.writesVideo && settings.extension == "mp4" && !model.isBatch)
        assertEquals(IntSize(90, 160), model.original!!.size)
        assertEquals(IntSize(90, 160), model.result!!.size)
        assertTrue(model.result!!.isEstimate)

        model.changeScale(50)
        model.trim(500, settings.video!!.end)
        assertEquals(500, model.settings!!.video!!.position)
        model.trim(500, 1500)
        model.setMute(true)
        waitUntil { !model.isConverting }
        assertEquals(IntSize(44, 80), model.result!!.size)
        val estimate = model.result!!.fileSize

        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.history.isNotEmpty() && endedWorks == 1 }
        assertEquals(1, startedWorks)
        val entry = model.history.single()
        assertEquals("clip.mp4" to "clip.MOV", entry.name to entry.sourceName)
        assertTrue(entry.hasOriginal && entry.size in estimate / 2..estimate * 2, "${entry.size} instead of $estimate")
        val file = openVideo("${storage.historyFolder}/${entry.folder}/clip.mp4")
        assertTrue(file.duration in 900..1100 && !file.hasSound && !file.hasLocation, "$file")

        val restarted = ConverterViewModel(storage, device)
        assertTrue(restarted.thumbnail(entry) != null)
        restarted.openEntry(entry)
        waitUntil { restarted.openedEntry?.original != null }
        assertEquals(IntSize(44, 80), restarted.openedEntry!!.result!!.size)
        val played = restarted.openedEntry!!.clip!!
        assertEquals("${storage.historyFolder}/${entry.folder}/clip.mp4", played.path)
        assertTrue(played.size == IntSize(44, 80) && played.duration in 900..1100 && played.isMuted, "$played")

        restarted.convertAgain(entry)
        waitUntil { restarted.isLoaded }
        assertEquals(model.history.single().settings, restarted.settings)
        assertEquals("clip", restarted.nameOf(restarted.photo!!))
        // The history still has its own copy.
        restarted.close()
        assertEquals(2, listFolder("${storage.historyFolder}/${entry.folder}").size)
    }

    @Test
    fun makesAnimationsAndPhotosFromAVideo() = runTest {
        val model = ConverterViewModel(storage, device)
        model.openAll(video)
        assertTrue(!model.clip!!.isMuted)
        model.trim(0, 1000)
        model.setOutput(VideoOutput.ANIMATION)
        model.applyEdit(Edit(turns = 1))
        assertEquals(VideoClip(model.photo!!.path, IntSize(160, 90), 0, 1000, Edit(turns = 1), isMuted = true), model.clip)
        model.applyEdit(Edit())
        model.trim(0, 2000)
        waitUntil { !model.isConverting }
        assertEquals(ImageFormat.GIF, model.settings!!.format)
        assertTrue(model.result!!.run { animation != null && isEstimate && fileSize > bytes.size })
        model.startExport(null)
        waitUntil { model.export != null }
        assertTrue(openImage(readFile(model.export!!.files.single().path)).isAnimated)
        model.onShared()

        model.setOutput(VideoOutput.PHOTO)
        model.setPosition(1500)
        waitUntil { !model.isConverting }
        // Neither the format of the animation nor an estimate.
        assertEquals(ImageFormat.JPG, model.settings!!.format)
        assertTrue(model.result!!.run { animation == null && !isEstimate && size == IntSize(90, 160) })
        val pixel = IntArray(1).also { model.result!!.preview.readPixels(it, 45, 40, 1, 1) }.single()
        assertTrue(pixel and 0xFF > 150 && (pixel shr 16 and 0xFF) < 80, "Not blue: ${pixel.toUInt().toString(16)}")
        model.startExport(null)
        waitUntil { model.export != null }
        assertEquals("clip.jpg", model.export!!.files.single().name)
    }

    @Test
    fun opensOneVideoAtATime() = runTest {
        val model = ConverterViewModel(storage, device)
        model.openAll(video, image("a.png", 10, 10), image("b.png", 10, 10))
        assertEquals(listOf("a.png", "b.png"), model.photos.map { it.name })
        assertEquals(Message.VIDEOS_LEFT_OUT, model.message)
        assertNull(model.settings!!.video)
        model.openAll(video, video)
        assertEquals(1, model.photos.size)
    }

    @Test
    fun hugeVideosStayOutOfTheHistory() = runTest {
        isSaved = true
        convertedVideo = ByteArray(MAX_KEPT_FILE.toInt() + 1)
        val model = ConverterViewModel(storage, device)
        model.openAll(video)
        model.startExport(SaveTarget.LIBRARY)
        waitUntil { model.history.isNotEmpty() }
        val entry = model.history.single()
        assertEquals(MAX_KEPT_FILE + 1, entry.size)
        assertTrue(entry.folder == null && entry.keptSize == 0L && listFolder(storage.historyFolder).isEmpty())
    }
}
