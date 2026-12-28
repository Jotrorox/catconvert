package dev.jotrorox.catconvert

import kotlin.test.Test
import kotlin.test.assertEquals

class SavedStateTest {
    private class MemoryStorage(var text: String? = null) : Storage {
        override fun readState() = text
        override fun writeState(text: String) { this.text = text }
        override fun newFolder() = error("Not used")
    }

    @Test
    fun comesBackAsItWasSaved() {
        val state = SavedState(
            darkMode = true,
            format = ImageFormat.PNG,
            saveTarget = SaveTarget.CUSTOM,
            history = listOf(HistoryEntry(3, "\"Katze\" 🐈.png", "IMG 1.heic", 1_798_000_000_000, 123)),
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
            MemoryStorage("""{"format": "JXL", "compression": 40, "somethingNew": 1}""").load(),
        )
    }

    @Test
    fun fileNamesAreSafeAndUnique() {
        assertEquals("a_b_c.jpg", outputName(" a/b:c ", ImageFormat.JPG))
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
