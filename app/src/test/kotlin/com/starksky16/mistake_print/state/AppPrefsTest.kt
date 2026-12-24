// 界面偏好存档的单测：JSON 键 outputMode 与 Dart 版一致，容错回落默认值。

package com.starksky16.mistake_print.state

import com.starksky16.mistake_print.domain.OutputMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppPrefsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `默认输出模式是 fullText 且 JSON 键与 Dart 一致`() {
        val prefs = AppPrefs()
        assertEquals(OutputMode.fullText, prefs.outputMode)
        assertEquals(mapOf("outputMode" to "fullText"), prefs.toJson())
    }

    @Test
    fun `copyWith 只在传入非空时替换`() {
        val changed = AppPrefs().copyWith(OutputMode.stemOnly)
        assertEquals(OutputMode.stemOnly, changed.outputMode)
        assertEquals(OutputMode.stemOnly, changed.copyWith().outputMode)
    }

    @Test
    fun `fromJson 容错 缺字段或类型不对都回落默认值`() {
        assertEquals(OutputMode.fullText, AppPrefs.fromJson(null).outputMode)
        assertEquals(OutputMode.fullText, AppPrefs.fromJson("not a map").outputMode)
        assertEquals(OutputMode.fullText, AppPrefs.fromJson(emptyMap<String, Any?>()).outputMode)
        assertEquals(OutputMode.fullText, AppPrefs.fromJson(mapOf("outputMode" to 123)).outputMode)
        assertEquals(OutputMode.fullText, AppPrefs.fromJson(mapOf("outputMode" to "unknown")).outputMode)
        assertEquals(OutputMode.stemOnly, AppPrefs.fromJson(mapOf("outputMode" to "stemOnly")).outputMode)
    }

    @Test
    fun `存档读写往返一致 文件名为 prefs_json`() {
        val store = AppPrefsStore { temp.root }
        assertEquals(File(temp.root, "prefs.json"), store.file())
        assertFalse(store.file().exists())
        assertEquals(OutputMode.fullText, store.load().outputMode)

        store.save(AppPrefs(OutputMode.stemOnly))
        assertTrue(store.file().exists())
        assertEquals("{\"outputMode\":\"stemOnly\"}", store.file().readText())
        assertEquals(OutputMode.stemOnly, store.load().outputMode)
    }

    @Test
    fun `存档内容损坏时回落默认值`() {
        val store = AppPrefsStore { temp.root }
        store.file().writeText("{坏掉的 JSON")
        assertEquals(OutputMode.fullText, store.load().outputMode)
    }
}
