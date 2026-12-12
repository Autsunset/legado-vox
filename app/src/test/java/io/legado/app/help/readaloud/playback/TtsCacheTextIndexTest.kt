package io.legado.app.help.readaloud.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors

class TtsCacheTextIndexTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `legacy previews with quotes line breaks and backslashes survive later writes`() {
        val index = File(folder.root, "tts_cache_index.json")
        index.writeText("""{"first":"She said, \"Hello!\"\nC:\\novels\\new"}""")
        val next = "他说：\t\"你好！\"\r\n下一段"
        TtsCacheTextIndex.put(folder.root, "second", next)
        val entries = TtsCacheTextIndex.read(folder.root)
        assertEquals("She said, \"Hello!\"\nC:\\novels\\new", entries["first"])
        assertEquals(next, entries["second"])
        TtsCacheTextIndex.remove(folder.root, "first")
        assertEquals(mapOf("second" to next), TtsCacheTextIndex.read(folder.root))
    }

    @Test
    fun `concurrent requests preserve every preview and leave no temporary files`() {
        val pool = Executors.newFixedThreadPool(4)
        val expected = (1..32).associate { "item-$it" to "第 $it 段" }
        try {
            expected.map { (name, text) ->
                pool.submit { TtsCacheTextIndex.put(folder.root, name, text) }
            }.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
        assertEquals(expected, TtsCacheTextIndex.read(folder.root))
        assertEquals(listOf("tts_cache_index.json"), folder.root.list().orEmpty().toList())
    }

    @Test
    fun `truncated index recovers and shortening previews does not split emoji`() {
        File(folder.root, "tts_cache_index.json").writeText("{")
        val prefix = "文".repeat(199)
        TtsCacheTextIndex.put(folder.root, "new", prefix + "😀正文")
        assertEquals(prefix + "…", TtsCacheTextIndex.read(folder.root)["new"])
        TtsCacheTextIndex.remove(folder.root, "new")
        assertFalse(File(folder.root, "tts_cache_index.json").exists())
    }
}
