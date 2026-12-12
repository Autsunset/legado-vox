package io.legado.app.help.readaloud.playback

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException

internal object TtsCacheTextIndex {
    private const val FILE_NAME = "tts_cache_index.json"
    private const val MAX_ENTRIES = 2000
    private const val PREVIEW_LENGTH = 200
    private val gson = Gson()

    @Synchronized
    fun read(directory: File): Map<String, String> {
        val file = File(directory, FILE_NAME)
        if (!file.isFile) return emptyMap()
        return try {
            val root = JsonParser.parseString(file.readText())
            if (!root.isJsonObject) return emptyMap()
            buildMap {
                root.asJsonObject.entrySet().forEach { (key, value) ->
                    if (value.isJsonPrimitive && value.asJsonPrimitive.isString) put(key, value.asString)
                }
            }
        } catch (_: IOException) {
            emptyMap()
        } catch (_: JsonParseException) {
            emptyMap()
        }
    }

    @Synchronized
    fun put(directory: File, name: String, text: String) {
        val preview = if (text.length <= PREVIEW_LENGTH) text else {
            text.take(PREVIEW_LENGTH).dropLastWhile { it.isHighSurrogate() } + "…"
        }
        val entries = read(directory)
        if (entries[name] == preview) return
        val updated = entries.toMutableMap()
        updated[name] = preview
        while (updated.size > MAX_ENTRIES) updated.remove(updated.keys.first())
        save(directory, updated)
    }

    @Synchronized
    fun remove(directory: File, name: String) {
        val entries = read(directory)
        if (name in entries) save(directory, entries - name)
    }

    @Synchronized
    fun clear(directory: File) {
        File(directory, FILE_NAME).delete()
    }

    private fun save(directory: File, entries: Map<String, String>) {
        val file = File(directory, FILE_NAME)
        if (entries.isEmpty()) {
            clear(directory)
            return
        }
        val pending = File(directory, "$FILE_NAME.tmp")
        try {
            pending.writeText(gson.toJson(entries))
            pending.renameTo(file)
        } catch (_: IOException) {
            return
        } finally {
            pending.delete()
        }
    }
}
