package dev.jotrorox.catconvert

import androidx.compose.ui.unit.IntRect
import kotlin.test.Test
import kotlin.test.assertEquals

class SavedStateTest {
    private class MemoryStorage(var text: String? = null) : Storage {
        override fun readState() = text
        override fun writeState(text: String) { this.text = text }
        override fun newFolder() = error("Not used")
        override val historyFolder get() = error("Not used")
    }

    private val settings = ConvertSettings(
        format = ImageFormat.PNG,
        width = 20,
        height = 10,
        metadata = mapOf(MetadataTag.LENS to "50mm"),
        edit = Edit(turns = 1, crop = IntRect(1, 2, 3, 4), mirrored = true),
    )

    @Test
    fun comesBackAsItWasSaved() {
        val state = SavedState(
            darkMode = true,
            format = ImageFormat.PNG,
            effort = Effort.THOROUGH,
            saveTarget = SaveTarget.CUSTOM,
            namePattern = "{date}-{number}",
            history = listOf(
                HistoryEntry(4, "a.png", "b.jpg", 1_798_000_000_001, 9, "f", 8, settings),
                HistoryEntry(3, "\"Katze\" 🐈.png", "IMG 1.heic", 1_798_000_000_000, 123),
            ),
        )
        val storage = MemoryStorage()
        assertEquals(SavedState(), storage.load())
        storage.save(state)
        assertEquals(state, storage.load())
    }

    @Test
    fun damagedAndUnknownContentDoesNotStopTheApp() {
        assertEquals(SavedState(), MemoryStorage("{\"darkMode\": tr").load())
        assertEquals(
            SavedState(compression = 40),
            MemoryStorage("""{"format": "FAX", "compression": 40, "somethingNew": 1}""").load(),
        )
    }

    @Test
    fun keepingTheLocationIsNeverStored() {
        val entry = HistoryEntry(0, "a.png", "b.jpg", 0, 9, "f", 8, settings.copy(keepMetadata = true, keepLocation = true))
        val storage = MemoryStorage()
        storage.save(SavedState(history = listOf(entry)))
        assertEquals(settings.copy(keepMetadata = true), storage.load().history.single().settings)
    }

    @Test
    fun theHistoryForgetsOldFilesFirst() {
        fun entry(id: Int, folder: String?) = HistoryEntry(id, "a", "b", 0, size = 10, folder, originalSize = 30)
        val history = listOf(entry(3, "3"), entry(2, null), entry(1, "1"), entry(0, "0"))
        assertEquals(listOf("3", null, "1", "0"), history.limited(120).map { it.folder })
        assertEquals(listOf("3", null, "1", null), history.limited(119).map { it.folder })
        assertEquals(100, List(150) { entry(it, null) }.limited().size)
    }

    @Test
    fun fileNamesAreSafeAndUnique() {
        assertEquals("a_b_c.jpg", outputName(" a/b:c ", "jpg"))
        assertEquals(
            listOf("cat.jpg", "Cat (2).jpg", "cat (3).jpg", "dog.jpg"),
            uniqueNames(listOf("cat.jpg", "Cat.jpg", "cat.jpg", "dog.jpg")),
        )
        assertEquals(
            listOf("cat (2).jpg", "cat.jpg", "cat (3).jpg"),
            uniqueNames(listOf("cat (2).jpg", "cat.jpg", "cat.jpg")),
        )
    }
}
